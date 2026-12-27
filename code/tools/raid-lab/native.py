"""End-to-end modded client and fallback in one connection."""

import argparse
import time
from pathlib import Path

from lab import client, command, log, prepare, server, stage


def test(eula, window):
    work, runtime, probe = prepare("native-")
    sd, cd = stage(work, runtime, probe, eula, modded=True, window=window)
    with server(sd) as backend, client(cd) as c:
        print("Spawn", c.at(8.5, 81, 12.5, timeout=270), flush=True)
        c.until(lambda x: x.startswith("- ") and len(x.split()) >= 6)
        time.sleep(12)
        c.input("command raid")
        c.visible("集结大厅", 15)
        assert c.input("status").startswith("RaidScreen")
        c.picture("home")
        c.press("补给", "补给")
        c.picture("store")
        c.press("脉冲锤", "物资详情")
        c.press("购买一件", "核对交易")
        c.until(lambda t: "战备点不足" in t, "buttons", 15)
        c.picture("insufficient")
        c.press("地图", "地图选择")
        c.picture("map")
        c.press("熔芯铸造厂", "集结大厅")
        c.press("准备出发", "确认出击")
        c.picture("ready")
        c.press("确认出击")
        print("Run", c.at(479.5, 81, 51.5, timeout=90), flush=True)
        assert "theme=forge" in log(sd / "console.log")
        c.picture("entry")
        c.input("select 8")
        time.sleep(0.45)
        c.input("use")
        c.visible("行动携行袋", 15)
        c.picture("bag")
        c.press("继续行动")
        c.until(lambda t: t.startswith("- ") and len(t.split()) >= 6, timeout=8)
        command(backend, "tp RailFox 520.5 81 57.5 180 20")
        c.at(520.5, 81, 57.5)
        c.at(8.5, 81, 12.5, timeout=30)
        c.visible("已撤离", 15)
        c.picture("receipt")
        c.press("关闭")
        time.sleep(0.3)
        c.input("command raid vanilla")
        c.visible("ContainerScreen", 12)
        c.input("close")
    data = log(sd / "console.log")
    assert "ERROR]" not in data
    print("NATIVE PASS", flush=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--eula", required=True, type=Path)
    parser.add_argument("--window", default="1440x900@3")
    args = parser.parse_args()
    test(args.eula, args.window)
