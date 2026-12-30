"""Local UI smoke matrix. No external address, account or existing world is accepted."""
import argparse
import ctypes
import hashlib
import json
import locale
import os
from pathlib import Path
import re
import secrets
import shutil
import socket
import struct
import subprocess
import sys
import tempfile
import time
import uuid
from zipfile import ZipFile

HERE = Path(__file__).resolve().parent
CODE = HERE.parent.parent
ROOT = CODE.parent
OUTPUT = CODE / "build" / "ui-smoke"
CASES = ("modded-admin", "modded", "plain", "plain-admin")
MARKET_CASES = ("modded-market-admin", "plain-market")
NATIVE = "MultiButtonDialogScreen"


def plan(case, stress=False):
    modded = case.startswith("modded")
    admin = modded and case.endswith("-admin")
    if case in MARKET_CASES:
        catalog = "ShopScreen" if modded else NATIVE
        market = "StockScreen" if modded else NATIVE
        pages = [
            ("home", "contribution", "ContributionScreen" if modded else NATIVE, "贡献值"),
            ("catalog", "shop", catalog, "系统商店"),
            ("order", "shop review 1 1", catalog, "商店" if modded else "核对"),
            ("market", "ct stock", market, "股票市场"),
            ("portfolio", "contribution stock portfolio", market, "我的股票"),
            ("compare", "stock compare", "StockAnalysisScreen" if modded else NATIVE, "比较"),
            ("catalog-return", "shop", catalog, "系统商店"),
        ]
        if admin:
            pages.append(("catalog-admin", "shop admin", catalog, "商品管理"))
        return pages
    page = "ServerPageScreen" if modded else NATIVE
    pages = [
        ("home", "contribution", "ContributionScreen" if modded else NATIVE, "贡献值"),
        ("hub", "contribution hub", page, "待办"),
        ("search", "contribution hub find 服务器", page, "搜索"),
        ("style", "contribution hub style", page, "外观"),
        ("economy", "contribution admin economy", page if admin else "deny", "经济"),
        ("monthly", "monthly", page, "月报"),
        ("archive", "monthly list", page, "月报"),
        ("hall", "chronicle hall", page, "荣誉"),
        ("timeline", "chronicle timeline", page, "时间轴"),
        ("order", "shop review 1 1", "ShopScreen" if modded else NATIVE, "商店" if modded else "核对"),
        ("compare", "stock compare", "StockAnalysisScreen" if modded else NATIVE, "比较"),
        ("investment", "stock record detail", page, "投资"),
    ]
    if stress:
        pages.extend([
            ("long-query", "contribution hub find 服务器仓库物流查询NoMatchingEntryABC123", page, "搜索"),
            ("directory", "contribution hub features", page, "全部入口"),
            ("empty", "chronicle timeline 1972-01 manual", page, "时间轴"),
            ("ranking", "contribution ui ranking balance 0", "ContributionScreen" if modded else NATIVE, ""),
        ])
        if admin:
            pages.extend([
                ("accounts", "contribution ui admin", "ContributionScreen", "账户"),
                ("revoke", "deop {test_player}", "deny", ""),
                ("revoked-economy", "contribution admin economy", "deny", ""),
                ("revoked-accounts", "contribution ui admin", "ContributionScreen", "暂时无法执行"),
                ("player-after-revoke", "contribution", "ContributionScreen", "贡献值"),
            ])
    return pages


def size(spec):
    match = re.fullmatch(r"(\d{3,4})x(\d{3,4})@([1-8])", spec)
    if not match:
        raise ValueError("Window format must be WIDTHxHEIGHT@SCALE")
    width, height, scale = map(int, match.groups())
    if width // scale < 320 or height // scale < 240:
        raise ValueError("Minecraft would reduce the requested GUI scale")
    return width, height, scale


def write_json(path, data):
    path.write_text(json.dumps(data, ensure_ascii=False, indent=2), encoding="utf-8")


def java_args(file, args, encoding):
    def quote(arg):
        text = str(arg)
        if any(c in text for c in '"\n\r'):
            raise ValueError("Invalid JVM argument")
        return '"' + text.replace(chr(92), "/") + '"'
    file.write_text("\n".join(map(quote, args)) + "\n", encoding=encoding)


