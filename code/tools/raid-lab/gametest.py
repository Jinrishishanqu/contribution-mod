"""Use Fabric API's actual GameTestServer in a disposable directory, without a game window."""

import argparse
import json
import os
import shutil
import subprocess as sp
from pathlib import Path
from xml.etree import ElementTree as ET
from zipfile import ZipFile

from lab import ENC, HERE, JAVA, command, environment, log, port, run, s, wait


def test(eula, all_slots):
    if "eula=true" not in log(eula).splitlines():
        raise ValueError("Pass an existing test EULA")
    work, runtime = environment("gametest-")
    classes = work / "test-classes"
    classes.mkdir()
    source = HERE / "ArenaGameTest.java"
    args = work / "javac.args"
    s.java_args(
        args,
        [
            "-proc:none",
            "-encoding",
            "UTF-8",
            "-cp",
            os.pathsep.join([runtime["client"], str(runtime["archive"])]),
            "-d",
            classes,
            source,
        ],
        "utf-8",
    )
    sp.run([JAVA / "bin/javac.exe", "@" + str(args)], check=True, creationflags=sp.CREATE_NO_WINDOW)
    probe = work / "arena-test.jar"
    with ZipFile(probe, "w") as archive:
        archive.writestr(
            "fabric.mod.json",
            json.dumps(
                {
                    "schemaVersion": 1,
                    "id": "contribution_raid_lab",
                    "version": "1.0.0",
                    "environment": "server",
                    "entrypoints": {"fabric-gametest": ["smoke.ArenaGameTest"]},
                }
            ),
        )
        for file in classes.rglob("*.class"):
            archive.write(file, file.relative_to(classes).as_posix())
    shutil.copyfile(eula, work / "eula.txt")
    (work / "server.properties").write_text(
        f"server-ip=127.0.0.1\nserver-port={port()}\nwhite-list=true\nonline-mode=false\n"
        "enable-query=false\nenable-rcon=false\ngenerate-structures=false\n",
        encoding="ascii",
    )
    # The aggregate Fabric API JAR excludes the development-only GameTest modules.
    (gametest,) = (
        Path(f)
        for f in runtime["server"].split(os.pathsep)
        if Path(f).name.startswith("fabric-gametest-api-v1-")
    )
    mods = os.pathsep.join(map(str, [runtime["archive"], runtime["api"], gametest, probe]))
    report = work / "arena.xml"
    s.java_args(
        work / "run.args",
        [
            "-XX:ActiveProcessorCount=4",
            "-Xms256M",
            "-Xmx2200M" if all_slots else "-Xmx1640M",
            "-Xlog:gc,safepoint:file=pauses.log:timemillis,uptime,level,tags",
            "-Dfabric.development=false",
            "-Dsmoke.allSlots=" + str(all_slots).lower(),
            "-Dfabric-api.gametest",
            "-Dfabric-api.gametest.report-file=" + str(report),
            "-Dfabric-api.gametest.filter=contribution_raid_lab:*",
            "-Dfabric.addMods=" + mods,
            "-cp",
            runtime["server"],
            "net.fabricmc.loader.impl.launch.knot.KnotServer",
            "nogui",
        ],
        ENC,
    )
    proc = run(work)
    try:

        def completed():
            if proc.poll() is not None:
                return True
            if "Done (" in log(work / "console.log"):
                raise RuntimeError("Fabric GameTestServer did not start")
            return False

        wait(completed, 840, "Fabric GameTestServer")
    finally:
        if proc.poll() is None:
            command(proc, "stop")
            proc.wait(timeout=900)
    code = proc.returncode
    output = log(work / "console.log")
    for line in output.splitlines():
        if "ARENA_" in line:
            print(line, flush=True)
    if code != 0 or not report.is_file():
        raise RuntimeError(output[-1900:])
    cases = ET.parse(report).findall(".//testcase")
    if (
        len(cases) != 1
        or any(
            c.find("failure") is not None
            or c.find("error") is not None
            or c.find("skipped") is not None
            for c in cases
        )
        or "ARENA_RESET_PASS" not in output
    ):
        raise AssertionError(log(report)[-1250:])
    print("FABRIC GAMETEST PASS", flush=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--eula", type=Path, required=True)
    parser.add_argument(
        "--all-slots", action="store_true", help="Build four arenas concurrently twice"
    )
    opt = parser.parse_args()
    test(opt.eula, opt.all_slots)
