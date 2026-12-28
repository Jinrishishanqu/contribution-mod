"""Stop one active raid server normally, verify the sole escrow refund twice with one client."""

import argparse
import shutil
import time
from contextlib import ExitStack
from pathlib import Path

from landings import arrival
from lab import client, command, log, prepare, server, server_port, stage, wait


def test(eula):
    work, rt, probe = prepare("restart-")
    sd, cd = stage(work, rt, probe, eula, modded=True)
    port = server_port(sd)
    with ExitStack() as clients:
        with server(sd) as back:
            c = clients.enter_context(client(cd))
            user = c.at(8.5, 81, 12.5, timeout=310).split()[1]
            wait(lambda: "Database is available" in log(sd / "console.log"), 75, "lab database")
            time.sleep(4)
            command(back, 'contribution admin balance add RailFox 12 "lab" true')
            time.sleep(1.3)
            c.input("command raid")
            c.visible("集结大厅", 18)
            for button, title in [
                ("补给", "补给"),
                ("兑换战备", "核对交易"),
                ("确认交易", "补给"),
                ("气动镐", "物资详情"),
                ("购买一件", "核对交易"),
                ("确认交易", "物资详情"),
                ("前往配装", "物资详情"),
                ("带入下局", "配装"),
                ("出击", "集结大厅"),
                ("地图", "地图选择"),
                ("分拣中心", "集结大厅"),
                ("准备出发", "确认出击"),
                ("确认出击", None),
            ]:
                c.press(button, title)
            arrival(c, "depot", compass=False)
            assert "气动镐" in c.input("read")
            print("Started with equipped pick", flush=True)
        c.until(lambda x: "DisconnectedScreen" in x or "TitleScreen" in x, timeout=95)
        shutil.copyfile(sd / "console.log", sd / "before-restart.log")
        with server(sd):
            wait(lambda: "Database is available" in log(sd / "console.log"), 80, "lab database")
            for attempt in (1, 2):
                c.until(lambda s: s == "connecting", "reconnect " + port, 20)
                position = c.at(8.5, 81, 12.5, timeout=80)
                assert position.split()[1] == user
                c.until(lambda s: s.startswith("- "), timeout=40)
                wait(lambda: "服务器中断" in log(cd / "console.log"), 20, "settlement recovery")
                time.sleep(2)
                assert not c.input("read")
                c.input("command raid")
                c.visible("集结大厅", 14)
                c.press("配装", "配装")
                c.until(lambda t: "气动镐" in t, "buttons", 12)
                c.press("气动镐", "物资详情")
                assert "卸下" in c.input("buttons")
                print("Returned on login", attempt, flush=True)
                if attempt == 1:
                    c.input("close")
                    time.sleep(0.5)
                    c.input("leave", 65)
                    c.visible("TitleScreen", 28)
                    time.sleep(2)
            c.press("卸下", "配装")
            c.press("气动镐", "物资详情")
            c.press("出售一件", "核对交易")
            c.press("确认交易", "配装")
            time.sleep(1.4)
            assert "气动镐" not in c.input("buttons")
            c.input("close")
            time.sleep(0.6)
            c.input("command raid vanilla")
            c.visible("战备 65", 18)
            c.input("close")
            time.sleep(0.45)
            assert log(cd / "console.log").count("服务器中断") == 1
            c.input("leave", 65)
            c.visible("TitleScreen", 28)
        for file in (sd / "before-restart.log", sd / "console.log"):
            assert "ERROR]" not in log(file), file
    print("RESTART PASS", flush=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--eula", type=Path, required=True)
    test(parser.parse_args().eula)