def load(options):
    data = json.loads(options.paths.read_text(encoding="utf-8-sig"))
    jar = Path(options.mod or data["archive"]).resolve(strict=True)
    api = Path(data["api"]).resolve(strict=True)
    assets = options.assets.resolve(strict=True)
    candidates = list((assets / "indexes").glob(data["minecraft"] + "-*.json"))
    if len(candidates) != 1 and not options.asset_index:
        raise ValueError("Specify the matching --asset-index from the local Loom cache")
    index = options.asset_index or candidates[0].stem
    if not (assets / "indexes" / (index + ".json")).is_file():
        raise ValueError("Missing asset index")
    cp = {}
    for key in ("client", "server"):
        files = [Path(p).resolve(strict=True) for p in data[key].strip().split(os.pathsep) if p.endswith(".jar")]
        if not files or any(f.name.startswith("CSU-YSU-contribution-system") for f in files):
            raise ValueError("Classpath must contain only dependency JARs")
        cp[key] = os.pathsep.join(map(str, files))
    return dict(cp, archive=jar, api=api, assets=assets, index=index, version=data["minecraft"])


def compile_probe(directory, java_home, client):
    classes = directory / "classes"
    classes.mkdir()
    args = directory / "javac.args"
    java_args(args, ["-proc:none", "-encoding", "UTF-8", "-cp", client, "-d", classes, HERE / "UiSmokeProbe.java"], "utf-8")
    subprocess.run([java_home / "bin" / "javac", "@" + str(args)], check=True)
    jar = directory / "probe.jar"
    with ZipFile(jar, "w") as archive:
        archive.writestr("fabric.mod.json", json.dumps({
            "schemaVersion": 1, "id": "contribution_smoke", "version": "1.0.0",
            "environment": "client", "entrypoints": {"client": ["smoke.UiSmokeProbe"]},
        }))
        for file in classes.rglob("*.class"):
            archive.write(file, file.relative_to(classes).as_posix())
    return jar


