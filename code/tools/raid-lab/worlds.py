"""Create two clean, paired, player-free saves in the lab. Installation is a separate explicit operation."""

import argparse
import gzip
import json
import os
import secrets
import shutil
import tempfile
import uuid
from pathlib import Path

from lab import BUILD, ENC, ROOT, check, command, log, port, run, s, wait

NAMES = ("生电", "搜打撤")


def verify(world):
    name = world.name
    nbt = gzip.decompress((world / "level.dat").read_bytes())
    if name.encode() not in nbt or b"26.3" not in nbt:
        raise ValueError("Unexpected world metadata")
    if list((world / "players").rglob("*.dat")) or list(world.rglob("*.mv.db")):
        raise ValueError("Only new, player-free worlds may be installed")
    raid = name == NAMES[1]
    generator = gzip.decompress((world / "data/minecraft/world_gen_settings.dat").read_bytes())
    if raid:
        if any(
            (world / "dimensions/minecraft" / key).exists() for key in ("the_end", "the_nether")
        ):
            raise ValueError("Extra dimensions found")
        if (
            b"minecraft:air" not in generator
            or b"minecraft:the_void" not in generator
            or b"minecraft:bedrock" in generator
        ):
            raise ValueError("Not a void world")
    elif b"minecraft:noise" not in generator:
        raise ValueError("Expected normal terrain")
    marker = json.loads(log(world / "contribution/gameplay.json"))
    if marker["mode"] != ("raid" if raid else "survival"):
        raise ValueError("Wrong gameplay marker")
    return str(uuid.UUID(marker["localPair"]))


def generate(root, name, eula, group, cp, mods):
    raid = name == NAMES[1]
    mode = "raid" if raid else "survival"
    home = root / mode
    home.mkdir()
    world = home / name
    shutil.copyfile(eula, home / "eula.txt")
    settings = {
        "server-ip": "127.0.0.1",
        "server-port": port(),
        "white-list": "true",
        "enforce-whitelist": "true",
        "online-mode": "false",
        "enable-rcon": "false",
        "enable-query": "false",
        "level-name": name.encode("unicode_escape").decode(),
        "gamemode": "adventure" if raid else "survival",
        "difficulty": "normal",
        "level-seed": secrets.randbits(62),
        "view-distance": 4,
        "simulation-distance": 4,
        "spawn-protection": 0,
        "generate-structures": "false" if raid else "true",
        "level-type": "minecraft:flat" if raid else "minecraft:normal",
    }
    if raid:
        settings["generator-settings"] = json.dumps(
            {
                "biome": "minecraft:the_void",
                "layers": [{"block": "minecraft:air", "height": 1}],
                "structure_overrides": [],
            },
            separators=(",", ":"),
        )
        (world / "contribution").mkdir(parents=True)
        s.write_json(world / "contribution/gameplay.json", dict(mode="raid"))
    (home / "server.properties").write_text(
        "".join(f"{k}={v}\n" for k, v in settings.items()), encoding="ascii"
    )
    s.java_args(
        home / "run.args",
        [
            "-XX:ActiveProcessorCount=3",
            "-Xms512M",
            "-Xmx2048M",
            "-Dfabric.development=false",
            *(["-Dfabric.addMods=" + mods] if raid else []),
            "-cp",
            cp,
            "net.fabricmc.loader.impl.launch.knot.KnotServer",
            "nogui",
        ],
        ENC,
    )
    proc = run(home)

    def ready():
        check(proc, home)
        data = log(home / "console.log")
        if (
            "could not be loaded" in data
            or "Exception in server tick" in data
            or "Raid session aborted" in data
        ):
            raise RuntimeError("See " + str(home / "console.log"))
        return "Done (" in data and (not raid or "Raid hub ready" in data)

    try:
        wait(ready, 500, "save creation")
        command(proc, "save-all flush")
    finally:
        if proc.poll() is None:
            command(proc, "stop")
            if proc.wait(timeout=960):
                raise RuntimeError("Backend stopped abnormally")
    if raid and "Raid void dimension count=1" not in log(home / "console.log"):
        raise ValueError("Expected one dimension")
    target = root / "saves" / name
    shutil.copytree(
        world,
        target,
        ignore=shutil.ignore_patterns(
            "session.lock", "level.dat_old", "players", "*.log", "contribution"
        ),
    )
    (target / "contribution").mkdir()
    s.write_json(target / "contribution/gameplay.json", dict(mode=mode, localPair=group))
    if verify(target) != group:
        raise ValueError("Pairing failed")
    print("Verified", name, flush=True)


def create(eula):
    if "eula=true" not in log(eula).splitlines():
        raise ValueError("Pass an existing test EULA")
    paths = json.loads(
        (ROOT / "code/build/ui-smoke/paths/paths.json").read_text(encoding="utf-8-sig")
    )
    cp = os.pathsep.join(
        str(Path(p).resolve(strict=True))
        for p in paths["server"].split(os.pathsep)
        if p.endswith(".jar")
    )
    if any("CSU-YSU-" in p for p in cp.split(os.pathsep)):
        raise ValueError("Unexpected mod in stock server classpath")
    mods = os.pathsep.join(str(Path(paths[k]).resolve(strict=True)) for k in ("archive", "api"))
    group = str(uuid.uuid4())
    BUILD.mkdir(parents=True, exist_ok=True)
    root = Path(tempfile.mkdtemp(dir=BUILD, prefix="worlds-"))
    print(root, flush=True)
    for name in reversed(NAMES):
        generate(root, name, eula, group, cp, mods)
    (BUILD / "staged.txt").write_text(str(root / "saves"), encoding="utf8")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--eula", type=Path, required=True)
    create(parser.parse_args().eula)
