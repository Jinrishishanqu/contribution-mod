"""真实 HTTP 层的 PvP 房间测试：静态资源、鉴权、双人完整收盘与房主交接。"""
from __future__ import annotations

import functools
import http.server
import json
import threading
import unittest
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

import serve
import time


class QuietHandler(serve.DemoHandler):
    def log_message(self, format: str, *args: object) -> None:
        return


class PvpHttpTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        handler = functools.partial(QuietHandler, directory=str(Path(serve.ROOT)))
        cls.httpd = serve.DemoServer(("127.0.0.1", 0), handler)
        cls.base = f"http://127.0.0.1:{cls.httpd.server_address[1]}"
        cls.thread = threading.Thread(target=cls.httpd.serve_forever, daemon=True)
        cls.thread.start()

    @classmethod
    def tearDownClass(cls) -> None:
        cls.httpd.shutdown()
        cls.httpd.server_close()
        cls.thread.join(timeout=5)

    def setUp(self) -> None:
        with serve.ROOMS_LOCK:
            serve.ROOMS.clear()

    def request(self, method: str, path: str, body: object | None = None, raw: bytes | None = None):
        data = raw if raw is not None else (json.dumps(body).encode("utf-8") if body is not None else None)
        req = urllib.request.Request(self.base + path, data=data, method=method)
        if data is not None:
            req.add_header("Content-Type", "application/json")
        try:
            with urllib.request.urlopen(req, timeout=5) as resp:
                payload = resp.read()
                return resp.status, dict(resp.headers), payload
        except urllib.error.HTTPError as exc:
            return exc.code, dict(exc.headers), exc.read()

    def json_request(self, method: str, path: str, body: object | None = None, raw: bytes | None = None):
        status, headers, payload = self.request(method, path, body=body, raw=raw)
        return status, headers, json.loads(payload.decode("utf-8"))

    def create(self, name: str = "甲", seed: int = 20260601):
        status, _, data = self.json_request("POST", "/api/rooms", {"name": name, "seed": seed})
        self.assertEqual(status, 200, data)
        self.assertTrue(data["ok"])
        return data

    def join(self, room: str, name: str):
        status, _, data = self.json_request("POST", f"/api/rooms/{room}/join", {"name": name})
        self.assertEqual(status, 200, data)
        return data

    def state(self, room: str, identity: dict) -> dict:
        query = urllib.parse.urlencode({"playerId": identity["playerId"], "token": identity["token"]})
        status, _, data = self.json_request("GET", f"/api/rooms/{room}?{query}")
        self.assertEqual(status, 200, data)
        return data["state"]

    def header(self, headers: dict, name: str) -> str:
        for key, value in headers.items():
            if key.lower() == name.lower():
                return value
        return ""

    def action(self, room: str, identity: dict, **payload):
        body = {"playerId": identity["playerId"], "token": identity["token"], **payload}
        status, _, data = self.json_request("POST", f"/api/rooms/{room}/action", body)
        return status, data

    # ---------- 静态资源 ----------

    def test_01_static_assets_and_health(self) -> None:
        status, headers, body = self.request("GET", "/")
        self.assertEqual(status, 200)
        self.assertIn("text/html", self.header(headers, "Content-Type"))
        html = body.decode("utf-8")
        self.assertIn("assets/pvp.js", html)
        self.assertIn("assets/pvp.css", html)
        self.assertIn('id="lobby-screen"', html)

        for path, mime in (
            ("/assets/pvp.js", "text/javascript"),
            ("/assets/pvp.css", "text/css"),
            ("/assets/styles.css", "text/css"),
            ("/offline.html", "text/html"),
        ):
            status, headers, data = self.request("GET", path)
            self.assertEqual(status, 200, path)
            self.assertIn(mime, self.header(headers, "Content-Type"), path)
            self.assertGreater(len(data), 100, path)
            self.assertEqual(self.header(headers, "Cache-Control"), "no-store")

        status, _, data = self.json_request("GET", "/api/health")
        self.assertEqual(status, 200)
        self.assertEqual(data["service"], "block-exchange-pvp")
        self.assertTrue(data["ok"])

        # SimpleHTTPRequestHandler 会把 .. 段折叠并留在静态根目录内；不存在的越界目标应返回 404，不能泄露根目录外文件
        for bad_path in ("/%2e%2e/NO_SUCH_PARENT_FILE.txt", "/..%2f..%2fWindows/win.ini", "/assets/../../NO_SUCH_FILE.txt"):
            status, _, _ = self.request("GET", bad_path)
            self.assertEqual(status, 404, bad_path)

    # ---------- 完整双人 HTTP 流程 ----------

    def test_02_two_player_http_flow(self) -> None:
        a = self.create("甲")
        room = a["room"]
        self.assertRegex(room, r"^[A-Z0-9]{4}$")
        self.assertTrue(a["state"]["me"]["isHost"])
        self.assertEqual(len(a["state"]["players"]), 1)
        self.assertEqual(a["state"]["players"][0]["name"], "甲")

        b = self.join(room, "乙")
        va = self.state(room, a)
        self.assertEqual(len(va["players"]), 2)
        self.assertFalse(va["players"][0]["ready"])
        self.assertEqual([p["name"] for p in va["players"]], ["甲", "乙"])
        self.assertEqual(va["me"]["equity"], 10000)
        self.assertIn("serverTime", va)  # 前端签名会剔除它，避免每次轮询都重绘

        # 重复昵称 / 非法昵称
        status, _, err = self.json_request("POST", f"/api/rooms/{room}/join", {"name": "甲"})
        self.assertEqual(status, 409)
        self.assertEqual(err["error"]["code"], "NAME_TAKEN")
        status, _, err = self.json_request("POST", "/api/rooms", {"name": ""})
        self.assertEqual(status, 400)
        self.assertEqual(err["error"]["code"], "BAD_NAME")

        # 第 1 日：各买 2 股 REDS 走系统盘，同时下注多空擂台
        self.assertEqual(self.action(room, a, action="arena", side="up", stake=100)[0], 200)
        self.assertEqual(self.action(room, b, action="arena", side="down", stake=100)[0], 200)
        self.assertEqual(self.action(room, a, action="system_order", side="buy", ticker="REDS", qty=2)[0], 200)
        self.assertEqual(self.action(room, b, action="system_order", side="buy", ticker="REDS", qty=2)[0], 200)

        # 甲准备：还没触发；此时准备锁定，不能修改操作
        status, data = self.action(room, a, action="ready", ready=True)
        self.assertEqual(status, 200)
        self.assertFalse(data["triggered"])
        self.assertEqual(data["state"]["day"], 1)
        status, locked = self.action(room, a, action="clear_arena")
        self.assertEqual(status, 400)
        self.assertEqual(locked["error"]["code"], "READY_LOCKED")

        # 乙准备：两位真人全部就绪 -> 系统立即收盘
        status, data = self.action(room, b, action="ready", ready=True)
        self.assertEqual(status, 200)
        self.assertTrue(data["triggered"])
        self.assertEqual(data["state"]["day"], 2)
        report = data["state"]["lastReport"]
        self.assertEqual(report["day"], 1)
        self.assertEqual(report["reason"], "all_ready")
        self.assertEqual(report["arena"]["pool"], 200)
        self.assertEqual(len(report["arena"]["winners"]) + len(report["arena"]["losers"]), 2)
        self.assertEqual(report["arena"]["winners"][0]["net"] + report["arena"]["losers"][0]["net"], 0)
        self.assertEqual(len(report["systemFills"]), 2)
        self.assertEqual(len(report["peerTrades"]), 0)

        va = self.state(room, a)
        vb = self.state(room, b)
        self.assertTrue(all(not p["ready"] for p in va["players"]))
        self.assertEqual(va["me"]["peerOrder"], None)
        self.assertEqual(va["me"]["systemOrder"], None)
        self.assertEqual(va["me"]["arena"], None)
        reds_a = next(h for h in va["me"]["holdings"] if h["ticker"] == "REDS")
        self.assertEqual(reds_a["qty"], 2)
        self.assertEqual(reds_a["availableQty"], 2)
        arena_delta_b = next(
            item["net"] for item in report["arena"]["winners"] + report["arena"]["losers"] if item["playerId"] == b["playerId"]
        )
        fill_b = next(fill for fill in report["systemFills"] if fill["playerId"] == b["playerId"])
        self.assertEqual(fill_b["qty"], 2)
        self.assertEqual(vb["me"]["cash"], 10000 + arena_delta_b - fill_b["gross"] - fill_b["fee"])
        reds_b = next(h for h in vb["me"]["holdings"] if h["ticker"] == "REDS")
        self.assertEqual(reds_b["qty"], 2)

        # 第 2 日：真人玩家盘交叉成交：甲买 1 限价 300，乙卖 1 限价 100 -> 成交价 200、零手续费
        status, data = self.action(room, a, action="peer_order", side="buy", ticker="REDS", qty=1, price=300)
        self.assertEqual(status, 200, data)
        status, data = self.action(room, b, action="peer_order", side="sell", ticker="REDS", qty=1, price=100)
        self.assertEqual(status, 200, data)
        # 玩家盘重复挂单被拒
        status, err = self.action(room, a, action="peer_order", side="buy", ticker="REDS", qty=1, price=200)
        self.assertEqual(status, 400)
        self.assertEqual(err["error"]["code"], "ORDER_EXISTS")

        self.assertEqual(self.action(room, a, action="ready", ready=True)[0], 200)
        status, data = self.action(room, b, action="ready", ready=True)
        self.assertEqual(status, 200)
        self.assertTrue(data["triggered"])
        self.assertEqual(data["state"]["day"], 3)
        report = data["state"]["lastReport"]
        self.assertEqual(len(report["peerTrades"]), 1)
        trade = report["peerTrades"][0]
        self.assertEqual((trade["ticker"], trade["qty"], trade["price"], trade["fee"]), ("REDS", 1, 200, 0))
        self.assertEqual((trade["buyerId"], trade["sellerId"]), (a["playerId"], b["playerId"]))

        va = self.state(room, a)
        vb = self.state(room, b)
        reds_a = next(h for h in va["me"]["holdings"] if h["ticker"] == "REDS")
        reds_b = next(h for h in vb["me"]["holdings"] if h["ticker"] == "REDS")
        self.assertEqual((reds_a["qty"], reds_b["qty"]), (3, 1))
        self.assertEqual(va["me"]["peerTrades"], 1)
        self.assertEqual(vb["me"]["peerTrades"], 1)

        # 房主权限与立即收盘
        status, err = self.action(room, b, action="close")
        self.assertEqual(status, 403)
        self.assertEqual(err["error"]["code"], "FORBIDDEN")
        status, data = self.action(room, a, action="close")
        self.assertEqual(status, 200)
        self.assertEqual(data["state"]["day"], 4)
        self.assertEqual(data["state"]["lastReport"]["reason"], "host_force")

        # 房主离开 -> 撤出席位、房主交接给乙
        status, left = self.action(room, a, action="leave")
        self.assertEqual(status, 200)
        self.assertTrue(left["left"])
        self.assertFalse(left["roomEmpty"])
        vb = self.state(room, b)
        self.assertTrue(vb["me"]["isHost"])
        self.assertEqual(len(vb["players"]), 1)
        query = urllib.parse.urlencode({"playerId": a["playerId"], "token": a["token"]})
        status, _, err = self.json_request("GET", f"/api/rooms/{room}?{query}")
        self.assertEqual(status, 401)
        self.assertEqual(err["error"]["code"], "UNAUTHORIZED")

        # 新房主重开演示
        status, data = self.action(room, b, action="reset")
        self.assertEqual(status, 200)
        self.assertEqual(data["state"]["day"], 1)
        self.assertIsNone(data["state"]["lastReport"])
        self.assertEqual(data["state"]["me"]["equity"], 10000)

    # ---------- 鉴权、错误响应与房间容量 ----------

    def test_03_auth_errors_and_room_capacity(self) -> None:
        a = self.create("甲")
        room = a["room"]
        query = urllib.parse.urlencode({"playerId": a["playerId"], "token": "bad-token"})
        status, _, err = self.json_request("GET", f"/api/rooms/{room}?{query}")
        self.assertEqual(status, 401)
        self.assertEqual(err["error"]["code"], "UNAUTHORIZED")

        status, _, err = self.json_request("GET", f"/api/rooms/{room}")
        self.assertEqual(status, 401)
        status, _, err = self.json_request("GET", "/api/rooms/ZZZZ?playerId=x&token=y")
        self.assertEqual(status, 404)
        self.assertEqual(err["error"]["code"], "ROOM_NOT_FOUND")

        status, _, err = self.json_request("POST", f"/api/rooms/{room}/action", raw=b"{bad json")
        self.assertEqual(status, 400)
        self.assertEqual(err["error"]["code"], "BAD_JSON")

        status, data = self.action(room, a, action="not_an_action")
        self.assertEqual(status, 400)
        self.assertEqual(data["error"]["code"], "BAD_ACTION")

        huge = b'{"name":"' + b"a" * (70 * 1024) + b'"}'
        status, _, err = self.json_request("POST", "/api/rooms", raw=huge)
        self.assertEqual(status, 413)
        self.assertEqual(err["error"]["code"], "BODY_TOO_LARGE")

        for index in range(4):
            self.join(room, f"玩家{index + 2}")
        status, _, err = self.json_request("POST", f"/api/rooms/{room}/join", {"name": "第六人"})
        self.assertEqual(status, 409)
        self.assertEqual(err["error"]["code"], "ROOM_FULL")

    def test_04_leave_releases_seat_and_deletes_empty_room(self) -> None:
        a = self.create("甲")
        room = a["room"]
        b = self.join(room, "乙")
        status, data = self.action(room, b, action="leave")
        self.assertEqual(status, 200, data)
        self.assertTrue(data["ok"])
        self.assertTrue(data["left"])
        self.assertFalse(data["triggered"])
        self.assertFalse(data["roomEmpty"])

        st = self.state(room, a)
        self.assertEqual(len(st["players"]), 1)
        self.assertEqual(st["players"][0]["name"], "甲")
        query = urllib.parse.urlencode({"playerId": b["playerId"], "token": b["token"]})
        status, _, err = self.json_request("GET", f"/api/rooms/{room}?{query}")
        self.assertEqual(status, 401)
        self.assertEqual(err["error"]["code"], "UNAUTHORIZED")

        status, data = self.action(room, a, action="leave")
        self.assertEqual(status, 200, data)
        self.assertTrue(data["roomEmpty"])
        with serve.ROOMS_LOCK:
            self.assertNotIn(room, serve.ROOMS)
        status, _, err = self.json_request("GET", f"/api/rooms/{room}")
        self.assertEqual(status, 404)
        self.assertEqual(err["error"]["code"], "ROOM_NOT_FOUND")

    # ---------- 模拟陪练 HTTP 流程 ----------

    def test_05_simulated_room_http_flow(self) -> None:
        status, _, created = self.json_request(
            "POST", "/api/rooms", {"name": "调试员", "seed": 20260601, "simulate": True}
        )
        self.assertEqual(status, 200, created)
        room = created["room"]
        state = created["state"]
        self.assertEqual((state["humanCount"], state["simulatedCount"]), (1, 4))
        self.assertEqual(len(state["players"]), 5)
        self.assertEqual(sum(1 for p in state["players"] if p["isSimulated"]), 4)
        self.assertTrue(all(p["ready"] for p in state["players"] if p["isSimulated"]))

        # 只有一位真人准备，陪练就绪不能代替真人触发自动收盘
        status, data = self.action(room, created, action="ready", ready=True)
        self.assertEqual(status, 200, data)
        self.assertFalse(data["triggered"])
        self.assertEqual(data["state"]["day"], 1)
        self.assertIsNone(data["state"]["lastReport"])

        # 准备中不能改陪练开关
        status, locked = self.action(room, created, action="simulate", enabled=False)
        self.assertEqual(status, 400)
        self.assertEqual(locked["error"]["code"], "READY_LOCKED")
        self.assertEqual(self.action(room, created, action="ready", ready=False)[0], 200)

        # 房主可关闭陪练；新加入的真人无权再打开
        status, data = self.action(room, created, action="simulate", enabled=False)
        self.assertEqual(status, 200, data)
        self.assertEqual((data["state"]["humanCount"], data["state"]["simulatedCount"]), (1, 0))
        guest = self.join(room, "房友")
        status, err = self.action(room, guest, action="simulate", enabled=True)
        self.assertEqual(status, 403)
        self.assertEqual(err["error"]["code"], "FORBIDDEN")

        # 2 位真人时补满到 5 席（3 位陪练）；第 3 位真人加入挤掉 1 位陪练
        status, data = self.action(room, created, action="simulate", enabled=True)
        self.assertEqual(status, 200, data)
        self.assertEqual((data["state"]["humanCount"], data["state"]["simulatedCount"]), (2, 3))
        third = self.join(room, "真人三号")
        state = self.state(room, third)
        self.assertEqual((state["humanCount"], state["simulatedCount"]), (3, 2))
        self.assertEqual(len(state["players"]), 5)
        self.assertIn("真人三号", [p["name"] for p in state["players"]])
        self.assertFalse(any(p["isHost"] for p in state["players"] if p["isSimulated"]))

        # 创建参数类型错误返回 400
        status, _, err = self.json_request("POST", "/api/rooms", {"name": "甲", "simulate": "yes"})
        self.assertEqual(status, 400)
        self.assertEqual(err["error"]["code"], "BAD_INPUT")

    # ---------- “托管我自己” HTTP 流程 ----------

    def test_06_autopilot_room_http_flow(self) -> None:
        # 参数类型错误要在建房前被拒绝
        status, _, err = self.json_request(
            "POST", "/api/rooms", {"name": "甲", "autopilot": "yes"}
        )
        self.assertEqual(status, 400)
        self.assertEqual(err["error"]["code"], "BAD_INPUT")

        status, _, created = self.json_request(
            "POST",
            "/api/rooms",
            {"name": "托管调试员", "seed": 20260601, "simulate": True, "autopilot": True},
        )
        self.assertEqual(status, 200, created)
        room = created["room"]
        state = created["state"]
        me = state["me"]
        self.assertEqual((state["humanCount"], state["simulatedCount"], state["autopilotCount"]), (1, 4, 1))
        self.assertFalse(me["isSimulated"])
        self.assertTrue(me["autopilot"])
        self.assertTrue(me["isHost"])
        self.assertTrue(me["ready"])
        self.assertEqual(me["style"], "均衡派")
        self.assertIsNotNone(me["arena"])
        self.assertIsNotNone(me["peerOrder"])
        self.assertIsNone(me["systemOrder"], "系统盘只做轮换补货，D1 的 1 号位不排系统单")
        self.assertGreater(me["frozen"]["total"], 0)
        self.assertIsNone(state["lastReport"])
        host_row = next(p for p in state["players"] if p["id"] == created["playerId"])
        self.assertTrue(host_row["autopilot"])
        self.assertFalse(host_row["isSimulated"])

        # 托管期间手动动作被拒；陪练开关也需先关闭托管
        status, err = self.action(room, created, action="ready", ready=False)
        self.assertEqual(status, 400)
        self.assertEqual(err["error"]["code"], "AUTOPILOT_LOCKED")
        status, err = self.action(room, created, action="peer_order")
        self.assertEqual(status, 400)
        self.assertEqual(err["error"]["code"], "AUTOPILOT_LOCKED")
        status, err = self.action(room, created, action="simulate", enabled=False)
        self.assertEqual(status, 400)
        self.assertEqual(err["error"]["code"], "READY_LOCKED")

        # 另一位真人加入；我关闭托管后恢复手动、冻结清零
        guest = self.join(room, "房友")
        status, data = self.action(room, created, action="autopilot", enabled=False)
        self.assertEqual(status, 200, data)
        self.assertTrue(data["ok"])
        self.assertFalse(data["triggered"])
        vh = self.state(room, created)
        self.assertFalse(vh["me"]["autopilot"])
        self.assertFalse(vh["me"]["ready"])
        self.assertEqual(vh["autopilotCount"], 0)
        self.assertIsNone(vh["me"]["arena"])
        self.assertIsNone(vh["me"]["peerOrder"])
        self.assertIsNone(vh["me"]["systemOrder"])
        self.assertEqual(vh["me"]["frozen"]["total"], 0)

        # 手动可下注 -> 准备；另一位真人用动作开启自己的托管，触发两人全员准备自动收盘
        status, data = self.action(room, created, action="arena", side="down", stake=100)
        self.assertEqual(status, 200, data)
        status, data = self.action(room, created, action="system_order", side="buy", ticker="REDS", qty=1)
        self.assertEqual(status, 200, data)
        status, data = self.action(room, created, action="ready", ready=True)
        self.assertEqual(status, 200, data)
        self.assertFalse(data["triggered"])
        status, data = self.action(room, guest, action="autopilot", enabled=True)
        self.assertEqual(status, 200, data)
        self.assertTrue(data["ok"])
        self.assertTrue(data["triggered"])
        self.assertEqual(data["state"]["day"], 2)
        report = data["state"]["lastReport"]
        self.assertEqual(report["reason"], "all_ready")
        human_fills = [f for f in report["systemFills"] if not f["simulated"]]
        self.assertTrue(human_fills, "手动房主的系统单应成交")
        guest_me = data["state"]["me"]
        self.assertTrue(guest_me["autopilot"])
        self.assertFalse(guest_me["isSimulated"])
        self.assertTrue(guest_me["ready"])
        # 新一天自动为托管中的新真人重新策划；手动房主等待操作
        self.assertIsNotNone(guest_me["arena"])
        self.assertIsNotNone(guest_me["peerOrder"])
        # 系统盘只做轮换补货与兜底，托管席位并非每天都有系统单。
        self.assertIn("moduleStats", data["state"])
        self.assertEqual(data["state"]["moduleStats"]["days"], 1)
        host_after = self.state(room, created)
        self.assertFalse(host_after["me"]["ready"])
        self.assertFalse(host_after["me"]["autopilot"])
        self.assertEqual(host_after["autopilotCount"], 1)
        host_fill = next(f for f in report["systemFills"] if f["playerId"] == created["playerId"])
        self.assertFalse(host_fill["simulated"])
        self.assertFalse(host_fill["autopilot"])
        # 系统盘按席位轮换补货，房友今天未必轮到系统单；但托管擂台票每天都有，且必须带托管标记。
        arena_people = (
            report["arena"]["winners"] + report["arena"]["losers"] + report["arena"]["refunds"]
        )
        guest_bets = [item for item in arena_people if item["playerId"] == guest["playerId"]]
        self.assertTrue(guest_bets, "房友开启托管后当天应自动参与擂台")
        self.assertTrue(
            all(item["simulated"] is False and item["autopilot"] is True for item in guest_bets)
        )

        # 错误类型同样由动作接口拒绝
        status, err = self.action(room, created, action="autopilot", enabled="yes")
        self.assertEqual(status, 400)
        self.assertEqual(err["error"]["code"], "BAD_INPUT")
        # 刷新只读状态：我的手动托管关闭状态与另一位真人的托管状态持久保存在房间
        again = self.state(room, guest)
        self.assertTrue(again["me"]["autopilot"])
        self.assertEqual(again["autopilotCount"], 1)

    # ---------- 公开房间列表、安全响应头与过期清理 ----------

    def test_07_public_room_list_security_headers_and_ttl(self) -> None:
        status, headers, body = self.request("GET", "/")
        self.assertEqual(status, 200)
        self.assertTrue(self.header(headers, "Content-Security-Policy").startswith("default-src 'self'"))
        self.assertIn("script-src 'self'", self.header(headers, "Content-Security-Policy"))
        self.assertEqual(self.header(headers, "X-Content-Type-Options"), "nosniff")
        self.assertEqual(self.header(headers, "X-Frame-Options"), "DENY")
        self.assertEqual(self.header(headers, "Referrer-Policy"), "no-referrer")
        self.assertIn("camera=()", self.header(headers, "Permissions-Policy"))
        self.assertIn("live-status", body.decode("utf-8"))

        # 第一间是单人托管房：摘要要能展示真实人数、陪练、准备与托管，但绝不能泄露凭据或持仓。
        status, _, first = self.json_request(
            "POST", "/api/rooms", {"name": "甲", "seed": 20260601, "simulate": True, "autopilot": True}
        )
        self.assertEqual(status, 200, first)
        status, _, second = self.json_request("POST", "/api/rooms", {"name": "乙", "seed": 20260602})
        self.assertEqual(status, 200, second)

        status, headers, raw = self.request("GET", "/api/rooms")
        self.assertEqual(status, 200)
        self.assertEqual(self.header(headers, "X-Frame-Options"), "DENY")
        text = raw.decode("utf-8")
        self.assertNotIn(first["token"], text)
        self.assertNotIn(second["token"], text)
        self.assertNotIn(first["playerId"], text)
        self.assertNotIn('"token"', text)
        self.assertNotIn('"playerId"', text)
        self.assertNotIn("holdings", text)
        data = json.loads(text)
        self.assertTrue(data["ok"])
        self.assertEqual([room["code"] for room in data["rooms"]], [second["room"], first["room"]])
        summary = data["rooms"][1]
        self.assertEqual(summary["day"], 1)
        self.assertEqual((summary["humans"], summary["simulated"], summary["seats"]), (1, 4, 5))
        self.assertEqual((summary["readyHumans"], summary["autopilot"]), (1, 1))
        self.assertEqual(summary["hostName"], "甲")
        self.assertEqual(set(summary), {"code", "day", "humans", "simulated", "readyHumans", "autopilot", "seats", "hostName", "createdAt"})

        # 长时间无活动的内存房在列表/健康探测时被清理；活跃房不受影响。
        with serve.ROOMS_LOCK:
            serve.ROOMS[first["room"]].last_activity = time.time() - serve.ROOM_IDLE_TTL_SECONDS - 5
        status, _, after = self.json_request("GET", "/api/rooms")
        self.assertEqual(status, 200)
        self.assertEqual([room["code"] for room in after["rooms"]], [second["room"]])
        status, _, err = self.json_request("GET", f"/api/rooms/{first['room']}")
        self.assertEqual(status, 404)
        self.assertEqual(err["error"]["code"], "ROOM_NOT_FOUND")
        self.state(second["room"], second)


if __name__ == "__main__":
    unittest.main()
