"""Disposable 26.3 Fabric lab. A client probe drives real menu and gameplay inputs, no live saves or accounts."""

import contextlib
import hashlib
import importlib.util
import json
import locale
import os
import re
import shutil
import socket
import subprocess as sp
import sys
import tempfile
import time
import types
import uuid
import zipfile
from collections import Counter
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]
BUILD = ROOT / "code/build/raid-lab"
JAVA = ROOT / ".jdk/microsoft-jdk-25.0.4"
ENC = locale.getencoding()
spec = importlib.util.spec_from_file_location("smoke", HERE.parent / "ui-smoke/run.py")
s = importlib.util.module_from_spec(spec)
spec.loader.exec_module(s)
s.HERE = HERE


def log(path):
    return path.read_text(encoding="utf8", errors="replace") if path.is_file() else ""


def verify_raid_server(sd):
    # Isolated offline realms cannot always contact the external signing-key endpoint.
    # Report that exact discovery failure separately and retain every gameplay error.
    failures = [line for line in log(sd / "console.log").splitlines() if "ERROR]" in line]
    discovery = "[Minecraft Services Discovery/ERROR]: Failed to request Minecraft Services public key"
    if any(discovery in line for line in failures):
        print("OFFLINE: Minecraft Services key discovery unavailable", flush=True)
    unexpected = [line for line in failures if discovery not in line]
    assert not unexpected, unexpected[:4]


def check_receipts(sd, results=(), trades=(), *, world="world", contacts=None):
    """After a clean shutdown, compare the independent event files to the scenario's actions."""
    parts = sorted((sd / world / "contribution/telemetry/server/events").glob("*.jsonl"))
    assert parts, "No test-server observations"
    outcomes = []
    encounters = []
    orders = []
    for part in parts:
        for line in part.read_text(encoding="utf8").splitlines():
            event = json.loads(line)
            assert event["kind"] != "loss", "Lost observations"
            if not event["kind"].startswith("raid_"):
                continue
            assert re.fullmatch("p_[a-f0-9]{24}", event["player"])
            assert not {"note", "seed", "run_id", "x", "y", "z", "name", "uuid"}.intersection(event)
            if event["kind"] == "raid_result":
                outcomes.append(event)
            elif event["kind"] == "raid_encounter":
                positions = ("boss", "west", "east")
                assert len({event[key] for key in positions}) == 3
                for key in positions:
                    assert re.fullmatch("[a-z][a-z0-9_]*",event[key])
                    for suffix in ("_targets", "_exposed", "_counters"):
                        value = event[key + suffix]
                        assert type(value) is int and value >= 0
                    for suffix in ("_near", "_down"):
                        assert type(event[key + suffix]) is bool
                encounters.append(event)
            elif event["kind"] == "raid_order":
                orders.append((event["action"], event["delta"]))
            else:
                raise AssertionError("Unknown raid observation")
    assert Counter(e["outcome"] for e in outcomes) == Counter(results)
    assert Counter(orders) == Counter(trades)
    def signature(row, counters):
        return (row["player"], row["theme"], row["party"], row["outcome"], row["contested"], counters)

    expected = Counter(signature(e, e["counters"]) for e in outcomes
                       if e["outcome"] != "INTERRUPTED" and e["guide"] != "UNKNOWN" and e["theme"] != "other")
    actual = Counter(signature(e, sum(e[pos + "_counters"] for pos in ("boss", "west", "east")))
                     for e in encounters)
    assert actual == expected, (actual - expected, expected - actual)
    print("RECEIPTS PASS", len(outcomes), "settlements", len(orders), "transactions",
          len(encounters), "encounters", flush=True)
    if contacts is not None:
        contacts.extend(encounters)
    return outcomes