def stage(directory, case, window, runtime, probe, maximize, stress):
    server = directory / "server"
    client = directory / "client"
    server.mkdir(parents=True)
    (client / "tmp").mkdir(parents=True)
    with socket.socket() as sock:
        sock.bind(("127.0.0.1", 0))
        port = sock.getsockname()[1]
    name = "UI" + secrets.token_hex(6)
    uid = uuid.UUID(bytes=hashlib.md5(("OfflinePlayer:" + name).encode(), usedforsecurity=False).digest(), version=3)
    player = dict(name=name, uuid=str(uid))
    write_json(directory / "scenario.json", {"case": case, "window": window, "maximize": maximize, "client_c1": runtime["client_c1"], "stress": stress})
    write_json(server / "whitelist.json", [player])
    write_json(server / "ops.json", [dict(player, level=4, bypassesPlayerLimit=False)] if case.endswith("-admin") else [])
    settings = {
        "server-ip": "127.0.0.1", "server-port": port, "online-mode": "false", "enable-rcon": "false",
        "enable-query": "false", "white-list": "true", "enforce-whitelist": "true", "enforce-secure-profile": "false",
        "pause-when-empty-seconds": 0, "difficulty": "peaceful", "gamemode": "creative", "view-distance": 4,
        "simulation-distance": 5, "level-name": "world", "level-seed": 64, "spawn-protection": 0,
        "level-type": "minecraft:flat", "generate-structures": "false",
        "generator-settings": json.dumps({"biome": "minecraft:plains", "layers": [
            {"height": 1, "block": "minecraft:bedrock"},
            {"height": 2, "block": "minecraft:dirt"},
            {"height": 1, "block": "minecraft:grass_block"},
        ]}, separators=(",", ":")),
    }
    (server / "server.properties").write_text("".join(f"{k}={v}\n" for k, v in settings.items()), encoding="ascii")
    width, height, scale = size(window)
    (client / "options.txt").write_text(
        "version:5000\nonboardAccessibility:false\ntutorialStep:none\npauseOnLostFocus:false\nfullscreen:false\n"
        f"guiScale:{scale}\nenableVsync:false\nmaxFps:50\nrenderDistance:5\nsimulationDistance:5\n"
        "soundCategory_master:0.0\nshowAutosaveIndicator:false\nlang:zh_cn\n", encoding="ascii")
    (client / "plan.tsv").write_text("".join("\t".join(row).replace("{test_player}",name)+"\n" for row in plan(case, stress)), encoding="utf-8")
    modded = case.startswith("modded")
    mods = [probe, runtime["archive"]] if modded else [probe]
    java_args(server / "run.args", [
        "-Xms256M", "-Xmx1536M", "-XX:ActiveProcessorCount=3", "-Dfabric.development=false", "-XX:ErrorFile=hs_err_pid%p.log",
        "-Dfabric.addMods=" + os.pathsep.join(map(str, [runtime["archive"], runtime["api"]])),
        "-cp", runtime["server"], "net.fabricmc.loader.impl.launch.knot.KnotServer", "nogui",
    ], locale.getencoding())
    java_args(client / "run.args", [
        *(["-XX:TieredStopAtLevel=1"] if runtime["client_c1"] else []),
        "-Xms512M", "-Xmx2048M", "-XX:ActiveProcessorCount=4", "--enable-native-access=ALL-UNNAMED", "-XX:ErrorFile=hs_err_pid%p.log",
        "-Djava.io.tmpdir=tmp", "-Dfabric.development=true", "-Dfabric.defaultModDistributionNamespace=official",
        "-Dfabric.defaultMixinRemapType=static", "-Dfabric.addMods=" + os.pathsep.join(map(str, mods)),
        "-Dsmoke.modded=" + str(modded).lower(), "-Dsmoke.maximized=" + str(maximize).lower(),
        "-cp", runtime["client"], "net.fabricmc.loader.impl.launch.knot.KnotClient",
        "--gameDir", client, "--assetIndex", runtime["index"], "--assetsDir", runtime["assets"],
        "--version", runtime["version"], "--accessToken", secrets.token_hex(12), "--username", name, "--uuid", uid.hex,
        "--quickPlayMultiplayer", f"127.0.0.1:{port}", "--width", width, "--height", height,
    ], locale.getencoding())


def check(directory, case, stress=False):
    client = directory / "client"
    expected = plan(case, stress)
    if not (client / "finished.txt").is_file() or not (client / "checks.tsv").is_file():
        phases = read_log(client / "phases.tsv").splitlines()
        last = phases[-1] if phases else "no client tick"
        raise ValueError(f"Incomplete client trace after {last}. See server.log and client.log")
    rows = (client / "checks.tsv").read_text(encoding="utf-8").splitlines()
    if (client / "finished.txt").read_text().strip() != str(len(expected)) or len(rows) != len(expected):
        raise ValueError("Client exited without observing every requested page")
    summary = []
    screenshots = set()
    for row, (title, _, types, _) in zip(rows, expected, strict=True):
        observed, actual, w, h, gui_w, gui_h = row.split("\t")
        if observed != title or actual not in types.split(","):
            raise ValueError(f"Unexpected screen at {title}")
        if int(gui_w) < 320 or int(gui_h) < 240:
            raise ValueError("Unexpected GUI dimensions")
        if actual != "deny":
            png = client / "screenshots" / (title + ".png")
            with png.open("rb") as image:
                header = image.read(24)
            if header[:8] != b"\x89PNG\r\n\x1a\n" or struct.unpack(">II", header[16:24]) != (int(w), int(h)):
                raise ValueError("Unexpected screenshot dimensions for " + title)
            screenshots.add(png.name)
        summary.append({"page": observed, "type": actual, "gui": f"{gui_w}x{gui_h}"})
    if {p.name for p in (client / "screenshots").glob("*.png")} != screenshots:
        raise ValueError("Unexpected screenshot set")
    return summary

def read_log(file):
    return file.read_text(encoding="utf-8", errors="replace") if file.exists() else ""


