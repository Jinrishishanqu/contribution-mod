"""Open staged save copies repeatedly in one client and check role and shared ledger lifecycle."""

import argparse
import json
import os
import pathlib
import shutil
import time

from landings import arrival
from lab import BUILD, ENC, check_receipts, client, log, prepare, stage, wait


def test(eula, mods=None):
    work, runtime, probe = prepare("integrated-")
    if mods:
        runtime["client"] = os.pathsep.join(
            j for j in runtime["client"].split(os.pathsep) if "net.fabricmc.fabric-api" not in j
        )
    _, cd = stage(work, runtime, probe, eula, modded=True, window="1440x900@3")
    args = (cd / "run.args").read_text(encoding=ENC).splitlines()
    if mods:
        # Use only local mod JARs in a disposable gameDir. No launcher profile, config, credentials or saves.
        (cd / "mods").mkdir(exist_ok=True)
        for jar in mods.glob("*.jar"):
            if not jar.name.startswith("CSU-YSU-contribution-system-"):
                shutil.copyfile(jar, cd / "mods" / jar.name)
        assert len(list((cd / "mods").glob("fabric-api-*.jar"))) == 1
        print("Local mod set", len(list((cd / "mods").glob("*.jar"))), flush=True)
        args = [
            arg.replace("-Dfabric.development=true", "-Dfabric.development=false").replace(
                "-Xmx1408M", "-Xmx4150M"
            )
            for arg in args
        ]
    pos = args.index('"--quickPlayMultiplayer"')
    del args[pos : pos + 2]
    args = [arg.replace("-Xmx1408M", "-Xmx2304M") for arg in args]
    (cd / "run.args").write_text("\n".join(args) + "\n", encoding=ENC)
    source = pathlib.Path(log(BUILD / "staged.txt").strip()).resolve(strict=True)
    assert source.is_relative_to(BUILD.resolve()) and source.name == "saves"
    pair = None
    for name in ["生电", "搜打撤"]:
        shutil.copytree(source / name, cd / "saves" / name)
        uid = json.loads(log(cd / "saves" / name / "contribution/gameplay.json"))["localPair"]
        assert not pair or pair == uid
        pair = uid
    with client(cd) as c:

        def open_save(name):
            c.visible("TitleScreen", timeout=350)
            previous = log(cd / "console.log").count("Database is available for server_id=")
            c.input("world " + name, 130)
            status = c.until(lambda s: s.startswith("- ") and len(s.split()) >= 7, timeout=320)
            count = 1 if name == "搜打撤" else 3
            level = c.input("integrated")
            print(name, level, status, flush=True)
            assert level.startswith("levels " + str(count) + " "), level
            wait(
                lambda: (
                    log(cd / "console.log").count("Database is available for server_id=") > previous
                ),
                90,
                "DB ready",
            )
            time.sleep(3)
            return status.split()[1]

        def leave():
            c.input("leave", 900)
            c.visible("TitleScreen", 150)
            assert c.input("integrated") == "no integrated world"

        uuid = open_save("生电")
        c.input("testInventory")
        c.until(lambda t: "3 铁锭" in t, "read", 15)
        c.input("testCredit")
        c.input("command raid")
        time.sleep(3)
        assert c.input("status").startswith("- ")
        c.picture("survival")
        leave()
        assert open_save("搜打撤") == uuid
        c.at(8.5, 81, 12.5)
        assert not c.input("read")
        c.picture("dispatch")
        c.input("command raid")
        c.visible("集结大厅", 16)
        c.press("补给", "补给")
        c.press("兑换战备", "核对交易")
        c.press("确认交易", "补给")
        time.sleep(0.9)
        c.press("出击", "集结大厅")
        c.until(lambda b: "我的战报" in b, "buttons", 12)
        c.picture("raid")
        c.press("地图", "地图选择")
        c.press("霜港冷库", "集结大厅")
        c.press("准备出发", "确认出击")
        c.press("确认出击")
        arrival(c, "frost", compass=False)
        c.picture("solo")
        c.input("testExit")
        c.visible("已撤离", 25)
        c.input("close")
        time.sleep(0.8)
        leave()
        assert open_save("生电") == uuid
        assert "3 铁锭" in c.input("read")
        c.input("command raid")
        time.sleep(0.8)
        assert c.input("status").startswith("- ")
        leave()
        assert open_save("搜打撤") == uuid
        assert not c.input("read")
        c.input("command raid vanilla")
        after = c.visible("集结大厅", 19)
        print("Shared balance", after, flush=True)
        assert "战备 360" in after
        c.input("slot 3 PICKUP")
        c.visible("补给", 20)
        c.input("slot 49 PICKUP")
        c.until(lambda t: "本周已兑换" in t, "read", 15)
        c.input("close")
        time.sleep(0.7)
        leave()
    assert (cd / "contribution-pairs" / pair / "contribution.mv.db").is_file()
    assert not list((cd / "saves").rglob("*.mv.db"))
    data = log(cd / "console.log")
    for line in data.splitlines():
        if "/ERROR]" in line and "Realms" not in line and "user properties" not in line:
            print("CLIENT ISSUE", line[:160], flush=True)
    assert data.count("Raid void dimension count=1") == 2
    assert "Exception in server tick" not in data and "Raid operation failed" not in data
    check_receipts(cd / "saves", world="生电")
    cases = check_receipts(cd / "saves", ["EXTRACTED"], [("EXCHANGE", 200)], world="搜打撤")
    assert cases[0]["theme"] == "frost" and cases[0]["earned"] == 160 and cases[0]["credits"] == 360
    print("INTEGRATED PASS", flush=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--eula", type=pathlib.Path, required=True)
    parser.add_argument(
        "--mods",
        type=pathlib.Path,
        help="Optional trusted 26.3 mods folder to copy into the isolated client",
    )
    options = parser.parse_args()
    test(options.eula, options.mods)
