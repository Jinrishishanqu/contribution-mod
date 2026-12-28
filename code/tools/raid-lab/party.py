"""A native leader and a client without the contribution mod in the same real arena."""

import argparse
import time
from pathlib import Path

from search import close, opened, settle, slots
from landings import arrival as landing, landing_cache
from lab import (
    ENC,
    check_receipts,
    client,
    command,
    identity,
    log,
    prepare,
    s,
    server,
    server_port,
    stage,
    wait,
)


def card(driver, name, title=None):
    time.sleep(0.55)
    items = driver.until(lambda t: name in t, "read", 12)
    slot = next(int(row.split(" ")[0]) for row in items.splitlines() if row.endswith(" " + name))
    driver.input(f"slot {slot} PICKUP")
    if title:
        driver.visible(title, 18)


def share(back, host, other, start):
    x, z = landing_cache(start)
    # The two viewers use different network/UI paths. A stack held by one is
    # reserved until moved or returned, even if the other sends a click meanwhile.
    for c, name, side in [(host, "RailFox", 2), (other, "DockCat", -2)]:
        command(back, f"tp {name} {x+.5} 81 {z+.5+side}")
        c.at(x + 0.5, 81, z + 0.5 + side)
        c.until(lambda t: "barrel" in t, f"peek {x} 81 {z}", 10)
        c.input(f"block {x} 81 {z}")
        opened(c)
    first = slots(host)[10]
    other.until(lambda v: any(s.startswith("12 1 ") for s in v.splitlines()), "read", 14)
    spare = slots(other)[12]
    assert slots(other)[10] == first
    host.picture("sharing")
    other.picture("sharing-plain")
    assert 10 not in settle(host, 10) and host.input("cursor") == first[1]
    assert 10 not in settle(other, 10, "QUICK_MOVE") and 28 not in slots(other)
    close(host)
    other.until(lambda v: "10 1 " + first[1] in v, "read", 12)
    host.input(f"block {x} 81 {z}")
    opened(host)
    assert settle(other, 10, "QUICK_MOVE")[28] == first
    assert 10 not in settle(host, 10, "QUICK_MOVE") and 28 not in slots(host)
    assert settle(host, 12, "QUICK_MOVE")[28] == spare
    assert 12 not in slots(other)
    for c, taken in [(other, first), (host, spare)]:
        close(c)
        assert slots(c).get(10) == taken
        assert 11 not in slots(c)
    print("SHARED BARREL PASS", first, spare, flush=True)
    x, y, z = map(float, start.split()[2:5])
    command(back, f"tp RailFox {x} {y} {z}")
    command(back, f"tp DockCat {x-2} {y} {z}")
    host.at(x, y, z)
    other.at(x - 2, y, z)