def check_feedback(sd, back, count, *, world="world"):
    exports = sd / world / "contribution/telemetry/server/exports"
    previous = set(exports.glob("*.zip"))
    command(back, "contribution admin server telemetry export")
    file = wait(lambda: next(iter(set(exports.glob("*.zip")) - previous), None), 45, "feedback export")
    report = sd.parent / "feedback.md"
    # Read the ZIP twice. The offline report must not count the same event twice.
    sp.run([sys.executable, "-B", "-X", "utf8", ROOT/"demo/tools/summarize-feedback.py",
            file, file, "--out", report], check=True, timeout=60)
    text = report.read_text("utf8")
    assert "搜打撤敌人与应对" in text and not re.search(r"p_[a-f0-9]{24}|RailFox|DockCat", text)
    with zipfile.ZipFile(file) as data:
        assert "manifest.json" in data.namelist() and not any(p.endswith(".key") for p in data.namelist())
        events = [json.loads(line) for key in data.namelist() if key.endswith(".jsonl")
                  for line in data.read(key).splitlines()]
    assert sum(e["kind"] == "raid_encounter" for e in events) == count
    rows = [line.strip("|").split("|") for line in text.splitlines() if line.startswith("|")]
    recorded = sum(int(cols[3]) for cols in rows if len(cols) == 10 and cols[1].strip() in ("精英", "首领"))
    assert recorded == count * 3, recorded
    print("FEEDBACK PASS", count, "receipts, unique enemy rows", recorded, "across duplicate exports", flush=True)


def wait(fn, timeout=190, name="operation", interval=0.25):
    start = time.monotonic()
    while time.monotonic() - start < timeout:
        result = fn()
        if result:
            return result
        time.sleep(interval)
    raise TimeoutError(name)


def port():
    with socket.socket() as sock:
        sock.bind(("127.0.0.1", 0))
        return sock.getsockname()[1]


def run(directory, env=None, args=("@run.args",), java=JAVA):
    with (directory / "console.log").open("wb") as stream:
        return sp.Popen(
            [java / "bin/java.exe", "-XX:TieredStopAtLevel=1", *args],
            stdin=sp.PIPE,
            stdout=stream,
            stderr=sp.STDOUT,
            cwd=directory,
            env=env,
            creationflags=sp.CREATE_NO_WINDOW,
        )


def check(proc, directory):
    if proc.poll() is not None:
        raise RuntimeError(
            str(directory)
            + " exited "
            + str(proc.returncode)
            + "\n"
            + log(directory / "console.log")[-1800:]
        )


def command(proc, text):
    proc.stdin.write((text + "\n").encode("utf8"))
    proc.stdin.flush()


def server_port(directory):
    # A running 26.3 server writes management-server-port before server-port.
    value = re.search(r"(?m)^server-port=(\d+)$", log(directory / "server.properties"))
    if not value or not 0 < int(value[1]) <= 65535:
        raise ValueError("Missing server-port in lab server")
    return value[1]


def identity(name):
    player = uuid.UUID(
        bytes=hashlib.md5(("OfflinePlayer:" + name).encode(), usedforsecurity=False).digest(),
        version=3,
    )
    return dict(name=name, uuid=str(player))


def environment(prefix):
    # Only disposable test worlds and captured frames move to scratch storage. Keep dependencies,
    # accepted terms, immutable seeds and the actual release archive in the project.
    workspace = Path(os.environ.get("CONTRIBUTION_RAID_LAB_WORK") or BUILD)
    workspace.mkdir(parents=True, exist_ok=True)
    if shutil.disk_usage(workspace).free < 3 * 1024**3:
        raise RuntimeError("Insufficient scratch storage for a new Minecraft run")
    work = Path(tempfile.mkdtemp(dir=workspace, prefix=prefix))
    print(work, flush=True)
    # The cached classpath can survive a version bump. Never silently exercise an old mod.
    props = dict(re.findall(r"(?m)^([a-z_]+)=(.+)$", (ROOT / "code/gradle.properties").read_text("utf8")))
    version = props["mod_version"].strip()
    archive = ROOT / "code/build/libs" / f"{props['archives_base_name'].strip()}-{version}.jar"
    with zipfile.ZipFile(archive) as jar:
        meta = json.loads(jar.read("fabric.mod.json"))
        if meta["id"] != "contribution" or meta["version"] != version:
            raise RuntimeError(f"Unexpected test build {archive}")
    print("LAB BUILD", version, archive.name, flush=True)
    runtime = s.load(
        types.SimpleNamespace(
            paths=ROOT / "code/build/ui-smoke/paths/paths.json",
            mod=archive,
            assets=ROOT / ".gradle-home/caches/fabric-loom/assets",
            asset_index="26.3-34",
        )
    )
    runtime["client_c1"] = True
    shutil.copyfile(runtime["archive"], work / "release.jar")
    runtime["archive"] = work / "release.jar"
    return work, runtime


