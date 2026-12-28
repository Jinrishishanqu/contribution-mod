"""Launch one disposable modded client and server. Recompile and swap while they stay connected."""

import argparse
import contextlib
import hashlib
import json
import os
import shutil
import subprocess
import threading
import time
from pathlib import Path
from urllib.request import urlopen
from zipfile import ZipFile

from landings import arrival, landing_cache
from lab import (
    BUILD,
    ENC,
    HERE,
    JAVA,
    ROOT,
    check_receipts,
    client,
    log,
    prepare,
    s,
    server,
    stage,
    wait,
)

SRC = ROOT / "code/src/main/java"
RES = ROOT / "code/src/main/resources"
JBR = BUILD / "deps/jbr25/jbr-25.0.4.1-windows-x64-b635.79"
JBR_SHA512 = "170b8ff48b7855ccaaaa2e87cbe832bba1df0f1875b46496a74e09777d1969a90b62a01e2b3406dfb9c8470739e126722907187c28a1472ff1d6a395a5607d58"


def setup_jbr():
    """Optional, local-only Windows runtime. No system, Gradle, PCL or server settings are changed."""
    archive = JBR.parent.parent / (JBR.name + ".zip")
    archive.parent.mkdir(exist_ok=True, parents=True)
    if not archive.exists():
        pending = archive.with_suffix(".partial")
        url = "https://cache-redirector.jetbrains.com/intellij-jbr/" + archive.name
        with urlopen(url, timeout=120) as response, pending.open("wb") as stream:
            if not response.geturl().startswith("https://"):
                raise ValueError("Secure download required")
            shutil.copyfileobj(response, stream)
        pending.rename(archive)
    with archive.open("rb") as f:
        if hashlib.file_digest(f, "sha512").hexdigest() != JBR_SHA512:
            raise ValueError("JBR archive does not match the pinned JetBrains checksum")
    if not JBR.exists():
        JBR.parent.mkdir(exist_ok=True)
        with ZipFile(archive) as z:
            for name in z.namelist():
                if not (JBR.parent / name).resolve().is_relative_to(JBR.resolve()):
                    raise ValueError("Unexpected archive layout")
            z.extractall(JBR.parent)
    subprocess.run(
        [
            runtime_home(True) / "bin/java.exe",
            "-XX:+UseG1GC",
            "-XX:+AllowEnhancedClassRedefinition",
            "-version",
        ],
        check=True,
        creationflags=subprocess.CREATE_NO_WINDOW,
    )


def runtime_home(enhanced):
    if not enhanced:
        return JAVA
    if not (JBR / "bin/java.exe").is_file():
        raise ValueError("Missing optional JBR 25 in " + str(JBR))
    return JBR


def compile_java(work, classes, sources, cp=None):
    classes.mkdir(exist_ok=True)
    args = work / "compile-live.args"
    s.java_args(
        args,
        [
            "-proc:none",
            "-implicit:none",
            "-g",
            "-encoding",
            "UTF-8",
            *(["-cp", cp] if cp else []),
            "-d",
            classes,
            *sources,
        ],
        "utf-8",
    )
    subprocess.run(
        [JAVA / "bin/javac.exe", "-J-XX:TieredStopAtLevel=1", "@" + str(args)],
        check=True,
        cwd=work,
        creationflags=subprocess.CREATE_NO_WINDOW,
    )


def build_agent(work):
    dest = work / "agent"
    compile_java(work, dest, [HERE / "LabHotSwap.java"])
    with ZipFile(work / "lab-swap.jar", "w") as jar:
        jar.writestr(
            "META-INF/MANIFEST.MF",
            "Manifest-Version: 1.0\nPremain-Class: smoke.LabHotSwap\nCan-Redefine-Classes: true\n\n",
        )
        for f in dest.rglob("*.class"):
            jar.write(f, f.relative_to(dest).as_posix())


def snapshot(directory, pattern):
    return {
        f.relative_to(directory): f.stat().st_mtime_ns
        for f in directory.rglob(pattern)
        if f.is_file()
    }


