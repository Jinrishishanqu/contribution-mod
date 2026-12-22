#!/usr/bin/env python3
"""方块交易所 Demo 的本地服务器（仅标准库）。

同时提供：
- 真人 PvP 房间 API（内存房间，重启即清空）；
- 同目录静态文件（主入口是 PvP 房，旧版离线练习在 /offline.html）。
"""

from __future__ import annotations

import argparse
import functools
import http.server
import json
import re
import secrets
import socketserver
import sys
import threading
import time
import webbrowser
from pathlib import Path
from typing import Any
from urllib.parse import parse_qs, unquote, urlparse

from pvp_engine import Game, GameError

ROOT = Path(__file__).resolve().parent
DEFAULT_PORT = 8765
PORT_TRIES = 20
MAX_BODY_BYTES = 32 * 1024
MAX_ROOMS = 200
MAX_LISTED_ROOMS = 50
ROOM_IDLE_TTL_SECONDS = 6 * 60 * 60
ROOM_CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
ROOM_CODE_RE = re.compile(r"^[A-Z0-9]{4}$")
SECURITY_HEADERS = {
    "X-Content-Type-Options": "nosniff",
    "X-Frame-Options": "DENY",
    "Referrer-Policy": "no-referrer",
    "Permissions-Policy": "camera=(), microphone=(), geolocation=()",
    "Content-Security-Policy": (
        "default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; "
        "img-src 'self' data:; font-src 'self'; connect-src 'self'; object-src 'none'; "
        "base-uri 'none'; form-action 'none'; frame-ancestors 'none'"
    ),
}


class Room:
    def __init__(self, code: str, game: Game) -> None:
        self.code = code
        self.game = game
        self.lock = threading.RLock()
        self.created_at = time.time()
        self.last_activity = self.created_at


ROOMS: dict[str, Room] = {}
ROOMS_LOCK = threading.RLock()


class ApiError(Exception):
    def __init__(self, status: int, code: str, message: str) -> None:
        super().__init__(message)
        self.status = status
        self.code = code
        self.message = message


ERROR_STATUS = {
    "UNAUTHORIZED": 401,
    "FORBIDDEN": 403,
    "ROOM_NOT_FOUND": 404,
    "PLAYER_NOT_FOUND": 404,
    "NAME_TAKEN": 409,
    "ROOM_FULL": 409,
    "BAD_JSON": 400,
    "BODY_TOO_LARGE": 413,
}


def _new_room_code() -> str:
    with ROOMS_LOCK:
        for _ in range(200):
            code = "".join(secrets.choice(ROOM_CODE_ALPHABET) for _ in range(4))
            if code not in ROOMS:
                return code
        raise ApiError(503, "ROOM_LIMIT", "房间数量已达演示上限，请重启本地服务")


def _get_room(code: str) -> Room:
    normalized = (code or "").upper()
    if not ROOM_CODE_RE.match(normalized):
        raise ApiError(404, "ROOM_NOT_FOUND", "房间号格式应为 4 位字母或数字")
    with ROOMS_LOCK:
        room = ROOMS.get(normalized)
    if room is None:
        raise ApiError(404, "ROOM_NOT_FOUND", "房间不存在，或本地服务已重启")
    return room


def _purge_stale_rooms(now: float | None = None) -> int:
    """清理长时间没有活动的内存房间，避免演示服务无限增长。"""
    cutoff = (now if now is not None else time.time()) - ROOM_IDLE_TTL_SECONDS
    with ROOMS_LOCK:
        stale = [code for code, room in ROOMS.items() if room.last_activity < cutoff]
        for code in stale:
            ROOMS.pop(code, None)
    return len(stale)


def _room_summary(room: Room) -> dict[str, Any]:
    """公开大厅只返回摘要：不包含 token、playerId、内部状态或完整持仓。"""
    with room.lock:
        game = room.game
        humans = [player for player in game.players.values() if not player.simulated]
        simulated = [player for player in game.players.values() if player.simulated]
        host = next((player for player in humans if player.host), None)
        return {
            "code": room.code,
            "day": int(game.day),
            "humans": len(humans),
            "simulated": len(simulated),
            "readyHumans": sum(1 for player in humans if player.ready),
            "autopilot": sum(1 for player in humans if player.autopilot),
            "seats": len(game.players),
            "hostName": host.name if host else "",
            "createdAt": int(room.created_at),
        }