def prepare(prefix="test-"):
    work, runtime = environment(prefix)
    probe = s.compile_probe(work, JAVA, runtime["client"])
    return work, runtime, probe


CLIENT_PACK = "expedition.zip"


def install_art(client_dir, archive):
    """Use the exact standalone pack bundled into the server, with no client mod."""
    target = client_dir / "resourcepacks" / CLIENT_PACK
    target.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(archive) as mod:
        target.write_bytes(mod.read("contribution-packs/items-resource-pack.zip"))
    with zipfile.ZipFile(target) as pack:
        assert pack.testzip() is None
        assert "assets/contribution/raid-art.json" in pack.namelist()
    with (client_dir / "options.txt").open("a", encoding="utf-8") as opts:
        opts.write('resourcePacks:["vanilla","file/' + CLIENT_PACK + '"]\n')


def verify_art(directory):
    events = log(directory / "console.log").splitlines()
    reloads = [line for line in events if "Reloading ResourceManager" in line]
    if (directory / "resourcepacks" / CLIENT_PACK).is_file():
        assert reloads and CLIENT_PACK in reloads[-1], reloads
    missing = [
        line
        for line in events
        if ("WARN" in line or "ERROR" in line)
        and (
            "contribution:item/raid" in line
            or "contribution:raid" in line
            or "Failed to load resource packs" in line
            or "Failed to reload resources" in line
            or "Failed to load model" in line
            or "Missing textures in model" in line
        )
    ]
    assert not missing, missing[:5]


def stage(
    directory,
    runtime,
    probe,
    eula,
    name="RailFox",
    modded=False,
    raid=True,
    window="1280x800@3",
    admin=False,
    pack=True,
):
    s.stage(
        directory,
        ("modded" if modded else "plain") + ("-admin" if admin else ""),
        window,
        runtime,
        probe,
        False,
        False,
    )
    sd = directory / "server"
    cd = directory / "client"
    if not modded and pack:
        install_art(cd, runtime["archive"])
    assert "eula=true" in log(eula).splitlines(), "Pass a pre-existing test EULA"
    shutil.copyfile(eula, sd / "eula.txt")
    old = json.loads(log(sd / "whitelist.json"))[0]
    new = identity(name)
    s.write_json(sd / "whitelist.json", [new])
    s.write_json(sd / "ops.json", [dict(new, level=4, bypassesPlayerLimit=False)] if admin else [])
    args = (
        (cd / "run.args")
        .read_text(encoding=ENC)
        .replace(old["name"], name)
        .replace(old["uuid"].replace("-", ""), new["uuid"].replace("-", ""))
    )
    (cd / "run.args").write_text(
        args.replace("-Xms512M", "-Xms256M").replace("-Xmx2048M", "-Xmx1408M"), encoding=ENC
    )
    server_args = (sd / "run.args").read_text(encoding=ENC).replace("-Xmx1536M", "-Xmx960M")
    (sd / "run.args").write_text(server_args, encoding=ENC)
    props = (
        log(sd / "server.properties")
        .replace("difficulty=peaceful", "difficulty=normal")
        .replace("gamemode=creative", "gamemode=survival")
    )
    if not raid:
        props += 'generator-settings={"biome":"minecraft:plains","layers":[{"block":"minecraft:bedrock","height":1},{"block":"minecraft:dirt","height":2},{"block":"minecraft:grass_block","height":1}],"structure_overrides":[]}\n'
    else:
        props += 'generator-settings={"biome":"minecraft:the_void","layers":[{"block":"minecraft:air","height":1}],"structure_overrides":[]}\n'
    (sd / "server.properties").write_text(props, encoding="ascii")
    (sd / "world/contribution").mkdir(parents=True)
    s.write_json(sd / "world/contribution/gameplay.json", dict(mode="raid" if raid else "survival"))
    return sd, cd