def seed(server):
    # These commands only run against a fresh server started by this process.
    for i in range(12):
        name = "M" + secrets.token_hex(7) + "M"
        server.stdin.write(f"contribution admin account create {uuid.uuid4()} {name}\n".encode("ascii"))
        server.stdin.flush()
        time.sleep(0.3)
        server.stdin.write(f'contribution admin balance add {name} {2147483647-i} "sample" true\n'.encode("ascii"))
        server.stdin.flush()
        time.sleep(0.3)


def memory_sample():
    """Return Windows system-wide commit headroom. Free RAM is not the same quantity."""
    if os.name != "nt":
        return None

    class MemoryStatus(ctypes.Structure):
        _fields_ = [("length", ctypes.c_uint32), ("load", ctypes.c_uint32)] + [
            (name, ctypes.c_uint64) for name in
            ("ram", "ram_free", "commit", "commit_free", "virtual", "virtual_free", "extended")
        ]

    record = MemoryStatus()
    record.length = ctypes.sizeof(record)
    if not ctypes.windll.kernel32.GlobalMemoryStatusEx(ctypes.byref(record)):
        raise ctypes.WinError()
    return {"commit_free_mib": record.commit_free >> 20, "ram_free_mib": record.ram_free >> 20}


def wait_for_memory(report, side, timeout=180, sample=memory_sample):
    minimum = 4096 if side == "server" else 3072
    start = time.monotonic()
    while True:
        measured = sample()
        if measured is None:
            return
        report["before_" + side] = measured
        if measured["commit_free_mib"] >= minimum:
            return
        if time.monotonic() - start >= timeout:
            raise RuntimeError(f"Not enough Windows commit headroom before {side} startup: {measured}")
        time.sleep(3)