def _view(room: Room, player_id: str) -> dict[str, Any]:
    view = room.game.view_for(player_id)
    view["room"] = room.code
    view["serverTime"] = int(time.time())
    return view


def _auth(room: Room, body: dict[str, Any]) -> str:
    player_id = body.get("playerId")
    token = body.get("token")
    if not isinstance(player_id, str) or not isinstance(token, str):
        raise GameError("UNAUTHORIZED", "缺少房间身份，请重新加入房间")
    room.game.authenticate(player_id, token)
    return player_id


def _action(room: Room, body: dict[str, Any]) -> dict[str, Any]:
    player_id = _auth(room, body)
    action = body.get("action")
    game = room.game
    triggered = False
    if action == "arena":
        game.set_arena(player_id, body.get("side"), body.get("stake"))
    elif action == "clear_arena":
        game.clear_arena(player_id)
    elif action == "peer_order":
        game.place_peer_order(
            player_id, body.get("side"), body.get("ticker"), body.get("qty"), body.get("price")
        )
    elif action == "clear_peer_order":
        game.clear_peer_order(player_id)
    elif action == "system_order":
        game.place_system_order(player_id, body.get("side"), body.get("ticker"), body.get("qty"))
    elif action == "clear_system_order":
        game.clear_system_order(player_id)
    elif action == "ready":
        triggered = game.set_ready(player_id, body.get("ready"))
    elif action == "close":
        game.force_close(player_id)
    elif action == "reset":
        game.reset(player_id, seed=body.get("seed"))
    elif action == "simulate":
        game.configure_simulated(player_id, body.get("enabled"))
    elif action == "autopilot":
        result = game.configure_autopilot(player_id, body.get("enabled"))
        triggered = bool(result.get("triggered"))
    elif action == "leave":
        triggered = game.leave(player_id)
        return {
            "ok": True,
            "left": True,
            "triggered": triggered,
            "roomEmpty": not game.has_human_players(),
        }
    else:
        raise GameError("BAD_ACTION", "未知操作")
    return {"ok": True, "triggered": triggered, "state": _view(room, player_id)}


