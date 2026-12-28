"""Manual check of vanilla gameplay on the loopback proxy, using a clean game directory."""

import hashlib
import json
import os
import secrets
import shutil
import time
from pathlib import Path

from lab import ENC, identity, log, run, s, CLIENT_PACK, verify_art

CLIENT_SHA1 = "e877b6a07acd633fb3bb475002175cec036e7b87"


def classpath(version):
    """Local 26.3 game and official Windows libraries only. No loader or input probe."""
    data = json.loads((version / (version.name + ".json")).read_text(encoding="utf-8-sig"))
    if data["downloads"]["client"]["sha1"] != CLIENT_SHA1 or data["assets"] != "34":
        raise ValueError("A local Minecraft Java 26.3 installation is required")

    def checked(file, expected):
        with file.open("rb") as stream:
            if hashlib.file_digest(stream, "sha1").hexdigest() != expected:
                raise ValueError("Game file does not match the local manifest: " + file.name)
        return str(file)

    libraries = (version.parents[1] / "libraries").resolve()
    files = []
    for dep in data["libraries"]:
        artifact = dep.get("downloads", {}).get("artifact")
        if not artifact:
            continue
        if dep.get("rules") and not any(
            rule["action"] == "allow" and rule.get("os", {}).get("name") == "windows"
            for rule in dep["rules"]
        ):
            continue
        if "arm64" in dep["name"] or "windows-x86" in dep["name"]:
            continue
        file = (libraries / artifact["path"]).resolve(strict=True)
        if not file.is_relative_to(libraries) or not artifact["url"].startswith(
            "https://libraries.minecraft.net/"
        ):
            raise ValueError("Unexpected game library " + file.name)
        files.append(checked(file, artifact["sha1"]))
    if any("fabric" in Path(f).name.lower() or "mixin" in Path(f).name.lower() for f in files):
        raise ValueError("This test must use vanilla")
    # PCL can include the loader name in the filename of an unchanged official JAR.
    files.append(checked(version / (version.name + ".jar"), CLIENT_SHA1))
    print("Vanilla 26.3 verified", len(files) - 1, "libraries", flush=True)
    return os.pathsep.join(files)


def exercise(version, work, template, runtime, incoming, raid):
    root = work / "vanilla"
    root.mkdir()
    (root / "tmp").mkdir()
    shutil.copyfile(template / "options.txt", root / "options.txt")
    assert (template / "resourcepacks" / CLIENT_PACK).is_file()
    shutil.copytree(template / "resourcepacks", root / "resourcepacks")
    name = "RailFox"
    s.java_args(
        root / "run.args",
        [
            "-Xms256M",
            "-Xmx1536M",
            "-XX:ActiveProcessorCount=4",
            "--enable-native-access=ALL-UNNAMED",
            "-Djava.io.tmpdir=tmp",
            "-cp",
            classpath(version),
            "net.minecraft.client.main.Main",
            "--gameDir",
            root,
            "--assetIndex",
            runtime["index"],
            "--assetsDir",
            runtime["assets"],
            "--version",
            "26.3",
            "--accessToken",
            secrets.token_hex(12),
            "--username",
            name,
            "--uuid",
            identity(name)["uuid"].replace("-", ""),
            "--quickPlayMultiplayer",
            f"127.0.0.1:{incoming}",
            "--width",
            1280,
            "--height",
            820,
        ],
        ENC,
    )
    proc = run(root)
    print("Close only the vanilla test window after checking the menu.", flush=True)
    joined = False
    while proc.poll() is None:
        if not joined and "RailFox joined the game" in log(raid / "console.log"):
            print(
                "Vanilla connected. Use /raid, choose a map, take an F2 capture, then exit.",
                flush=True,
            )
            joined = True
        time.sleep(0.5)
    if proc.returncode != 0 or not joined:
        raise RuntimeError("Vanilla client did not complete the test. Inspect the isolated logs.")
    verify_art(root)
    if not list((root / "screenshots").glob("*.png")):
        raise AssertionError("Expected an F2 capture of the actual vanilla menu.")
    print(
        "VANILLA VIA VELOCITY LOGIN PASS. Inspect the F2 captures to verify interaction.",
        flush=True,
    )