def test(eula):
    work, runtime, probe = prepare("group-")
    sd, cd = stage(work / "host", runtime, probe, eula, modded=True, window="1024x640@2")
    other, guest = stage(work / "guest", runtime, probe, eula, name="DockCat", window="1024x640@2")
    args = (
        (guest / "run.args")
        .read_text(encoding=ENC)
        .replace("127.0.0.1:" + server_port(other), "127.0.0.1:" + server_port(sd))
    )
    (guest / "run.args").write_text(args, encoding=ENC)
    s.write_json(sd / "whitelist.json", [identity("RailFox"), identity("DockCat")])
    with server(sd) as back, client(cd) as host:
        print("Leader", host.at(8.5, 81, 12.5, timeout=310), flush=True)
        with client(guest) as follower:
            print("Member", follower.at(6.5, 81, 12.5, timeout=310, tolerance=0.8), flush=True)
            time.sleep(6)
            for mode in ["合作", "争夺", "取消"]:
                abort = mode == "取消"
                if abort:
                    mode = "合作"
                host.input("command raid")
                host.visible("集结大厅", 22)
                if mode == "合作" and not abort:
                    host.press("个人路线", "个人路线")
                    host.press("外围巡检", "集结大厅")
                host.press("地图", "地图选择")
                host.press("霜港冷库", "集结大厅")
                host.press("多人集结", "多人集结")
                host.press("创建合作队" if mode == "合作" else "创建争夺局", "集结队伍")
                follower.input("command raid")
                follower.visible("集结大厅", 22)
                assert follower.input("status").startswith("ContainerScreen")
                if mode == "合作" and not abort:
                    card(follower, "个人路线", "个人路线")
                    card(follower, "外围巡检", "集结大厅")
                card(follower, "多人集结", "多人集结")
                card(follower, mode + " · RailFox", "集结队伍")
                host.until(lambda t: "DockCat" in t, "buttons", 16)
                assert "核对出发" not in host.input("buttons")
                card(follower, "准备出击", "确认准备")
                card(follower, "确认准备", "集结队伍")
                host.until(lambda t: "核对出发" in t, "buttons", 18)
                if mode == "合作" and not abort:
                    host.press("核对出发", "确认全队出发")
                    card(follower, "取消准备", "集结队伍")
                    host.visible("集结队伍", 16)
                    assert "核对出发" not in host.input("buttons")
                    card(follower, "准备出击", "确认准备")
                    card(follower, "确认准备", "集结队伍")
                    host.until(lambda t: "核对出发" in t, "buttons", 18)
                    host.picture("roster")
                    follower.picture("roster-plain")
                host.press("核对出发", "确认全队出发")
                if abort:
                    command(back, "tick rate 5")
                host.press("确认全队出发")
                if abort:
                    wait(
                        lambda: log(sd / "console.log").count("Raid preparing theme=frost") == 3,
                        30,
                        "third deployment started",
                    )
                    follower.input("leave", 65)
                    host.visible("中断退回", 38)
                    command(back, "tick rate 20")
                    follower.visible("TitleScreen", 30)
                    host.at(6.5, 81, 12.5, tolerance=0.8)
                    assert "地图准备期间有队员离场" in log(cd / "console.log")
                    assert log(sd / "console.log").count("Raid ready theme=frost") == 2
                    host.input("close")
                    assert not host.input("read")
                    follower.until(lambda s: s == "connecting", "reconnect " + server_port(sd), 20)
                    follower.at(8.5, 81, 12.5, timeout=55)
                    time.sleep(3)
                    follower.input("command raid")
                    follower.visible("集结大厅", 20)
                    card(follower, "战报", "近期战报")
                    follower.until(lambda s: "中断退回" in s, "lore 10", 20)
                    follower.input("close")
                    print("Team interrupted before deployment, two rollback records", flush=True)
                    break
                host_at = landing(host, "frost", compass=False)
                print("Leader spawn", host_at, flush=True)
                if mode == "合作":
                    x, y, z = map(float, host_at.split()[2:5])
                    member = follower.at(x - 2, y, z, timeout=150)
                else:
                    member = landing(follower, "frost", compass=False)
                print("Member spawn", member, flush=True)
                assert host_at.split()[2:5] != member.split()[2:5]
                assert member.startswith("- ")
                assert "theme=frost" in log(sd / "console.log")
                if mode == "合作":
                    for c, transport in [(host, False), (follower, True)]:
                        cx, cz = landing_cache(host_at, transport)
                        c.until(lambda v: v == f"{cx} {cz}", "compass", 15)
                    print("COOP GUIDES PASS", flush=True)
                    share(back, host, follower, host_at)
                time.sleep(2)
                command(back, "damage DockCat 6 minecraft:player_attack by RailFox")
                time.sleep(0.75)
                hp = float(follower.input("status").split()[5])
                print(mode, "health", hp, flush=True)
                assert hp == 20 if mode == "合作" else hp < 20
                if mode == "争夺":
                    command(back, "damage DockCat 100 minecraft:player_attack by RailFox")
                    follower.visible("阵亡", 18)
                else:
                    command(back, "tp DockCat 551.5 81 -109.5")
                    follower.visible("已撤离", 40)
                follower.at(8.5, 81, 12.5)
                if mode == "合作":
                    card(follower, "单人再战", "确认出击")
                    follower.until(lambda s: "免费配装" in s, "lore 14", 15)
                    assert "队友 DockCat 已撤离" in log(cd / "console.log")
                follower.input("close")
                assert host.at(*map(float, host_at.split()[2:5]), timeout=10)
                command(back, "tp RailFox 551.5 81 -109.5")
                host.visible("已撤离", 40)
                if mode == "合作":
                    host.press("单人再战", "确认出击")
                    host.until(lambda s: "霜港冷库" in s, "buttons", 12)
                    print("REVIEW AGAIN PASS", flush=True)
                host.at(6.5, 81, 12.5, tolerance=0.8)
                host.input("close")
                time.sleep(1.1)
                assert host.input("read") == follower.input("read") == ""
    data = log(sd / "console.log")
    assert "ERROR]" not in data and data.count("players=2") >= 2
    check_party(sd)
    print("GROUP PASS", flush=True)


def check_party(sd):
    rows = check_receipts(sd, ["EXTRACTED"] * 3 + ["DEAD"] + ["INTERRUPTED"] * 2)
    assert len({e["player"] for e in rows}) == 2 and all(e["party"] == 2 for e in rows)
    assert sorted(e["carried"] for e in rows if e["outcome"] == "EXTRACTED") == [0, 1, 1]
    assert sum(e["first_bonus"] for e in rows) == 320
    assert sum(e["contested"] for e in rows) == 2
    assert all(
        e["guide"] == ("UNKNOWN" if e["outcome"] == "INTERRUPTED" else "PATROL") for e in rows
    )


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--eula", type=Path, required=True)
    test(parser.parse_args().eula)