class DemoHandler(http.server.SimpleHTTPRequestHandler):
    """带显式 MIME 的静态文件处理器 + /api 房间接口。"""

    extensions_map = {
        **http.server.SimpleHTTPRequestHandler.extensions_map,
        ".html": "text/html; charset=utf-8",
        ".css": "text/css; charset=utf-8",
        ".js": "text/javascript; charset=utf-8",
        ".mjs": "text/javascript; charset=utf-8",
        ".json": "application/json; charset=utf-8",
        ".svg": "image/svg+xml",
    }

    def end_headers(self) -> None:
        self.send_header("Cache-Control", "no-store")
        for name, value in SECURITY_HEADERS.items():
            self.send_header(name, value)
        super().end_headers()

    def log_message(self, format: str, *args: object) -> None:
        # 默认保持终端安静，只输出启动地址。
        return

    # ---------- 基础 ----------

    def _send_json(self, status: int, payload: dict[str, Any]) -> None:
        raw = json.dumps(payload, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(raw)))
        self.end_headers()
        try:
            self.wfile.write(raw)
        except (BrokenPipeError, ConnectionResetError):
            return

    def _read_json(self) -> dict[str, Any]:
        length_header = self.headers.get("Content-Length")
        try:
            length = int(length_header) if length_header is not None else 0
        except ValueError as exc:
            raise ApiError(400, "BAD_JSON", "Content-Length 无效") from exc
        if length < 0:
            raise ApiError(400, "BAD_JSON", "Content-Length 无效")
        if length > MAX_BODY_BYTES:
            raise ApiError(413, "BODY_TOO_LARGE", "请求体过大")
        raw = self.rfile.read(length) if length else b"{}"
        try:
            parsed = json.loads(raw.decode("utf-8"))
        except (UnicodeDecodeError, json.JSONDecodeError) as exc:
            raise ApiError(400, "BAD_JSON", "请求不是有效的 JSON") from exc
        if not isinstance(parsed, dict):
            raise ApiError(400, "BAD_JSON", "请求体必须是对象")
        return parsed

    def _api_path_parts(self, path: str) -> list[str] | None:
        if path == "/api/health":
            return []
        if not path.startswith("/api/rooms"):
            return None
        rest = path[len("/api/rooms"):]
        if rest in ("", "/"):
            return ["rooms"]
        if not rest.startswith("/"):
            return None
        pieces = [unquote(piece) for piece in rest.strip("/").split("/") if piece]
        return ["rooms"] + pieces

    # ---------- HTTP ----------

    def do_GET(self) -> None:
        parsed = urlparse(self.path)
        parts = self._api_path_parts(parsed.path)
        if parts is None:
            super().do_GET()
            return
        try:
            if parts == []:
                _purge_stale_rooms()
                with ROOMS_LOCK:
                    count = len(ROOMS)
                self._send_json(200, {"ok": True, "service": "block-exchange-pvp", "rooms": count})
                return
            if parts == ["rooms"]:
                _purge_stale_rooms()
                with ROOMS_LOCK:
                    rooms = sorted(ROOMS.values(), key=lambda item: item.created_at, reverse=True)[:MAX_LISTED_ROOMS]
                summaries = [_room_summary(room) for room in rooms]
                self._send_json(200, {"ok": True, "rooms": summaries, "count": len(summaries)})
                return
            if len(parts) == 2 and parts[0] == "rooms":
                room = _get_room(parts[1])
                query = parse_qs(parsed.query)
                player_id = (query.get("playerId") or [""])[0]
                token = (query.get("token") or [""])[0]
                with room.lock:
                    try:
                        room.game.authenticate(player_id, token)
                    except GameError as exc:
                        raise ApiError(401, exc.code, exc.message) from exc
                    room.last_activity = time.time()
                    view = _view(room, player_id)
                    player = room.game.players[player_id]
                    payload = {
                        "ok": True,
                        "state": view,
                    }
                self._send_json(200, payload)
                return
            raise ApiError(404, "NOT_FOUND", "接口不存在")
        except ApiError as exc:
            self._send_json(exc.status, {"ok": False, "error": {"code": exc.code, "message": exc.message}})

    def do_POST(self) -> None:
        parsed = urlparse(self.path)
        parts = self._api_path_parts(parsed.path)
        if parts is None:
            self._send_json(404, {"ok": False, "error": {"code": "NOT_FOUND", "message": "接口不存在"}})
            return
        try:
            body = self._read_json()
            if parts == ["rooms"]:
                _purge_stale_rooms()
                seed = body.get("seed")
                if seed is not None and (isinstance(seed, bool) or not isinstance(seed, int)):
                    raise ApiError(400, "BAD_INPUT", "种子必须是整数")
                simulate = body.get("simulate", False)
                if not isinstance(simulate, bool):
                    raise ApiError(400, "BAD_INPUT", "模拟真人开关必须是布尔值")
                autopilot = body.get("autopilot", False)
                if not isinstance(autopilot, bool):
                    raise ApiError(400, "BAD_INPUT", "托管我自己开关必须是布尔值")
                with ROOMS_LOCK:
                    if len(ROOMS) >= MAX_ROOMS:
                        raise ApiError(503, "ROOM_LIMIT", "房间数量已达演示上限，请重启本地服务")
                    code = _new_room_code()
                    try:
                        game = Game(seed=seed)
                        player = game.add_player(body.get("name"), host=True)
                        if simulate:
                            game.configure_simulated(player.id, True)
                        if autopilot:
                            game.configure_autopilot(player.id, True)
                        room = Room(code, game)
                        ROOMS[code] = room
                    except GameError as exc:
                        raise ApiError(ERROR_STATUS.get(exc.code, 400), exc.code, exc.message) from exc
                self._send_json(200, {
                    "ok": True,
                    "room": code,
                    "playerId": player.id,
                    "token": player.token,
                    "state": _view(room, player.id),
                })
                return
            if len(parts) == 3 and parts[0] == "rooms" and parts[2] == "join":
                room = _get_room(parts[1])
                with room.lock:
                    try:
                        player = room.game.add_player(body.get("name"), host=False)
                    except GameError as exc:
                        raise ApiError(ERROR_STATUS.get(exc.code, 400), exc.code, exc.message) from exc
                    room.last_activity = time.time()
                    view = _view(room, player.id)
                self._send_json(200, {
                    "ok": True,
                    "room": room.code,
                    "playerId": player.id,
                    "token": player.token,
                    "state": view,
                })
                return
            if len(parts) == 3 and parts[0] == "rooms" and parts[2] == "action":
                room = _get_room(parts[1])
                with room.lock:
                    try:
                        result = _action(room, body)
                    except GameError as exc:
                        raise ApiError(ERROR_STATUS.get(exc.code, 400), exc.code, exc.message) from exc
                    room.last_activity = time.time()
                    if result.get("left") and result.get("roomEmpty"):
                        with ROOMS_LOCK:
                            if ROOMS.get(room.code) is room:
                                ROOMS.pop(room.code, None)
                self._send_json(200, result)
                return
            raise ApiError(404, "NOT_FOUND", "接口不存在")
        except ApiError as exc:
            self._send_json(exc.status, {"ok": False, "error": {"code": exc.code, "message": exc.message}})
        except Exception as exc:  # 兜底：演示服务不把堆栈泄露给客户端
            print(f"服务器内部错误：{exc!r}", file=sys.stderr, flush=True)
            self._send_json(500, {"ok": False, "error": {"code": "INTERNAL", "message": "服务器内部错误，请查看终端日志"}})


