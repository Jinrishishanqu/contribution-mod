"""End-to-end modded client and fallback in one connection."""

import argparse
import time
from pathlib import Path

from landings import arrival, landing_cache
from search import cycle
from lab import client, command, log, prepare, server, stage


def test(eula, window):
    work, runtime, probe = prepare("native-")
    sd, cd = stage(work, runtime, probe, eula, modded=True, window=window)
    with server(sd) as backend, client(cd) as c:
        print("Spawn", c.at(8.5, 81, 12.5, timeout=270), flush=True)
        c.until(lambda x: x.startswith("- ") and len(x.split()) >= 6)
        time.sleep(8)
        c.maximize()
        c.interval = 0.1
        c.input("command raid")
        c.visible("集结大厅", 15)
        assert c.input("status").startswith("RaidScreen")
        c.picture("home")
        c.press("个人路线", "个人路线")
        c.picture("routes")
        c.press("最近出口", "集结大厅")
        c.press("补给", "补给")
        c.picture("store")
        c.press("筛选分类", "筛选分类")
        c.picture("filter")
        c.press("防具", "补给 · 防具")
        c.until(lambda t: "树眠衣" in t and "脉冲锤" not in t, "buttons", 12)
        c.picture("armor")
        c.press("筛选分类", "筛选分类")
        c.press("武器", "补给 · 武器")
        c.press("下一页", "补给 · 武器  2/2")
        c.until(lambda t: "静弦弩" in t and "树眠衣" not in t, "buttons", 12)
        c.press("上一页", "补给 · 武器  1/2")
        c.press("脉冲锤", "物资详情")
        c.press("购买一件", "核对交易")
        c.until(lambda t: "战备点不足" in t, "buttons", 15)
        c.picture("insufficient")
        c.press("地图", "地图选择")
        c.picture("map")
        c.press("场地简报", "分拣中心 · 场地简报")
        c.press("上一页", "星轨书库 · 场地简报")
        c.picture("archive-brief")
        for title in ("分拣中心", "霜港冷库", "熔芯铸造厂"):
            c.press("下一页", title + " · 场地简报")
        c.press("选这张图", "集结大厅")
        c.press("准备出发", "确认出击")
        c.picture("ready")
        c.press("确认出击")
        start = arrival(c, "forge", compass=False)
        print("Run", start, flush=True)
        assert "theme=forge" in log(sd / "console.log")
        c.picture("entry")
        x, z = landing_cache(start)
        side = 2 if z < float(start.split()[4]) else -2
        command(backend, f"tp RailFox {x+.5} 81 {z+side+.5} {180 if side>0 else 0} 26")
        c.at(x + 0.5, 81, z + side + 0.5)
        c.until(lambda v: "barrel" in v, f"peek {x} 81 {z}", 15)
        carried = cycle(c, x, z)
        print("CARRIED", carried, flush=True)
        c.input("select 8")
        time.sleep(0.45)
        c.input("use")
        c.visible("行动携行袋", 15)
        c.picture("bag")
        c.press("简报", "熔芯铸造厂 · 场地简报")
        c.picture("field-guide")
        c.press("西侧电源")
        c.until(lambda v: v == "488 -60", "compass", 15)
        c.input("command raid")
        c.visible("行动携行袋", 15)
        c.press("核心")
        c.until(lambda v: v in {"441 6", "593 98"}, "compass", 15)
        c.input("command raid")
        c.visible("行动携行袋", 15)
        c.press("继续行动")
        c.until(lambda t: t.startswith("- ") and len(t.split()) >= 6, timeout=8)
        command(backend, "tp RailFox 635.5 81 79.5 180 20")
        c.at(635.5, 81, 79.5)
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