@contextlib.contextmanager
def observe(roots):
    """OS change events only. Coalesce the multiple writes of an editor save."""
    from watchdog.events import FileSystemEventHandler
    from watchdog.observers import Observer

    event = threading.Event()

    class Listener(FileSystemEventHandler):
        def on_any_event(self, change):
            if not change.is_directory and change.event_type in {
                "created",
                "deleted",
                "modified",
                "moved",
            }:
                event.set()

    def changed(timeout=1):
        if not event.wait(timeout):
            return False
        while True:
            event.clear()
            if not event.wait(0.35):
                return True

    observer = Observer()
    for root in roots:
        observer.schedule(Listener(), str(root), recursive=True)
    observer.start()
    try:
        yield changed
    finally:
        observer.stop()
        observer.join()


class Session:
    def __init__(self, eula, enhanced, interactive):
        self.work, self.rt, probe = prepare("live-")
        self.roots = (SRC, RES / "assets")
        self.baseline()
        self.java = runtime_home(enhanced)
        self.enhanced = enhanced
        self.round = 0
        build_agent(self.work)
        self.exploded = self.work / "classes-live"
        with ZipFile(self.rt["archive"]) as jar:
            jar.extractall(self.exploded)
        # Fabric loads embedded dependencies from a release JAR. In an exploded dev
        # directory we must give Loader the same nested modules as explicit inputs.
        self.rt["archive"] = os.pathsep.join(
            map(str, [self.exploded, *sorted((self.exploded / "META-INF/jars").glob("*.jar"))])
        )
        self.sd, self.cd = stage(self.work, self.rt, probe, eula, modded=True, window="1440x900@3")
        for directory in (self.sd, self.cd):
            path = directory / "run.args"
            options = ['"-javaagent:../lab-swap.jar"']
            if enhanced:
                options += ['"-XX:+UseG1GC"', '"-XX:+AllowEnhancedClassRedefinition"']
            if interactive:
                options.append('"-Dsmoke.interactive=true"')
            path.write_text("\n".join(options) + "\n" + path.read_text(encoding=ENC), encoding=ENC)
        self.classpath = os.pathsep.join([str(self.exploded), self.rt["client"]])

    def baseline(self):
        self.sources = snapshot(self.roots[0], "*.java")
        self.assets = snapshot(self.roots[1], "*")

    def apply(self, sources):
        start = time.monotonic()
        self.round += 1
        out = self.work / ("classes-" + str(self.round))
        compile_java(self.work, out, sources, self.classpath)
        changed = {}
        for path in out.rglob("*.class"):
            rel = path.relative_to(out)
            if not rel.as_posix().startswith("cn/contribution/") or "mixin" in rel.parts:
                raise ValueError("Restart required for " + str(rel))
            if not (self.exploded / rel).is_file():
                raise ValueError("New class needs a new lab session: " + str(rel))
            if path.read_bytes() != (self.exploded / rel).read_bytes():
                changed[rel] = path
        if not changed:
            print("No bytecode changes.", flush=True)
            return
        compiled = time.monotonic()
        for rel, path in changed.items():
            dest = self.exploded / rel
            temp = dest.with_suffix(".pending")
            shutil.copyfile(path, temp)
            os.replace(temp, dest)
        names = [f.with_suffix("").as_posix().replace("/", ".") for f in changed]
        for directory in (self.sd, self.cd):
            temp = directory / "reload.pending"
            temp.write_text("\n".join(names), encoding="utf8")
            temp.rename(directory / "reload.list")
        results = []
        for directory in (self.sd, self.cd):
            reply = directory / "reload.done"
            wait(reply.is_file, 35, "HotSwap result")
            results.append(log(reply))
            reply.unlink()
        for label, result in zip(["server", "client"], results):
            print(label, result[:380], flush=True)
        if not all(x.startswith("OK ") for x in results):
            raise RuntimeError("Restart the isolated session before continuing")
        print(
            "LIVE compile %.3fs, apply %.3fs" % (compiled - start, time.monotonic() - compiled),
            flush=True,
        )
        return results

    def update(self, c):
        source_root, asset_root = self.roots
        sources = snapshot(source_root, "*.java")
        assets = snapshot(asset_root, "*")
        results = None
        if self.sources.keys() != sources.keys() or self.assets.keys() != assets.keys():
            raise ValueError("Added/removed files. Rebuild the JAR and start a fresh session.")
        delta = [source_root / p for p in sources if sources[p] != self.sources[p]]
        if delta:
            results = self.apply(delta)
            self.sources = sources
        changed = [p for p in assets if assets[p] != self.assets[p]]
        if changed:
            for rel in changed:
                shutil.copyfile(asset_root / rel, self.exploded / "assets" / rel)
            c.input("reloadResources")
            print("Reloading", len(changed), "changed assets.", flush=True)
            self.assets = assets
        if not changed and not delta:
            print("No Java or client asset edits.", flush=True)
        return results

    def watch(self, c, back):
        print("Watching Java and client assets. Ctrl+C to save and exit.", flush=True)
        with observe(self.roots) as changed:
            while c.proc.poll() is None and back.poll() is None:
                if not changed():
                    continue
                try:
                    self.update(c)
                except subprocess.CalledProcessError:
                    print("Compilation failed. The running classes are unchanged.", flush=True)
                except (FileNotFoundError, PermissionError):
                    print("Source was moved while saving. Save again to retry.", flush=True)

    def proof_roots(self):
        # Only write to this lab's temporary copies, never to project sources.
        code = self.work / "proof-src"
        assets = self.work / "proof-assets"
        for rel in ["raid/RaidPages.java", "client/RaidScreen.java"]:
            dest = code / "cn/contribution" / rel
            dest.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(SRC / "cn/contribution" / rel, dest)
        lang = Path("contribution/lang/zh_cn.json")
        (assets / lang).parent.mkdir(parents=True)
        shutil.copy2(RES / "assets" / lang, assets / lang)
        self.roots = (code, assets)
        self.baseline()

    def check_assets(self, c, changed):
        lang = self.roots[1] / "contribution/lang/zh_cn.json"
        original = lang.read_text(encoding="utf8")
        key = "key.contribution.home"
        query = "translation " + key
        base = json.loads(original)
        assert c.input(query) == base[key]
        for payload in (json.dumps({**base, key: "重载成功"}, ensure_ascii=False), original):
            lang.write_text(payload, encoding="utf8")
            assert changed(10), "Missed asset change"
            self.update(c)
            c.until(lambda v: v == json.loads(payload)[key], query, 60)
        print("LIVE ASSET WATCH PASS", flush=True)

    def acceptance(self, c, walk, changed=None):
        original = c.at(8.5, 81, 12.5, timeout=320)
        uuid = original.split()[1]
        wait(
            lambda: "Database is available for server_id=raid" in log(self.sd / "console.log"),
            65,
            "lab database",
        )
        time.sleep(5)
        print(
            "Connected UIDs", uuid, "client pid", c.proc.pid, "enhanced", self.enhanced, flush=True
        )
        if changed:
            self.check_assets(c, changed)
        c.maximize()
        time.sleep(4.2)
        c.picture("lobby")
        c.input("command raid vanilla")
        c.visible("集结大厅", 20)
        c.picture("chest")
        c.input("close")
        time.sleep(0.9)
        c.input("command raid")
        c.visible("集结大厅", 25)
        c.picture("home")
        c.press("个人路线", "个人路线")
        c.picture("routes")
        c.press("外围巡检", "集结大厅")
        c.press("地图", "地图选择")
        c.press("分拣中心", "集结大厅")
        c.press("准备出发", "确认出击")
        c.press("确认出击")
        start = arrival(c, "depot", compass=False)
        x, z = landing_cache(start)
        c.until(lambda v: v == f"{x} {z}", "compass", 16)

        def read_bag(title):
            c.input("command raid")
            seen = c.visible(title, 20)
            if not seen.startswith("RaidScreen " + uuid + " "):
                raise AssertionError(seen)
            print("IN-GAME", seen, flush=True)
            return seen

        read_bag("行动携行袋")
        c.input("close")
        targets = [
            SRC / "cn/contribution" / p for p in ["raid/RaidPages.java", "client/RaidScreen.java"]
        ]
        scratch = self.work / "scratch"
        scratch.mkdir()
        edited = []
        for source in targets:
            code = source.read_text(encoding="utf8")
            if source.name == "RaidPages.java":
                if self.enhanced:
                    code = code.replace('"行动携行袋",', "labExtraMethod(),")
                    code = (
                        code[: code.rindex("}")]
                        + 'private static String labExtraMethod(){return "服端新方法";}\n}'
                    )
                else:
                    code = code.replace('"行动携行袋",', '"服端热更",')
            else:
                code = code.replace("frame.title()", '("客户端热更 · " + frame.title())')
            copy = scratch / source.name
            copy.write_text(code, encoding="utf8")
            edited.append(copy)

        def refresh(files):
            if not changed:
                return self.apply(files)
            for source, target in zip(files, targets):
                shutil.copyfile(source, self.roots[0] / target.relative_to(SRC))
            assert changed(10), "Missed Java change"
            return self.update(c)

        server_result, client_result = refresh(edited)
        assert "cn.contribution.raid.RaidPages" in server_result
        assert "cn.contribution.client.RaidScreen" in client_result
        read_bag("客户端热更 · " + ("服端新方法" if self.enhanced else "服端热更"))
        c.picture("hot")
        c.input("close")
        refresh(targets)
        read_bag("行动携行袋")
        c.picture("restored")
        c.input("close")
        assert c.input("compass") == f"{x} {z}"
        assert c.input("status").split()[1] == start.split()[1] == uuid
        print("LIVE SWAP PASS", flush=True)
        if walk:
            from patrol import walk_out

            walk_out(c, start)
        else:
            c.input("command raid")
            c.visible("行动携行袋", 15)
            c.press("放弃行动")
            c.until(lambda t: "确认放弃" in t, "buttons", 15)
            c.press("确认放弃")
            c.at(8.5, 81, 12.5, timeout=22)
            time.sleep(1)
        assert log(self.sd / "console.log").count("RailFox joined the game") == 1
        assert log(self.sd / "console.log").count("Raid ready theme=") == 1

    def run(self, verify, walk=False, watch=False):
        with server(self.sd, java=self.java) as back, client(self.cd, java=self.java) as c:
            print("LAB SERVER PID", back.pid, flush=True)
            if verify:
                if watch:
                    self.proof_roots()
                    with observe(self.roots) as changed:
                        self.acceptance(c, walk, changed)
                else:
                    self.acceptance(c, walk)
                return
            c.at(8.5, 81, 12.5, timeout=320)
            if watch:
                try:
                    self.watch(c, back)
                except KeyboardInterrupt:
                    print("Closing test world.", flush=True)
                return
            while c.proc.poll() is None and back.poll() is None:
                try:
                    action = input("Enter=apply | menu | status | quit > ").strip().lower()
                except (EOFError, KeyboardInterrupt):
                    return
                if action in ("quit", "q", "exit"):
                    return
                if action == "menu":
                    c.input("command raid")
                elif action == "status":
                    print(c.input("status"))
                elif action in ("", "apply"):
                    try:
                        self.update(c)
                    except subprocess.CalledProcessError:
                        print("Compilation failed. The running classes are unchanged.", flush=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--eula", type=Path)
    parser.add_argument(
        "--setup-jbr",
        action="store_true",
        help="Fetch and check the optional pinned JetBrains runtime only",
    )
    parser.add_argument(
        "--enhanced", action="store_true", help="Use local JBR 25 with enhanced class redefinition"
    )
    parser.add_argument(
        "--check", action="store_true", help="Run a reversible hot-swap check in one live session"
    )
    parser.add_argument(
        "--watch",
        action="store_true",
        help="Apply saved Java and asset changes while this lab is open (optional watchdog)",
    )
    parser.add_argument(
        "--walk",
        action="store_true",
        help="After --check, attempt the full perimeter route with enemies",
    )
    opt = parser.parse_args()
    if opt.setup_jbr:
        setup_jbr()
    elif opt.eula is None:
        parser.error("pass an existing --eula file")
    elif opt.walk and not opt.check:
        parser.error("--walk requires --check")
    else:
        if opt.watch:
            import importlib.util

            if not importlib.util.find_spec("watchdog"):
                parser.error(
                    "Optional Python package watchdog required for --watch. Omit that option to apply manually."
                )
        session = Session(opt.eula, opt.enhanced, not opt.check)
        session.run(opt.check, opt.walk, opt.watch)
        if opt.check:
            rows = check_receipts(session.sd, ["EXTRACTED" if opt.walk else "ABANDONED"])
            assert rows[0]["guide"] == "PATROL" and rows[0]["theme"] == "depot"
            if opt.walk:
                assert rows[0]["carried"] == 1 and rows[0]["first_bonus"] == 160
                assert rows[0]["credits"] == rows[0]["earned"]