class DemoServer(socketserver.ThreadingMixIn, http.server.HTTPServer):
    daemon_threads = True
    allow_reuse_address = True


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="启动方块交易所 Demo 本地服务器（真人 PvP 房 + 离线练习）")
    parser.add_argument(
        "--host",
        default="127.0.0.1",
        help="监听地址（默认仅本机 127.0.0.1；局域网多设备试玩可传 0.0.0.0）",
    )
    parser.add_argument(
        "--port",
        type=int,
        default=DEFAULT_PORT,
        help=f"监听端口（默认 {DEFAULT_PORT}；0 表示由系统分配，端口被占用时向后尝试 {PORT_TRIES} 个）",
    )
    parser.add_argument("--no-open", action="store_true", help="不自动打开浏览器")
    return parser.parse_args()


def pick_port(requested: int) -> int:
    if requested == 0:
        return 0
    if not 1 <= requested <= 65535:
        raise ValueError("端口必须在 1–65535 之间（或使用 0 自动分配）")
    return requested


def main() -> int:
    args = parse_args()
    try:
        base_port = pick_port(args.port)
    except ValueError as exc:
        print(f"参数错误：{exc}", file=sys.stderr)
        return 2

    handler = functools.partial(DemoHandler, directory=str(ROOT))
    httpd: DemoServer | None = None
    if base_port == 0:
        httpd = DemoServer((args.host, 0), handler)
    else:
        last_error: OSError | None = None
        for offset in range(PORT_TRIES):
            port = base_port + offset
            if port > 65535:
                break
            try:
                httpd = DemoServer((args.host, port), handler)
                break
            except OSError as exc:
                last_error = exc
        if httpd is None:
            print(
                f"无法绑定 {args.host}:{base_port}–{base_port + PORT_TRIES - 1}：{last_error}",
                file=sys.stderr,
            )
            return 1

    actual_port = httpd.server_address[1]
    display_host = "127.0.0.1" if args.host in ("0.0.0.0", "") else args.host
    url = f"http://{display_host}:{actual_port}/"
    print(f"方块交易所 · 玩家盘（真人 PvP 房）：{url}", flush=True)
    print(f"离线练习场（旧版人机托管）：{url}offline.html", flush=True)
    print("房间保存在本进程内存中，重启服务即清空；按 Ctrl+C 停止。", flush=True)
    if not args.no_open:
        threading.Timer(0.5, lambda: webbrowser.open(url)).start()
    try:
        httpd.serve_forever()
    except KeyboardInterrupt:
        print("\n已停止。", flush=True)
    finally:
        httpd.server_close()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