def launch(directory, java, case, eula, stress):
    report = {"case": case, "stress": stress, "status": "started", "started_utc": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())}
    path = directory / "status.json"
    write_json(path, report)
    if not eula or "eula=true" not in read_log(eula).splitlines():
        raise ValueError("Provide the already accepted local test server eula.txt with --eula")
    (directory / "server" / "eula.txt").write_text("eula=true\n", encoding="ascii")
    processes = {}

    def process(side):
        wait_for_memory(report, side)
        with (directory / (side + ".log")).open("wb") as file:
            p = subprocess.Popen([java, "@run.args"], cwd=directory / side, stdin=subprocess.PIPE,
                                 stdout=file, stderr=subprocess.STDOUT, creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0))
        processes[side] = p
        report[side] = {"pid": p.pid}
        write_json(path, report)
        return p

    try:
        server = process("server")
        deadline = time.monotonic() + 240
        while time.monotonic() < deadline:
            if server.poll() is not None:
                raise RuntimeError("Server failed to start")
            log = read_log(directory / "server.log")
            if "Done (" in log and "Database is available" in log:
                break
            if "Database startup failed" in log:
                raise RuntimeError("Server database unavailable")
            time.sleep(1)
        else:
            raise TimeoutError("Server did not report startup and database readiness")
        report["server_ready_utc"] = time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())
        if stress:
            seed(server)
            server.stdin.write(b"contribution admin economy daily\n")
            server.stdin.flush()
        client = process("client")
        if client.wait(timeout=420) != 0:
            raise RuntimeError("Abnormal client exit")
        report["pages"] = check(directory, case, stress)
        if stress and "UTC  " not in read_log(directory / "server.log"):
            raise ValueError("Console economy report missing")
        if server.poll() is not None:
            raise RuntimeError("Unexpected server exit")
        report["status"] = "pass"
    except BaseException as error:
        report["status"] = "fail"
        report["failure"] = str(error)
        raise
    finally:
        try:
            server = processes.get("server")
            if server and server.poll() is None:
                server.stdin.write(b"stop\n")
                server.stdin.flush()
                try:
                    server.wait(timeout=300)
                except subprocess.TimeoutExpired:
                    report["failure"] = "Server still saving after 300 seconds. Process left running."
                    raise
        finally:
            for side, p in processes.items():
                code = p.poll()
                report[side].update(exit_code=code, exit_hex=f"0x{code & 0xffffffff:08X}" if code is not None else None)
                if code != 0:
                    report["status"] = "fail"
            report["memory_at_exit"] = memory_sample()
            report["finished_utc"] = time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())
            phases = read_log(directory / "client" / "phases.tsv").splitlines()
            report["last_phase"] = phases[-1] if phases else None
            report["crash_files"] = [str(p.relative_to(directory)) for mask in ("**/hs_err_pid*.log", "**/crash-reports/*.txt")
                                     for p in directory.glob(mask)]
            if report["crash_files"]:
                report["status"] = "fail"
            write_json(path, report)
            print(json.dumps({"case": case, "status": report["status"], "client": report.get("client"), "server": report.get("server")}), flush=True)
    if report["status"] != "pass":
        raise RuntimeError("Process or crash-file checks failed")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--paths", type=Path, default=OUTPUT / "paths" / "paths.json")
    parser.add_argument("--jdk", type=Path, default=ROOT / ".jdk" / "microsoft-jdk-25.0.4")
    parser.add_argument("--mod", type=Path)
    parser.add_argument("--output", type=Path, default=OUTPUT,
                        help="Directory for new isolated cases, including their worlds and logs")
    parser.add_argument("--assets", type=Path, default=ROOT / ".gradle-home" / "caches" / "fabric-loom" / "assets")
    parser.add_argument("--asset-index")
    parser.add_argument("--cases", default=",".join(CASES))
    parser.add_argument("--sizes", default="1280x960@4,1920x1014@3")
    parser.add_argument("--maximized", action="store_true")
    parser.add_argument("--client-c1", action="store_true", help="Diagnostic only: limit compilation to C1 in the temporary test client")
    parser.add_argument("--stress", action="store_true", help="Add long/empty searches and seed synthetic high balances in the test world")
    parser.add_argument("--launch", action="store_true")
    parser.add_argument("--eula", type=Path)
    parser.add_argument("--check", type=Path, help="Recheck a completed case directory without starting Java")
    options = parser.parse_args()
    if options.check:
        report = json.loads((options.check / "status.json").read_text(encoding="utf-8"))
        if report["status"] != "pass" or any(report[k]["exit_code"] != 0 for k in ("client", "server")):
            raise ValueError("A previous launch was incomplete or abnormal")
        print(json.dumps(check(options.check, report["case"], report.get("stress", False)), ensure_ascii=False))
        return
    cases = options.cases.split(",")
    sizes = options.sizes.split(",")
    if any(case not in CASES + MARKET_CASES for case in cases):
        parser.error("Unknown client mode")
    for spec in sizes:
        size(spec)
    if not options.launch:
        print("PREPARE_ONLY (use --launch to run locally)")
    runtime = load(options)
    runtime["client_c1"] = options.client_c1
    output = options.output.resolve()
    output.mkdir(parents=True, exist_ok=True)
    run = Path(tempfile.mkdtemp(prefix="run-", dir=output))
    print("UI_SMOKE", run, flush=True)
    # Never hold a lock on Gradle's distributable while the server is saving a world.
    archive = run / "contribution.jar"
    shutil.copyfile(runtime["archive"], archive)
    with ZipFile(archive) as jar:
        if json.loads(jar.read("fabric.mod.json"))["id"] != "contribution" or jar.testzip() is not None:
            raise ValueError("The copied mod is not a complete contribution archive")
    runtime["archive"] = archive
    jdk = options.jdk.resolve(strict=True)
    probe = compile_probe(run, jdk, runtime["client"])
    failed = []
    for case in cases:
        for spec in sizes:
            target = run / f"{case}-{spec}"
            stage(target, case, spec, runtime, probe, options.maximized, options.stress)
            if options.launch:
                try:
                    launch(target, jdk / "bin" / "java", case, options.eula, options.stress)
                except (OSError, ValueError, RuntimeError, subprocess.SubprocessError) as error:
                    failed.append(target.name)
                    print("FAILED", target.name, str(error), file=sys.stderr, flush=True)
                    if isinstance(error, subprocess.TimeoutExpired):
                        raise
    if failed:
        raise SystemExit("UI_SMOKE_FAILED: " + ", ".join(failed))
    print("UI_SMOKE_PASS" if options.launch else "UI_SMOKE_READY")


if __name__ == "__main__":
    main()