@contextlib.contextmanager
def server(sd, env=None, java=JAVA):
    proc = run(sd, env, java=java)
    try:

        def ready():
            check(proc, sd)
            data = log(sd / "console.log")
            return "Done (" in data and "CONTRIBUTION_WORLD " in data

        wait(ready, 260, "server startup")
        print(sd.name, "ready", flush=True)
        yield proc
    finally:
        if proc.poll() is None:
            command(proc, "stop")
            start = time.monotonic()
            try:
                code = proc.wait(timeout=60)
            except sp.TimeoutExpired:
                with (sd / "shutdown-stack.txt").open("wb") as out:
                    sp.run(
                        [JAVA / "bin/jcmd.exe", str(proc.pid), "Thread.print"],
                        cwd=sd,
                        stdout=out,
                        stderr=sp.STDOUT,
                        timeout=120,
                        creationflags=sp.CREATE_NO_WINDOW,
                    )
                code = proc.wait(timeout=900)
            print(
                sd.name,
                "normal shutdown",
                code,
                round(time.monotonic() - start, 2),
                "seconds",
                flush=True,
            )
            if code:
                raise RuntimeError("Backend failed to shut down")


class Driver:
    def __init__(self, cd, java=JAVA):
        self.cd = cd
        self.seq = 0
        self.interval = 0.25
        self.proc = run(cd, java=java)

    def input(self, text, timeout=60):
        check(self.proc, self.cd)
        temp = self.cd / "probe.tmp"
        temp.write_text(text, encoding="utf8")
        temp.rename(self.cd / ("request-" + str(self.seq)))
        dest = self.cd / ("reply-" + str(self.seq))
        self.seq += 1
        if text == "stop":
            return

        def received():
            check(self.proc, self.cd)
            # Windows may publish the name just before releasing the file handle.
            # Retry the read, never send the original game action twice. Empty is valid.
            try:
                return (dest.read_text(encoding="utf8", errors="replace"),)
            except (FileNotFoundError, PermissionError):
                return None

        reply = wait(received, timeout, text, self.interval)[0]
        if text.startswith("slot ") and reply.startswith("stale "):
            raise AssertionError((text, reply))
        return reply

    def until(self, fn, text="status", timeout=110):
        state = ""

        def next_frame():
            nonlocal state
            state = self.input(text, timeout)
            return state if fn(state) else None

        try:
            return wait(next_frame, timeout, text, self.interval)
        except TimeoutError:
            print("Last reply", state[:660], flush=True)
            raise

    def visible(self, title, timeout=120):
        return self.until(lambda x: title in x, timeout=timeout)

    def at(self, x, y, z, timeout=110, tolerance=1.2):
        def near(state):
            v = state.split()
            return (
                len(v) > 6
                and v[1] != "-"
                and all(abs(float(v[k + 2]) - r) <= tolerance for k, r in enumerate([x, y, z]))
            )

        return self.until(near, timeout=timeout)

    def press(self, name, title=None, index=0):
        time.sleep(0.47)
        matches = [
            row.split("|")
            for row in self.input("buttons").splitlines()
            if row.split("|")[0] == name and row.endswith("true")
        ]
        if len(matches) <= index:
            raise AssertionError((name, self.input("buttons")))
        x, y, w, h = map(int, matches[index][1:5])
        self.input(f"click {x + w // 2} {y + h // 2}")
        if title:
            self.visible(title, 16)

    def maximize(self):
        self.input("maximize")
        time.sleep(1.25)
        state = self.until(lambda s: s.endswith("true"), "window", 22)
        print("MAXIMIZED", state, flush=True)
        return tuple(map(int, state.split()[:2]))

    def picture(self, name):
        time.sleep(0.6)
        print(name, self.input("shot " + name), flush=True)
        wait(lambda: (self.cd / "screenshots" / (name + ".png")).is_file(), 30, "screenshot")

    def stop(self):
        if self.proc.poll() is None:
            self.input("stop")
        if self.proc.wait(timeout=160):
            raise RuntimeError("Client exited abnormally")


@contextlib.contextmanager
def client(cd, java=JAVA):
    c = Driver(cd, java)
    try:
        yield c
    except BaseException:
        if c.proc.poll() is None:
            c.stop()
        raise
    else:
        c.stop()
        verify_art(cd)
