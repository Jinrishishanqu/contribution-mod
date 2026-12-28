"""Profile consecutive large terrain resets in a temporary dedicated server with no clients."""

import argparse
import json
import os
import re
import subprocess as sp
from pathlib import Path
from zipfile import ZipFile

from lab import ENC, HERE, JAVA, check, log, prepare, server, stage, wait, s


def test(eula, tier, memory):
    work, runtime, probe = prepare("reuse-")
    sd, _ = stage(work, runtime, probe, eula, modded=True)
    out = work / "server-probe-classes"
    out.mkdir()
    args = work / "probe.args"
    s.java_args(
        args,
        [
            "-proc:none",
            "-encoding",
            "UTF-8",
            "-cp",
            os.pathsep.join([runtime["client"], runtime["server"], str(runtime["archive"])]),
            "-d",
            out,
            HERE / "ArenaLoadProbe.java",
        ],
        "utf-8",
    )
    sp.run([JAVA / "bin/javac.exe", "@" + str(args)], check=True, creationflags=sp.CREATE_NO_WINDOW)
    (sd / "mods").mkdir(exist_ok=True)
    with ZipFile(sd / "mods/arena-probe.jar", "w") as package:
        package.writestr(
            "fabric.mod.json",
            json.dumps(
                {
                    "schemaVersion": 1,
                    "id": "raid_load_probe",
                    "version": "1.0.0",
                    "environment": "server",
                    "entrypoints": {"server": ["smoke.ArenaLoadProbe"]},
                }
            ),
        )
        for path in out.rglob("*.class"):
            package.write(path, path.relative_to(out).as_posix())
    props = sd / "server.properties"
    props.write_text(
        re.sub(r"(?m)^pause-when-empty-seconds=.*$", "pause-when-empty-seconds=-1", log(props)),
        encoding="ascii",
    )
    config = sd / "run.args"
    base = config.read_text(encoding=ENC).replace("-Xmx960M", f"-Xmx{memory}M")
    config.write_text(
        f"-XX:TieredStopAtLevel={tier}\n-Dprobe.raid.reuse=true\n" + base, encoding=ENC
    )
    with server(sd) as proc:

        def finished():
            check(proc, sd)
            return "REUSE_PASS" in log(sd / "console.log")

        wait(finished, 960, "repeated arena resets")
        progress = [
            line.split("REUSE_STEP ")[-1]
            for line in log(sd / "console.log").splitlines()
            if "REUSE_STEP " in line
        ]
        assert len(progress) == 8
        print("\n".join(progress), flush=True)
        profile(sd)
    print("REUSE PASS", flush=True)


def profile(sd):
    sp.run(
        [
            JAVA / "bin/java.exe",
            "-XX:ActiveProcessorCount=2",
            "-XX:TieredStopAtLevel=1",
            "-Xmx256m",
            HERE / "ArenaProfile.java",
            sd / "arena.jfr",
        ],
        check=True,
        creationflags=sp.CREATE_NO_WINDOW,
    )


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--eula", required=True, type=Path)
    parser.add_argument("--tier", type=int, choices=[1, 4], default=1)
    parser.add_argument("--memory", type=int, choices=[960, 1536, 2048], default=960)
    options = parser.parse_args()
    test(options.eula, options.tier, options.memory)
