"""Isolated, localhost-only Velocity + two Fabric backends + fresh MySQL integration exercise."""

import argparse
import contextlib
import hashlib
import os
import re
import secrets
import shutil
import subprocess as sp
import time
from pathlib import Path
from zipfile import ZipFile

from landings import arrival
from lab import (
    BUILD,
    ENC,
    ROOT,
    check,
    check_receipts,
    client,
    command,
    log,
    port,
    prepare,
    run,
    s,
    server,
    server_port,
    stage,
    wait,
)

MYSQL = ROOT / ".test-tools/mysql-8.4.6-winx64"
VELOCITY = BUILD / "deps/velocity-4.4.1.jar"
FORWARDER = BUILD / "deps/FabricProxy-Lite-2.12.0.jar"


class Database:
    def __init__(self, work, seed=None):
        self.seed = seed
        self.home = work / "sql"
        self.home.mkdir()
        self.port = port()
        self.env = dict(os.environ, CONTRIBUTION_DB_PASSWORD=secrets.token_hex(24))
        self.args = [
            "--no-defaults",
            "--protocol=tcp",
            "--host=127.0.0.1",
            f"--port={self.port}",
            "--user=root",
        ]

    def query(self, sql, schema=True):
        args = [MYSQL / "bin/mysql.exe", *self.args, "--default-character-set=utf8mb4", "-BNr"]
        if schema:
            args.append("expedition")
        result = sp.run(
            args, check=True, input=sql.encode(), stdout=sp.PIPE, creationflags=sp.CREATE_NO_WINDOW
        )
        return result.stdout.decode("utf-8").strip()

    def config(self, key):
        return dict(
            serverId=key,
            mainServer=key == "survival",
            statisticsServers=["survival"],
            database=dict(
                username="tester",
                mode="mysql",
                jdbcUrl=f"jdbc:mysql://127.0.0.1:{self.port}/expedition?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC&characterEncoding=utf8",
            ),
        )

    @contextlib.contextmanager
    def temporary(self):
        # The directory is made exclusively for this test, never an existing data directory.
        datadir = os.path.relpath(self.home / "data", MYSQL).replace("\\", "/")
        args = [
            MYSQL / "bin/mysqld.exe",
            "--no-defaults",
            "--basedir=.",
            f"--datadir={datadir}",
            "--mysqlx=OFF",
            "--bind-address=127.0.0.1",
            f"--port={self.port}",
            "--console",
            "--skip-log-bin",
            "--innodb-buffer-pool-size=96M",
            "--innodb-flush-log-at-trx-commit=2",
            "--local-infile=OFF",
            "--secure-file-priv=NULL",
        ]
        template = BUILD / "empty-mysql-8.4.6"
        if self.seed:
            if not re.fullmatch("velocity-[a-z0-9_-]+", self.seed):
                raise ValueError("Unknown seed")
            seed = BUILD / self.seed / "sql"
            if (
                "Shutdown complete" not in log(seed / "console.log")
                or not (seed / "data/expedition/raid_run.ibd").is_file()
            ):
                raise ValueError("The lab seed must be a cleanly stopped, migrated MySQL instance")
            shutil.copytree(seed / "data", self.home / "data")
        elif not template.exists():
            with (self.home / "init.log").open("wb") as stream:
                sp.run(
                    ["bin/mysqld.exe", *args[1:], "--initialize-insecure"],
                    executable=args[0],
                    cwd=MYSQL,
                    stdout=stream,
                    stderr=sp.STDOUT,
                    check=True,
                    creationflags=sp.CREATE_NO_WINDOW,
                )
            shutil.copytree(self.home / "data", template)
        else:
            assert (template / "mysql.ibd").is_file() and not (template / "expedition").exists()
            shutil.copytree(template, self.home / "data")
        with (self.home / "console.log").open("wb") as stream:
            proc = sp.Popen(
                ["bin/mysqld.exe", *args[1:]],
                executable=args[0],
                cwd=MYSQL,
                stdout=stream,
                stderr=sp.STDOUT,
                creationflags=sp.CREATE_NO_WINDOW,
            )
            wait(
                lambda: (
                    proc.poll() is not None
                    or "ready for connections" in log(self.home / "console.log")
                ),
                240,
                "test MySQL",
            )
            check(proc, self.home)
            assert self.home.parent.name in self.query("select @@datadir", False)
            try:
                if self.seed:
                    if self.query("SELECT count(*) FROM contribution_account") != "0":
                        raise ValueError("Only a lab seed without players is allowed")
                    self.query(
                        "ALTER USER 'tester'@'127.0.0.1' IDENTIFIED BY '"
                        + self.env["CONTRIBUTION_DB_PASSWORD"]
                        + "';",
                        False,
                    )
                else:
                    self.query(
                        "CREATE DATABASE expedition CHARACTER SET utf8mb4; CREATE USER 'tester'@'127.0.0.1' IDENTIFIED BY '"
                        + self.env["CONTRIBUTION_DB_PASSWORD"]
                        + "'; GRANT ALL PRIVILEGES ON expedition.* TO 'tester'@'127.0.0.1';",
                        False,
                    )
                yield
            finally:
                sp.run(
                    [MYSQL / "bin/mysqladmin.exe", *self.args, "shutdown"],
                    check=True,
                    creationflags=sp.CREATE_NO_WINDOW,
                )
                print("MySQL stopped", proc.wait(90), flush=True)


def proxy_config(home, ports, incoming, secret, *, prefer_raid=False):
    home.mkdir()
    with ZipFile(VELOCITY) as z:
        template = z.read("default-velocity.toml").decode()
    template = template.replace('bind = "0.0.0.0:25565"', f'bind = "127.0.0.1:{incoming}"').replace(
        "online-mode = true", "online-mode = false"
    )
    template = template.replace(
        'player-info-forwarding-mode = "NONE"', 'player-info-forwarding-mode = "MODERN"'
    )
    template = template.replace(
        "force-key-authentication = true", "force-key-authentication = false"
    )
    template = template.replace("login-ratelimit = 3000", "login-ratelimit = 200").replace(
        "read-timeout = 30000", "read-timeout = 90000"
    )
    template = (
        template[: template.index("[servers]")]
        + "[servers]\n"
        + "".join(f'{k} = "127.0.0.1:{v}"\n' for k, v in ports.items())
        + ('try = ["raid"]\n' if prefer_raid else 'try = ["survival"]\n')
        + "[forced-hosts]\n"
        + template[template.index("[advanced]") :]
    )
    assert (
        f'bind = "127.0.0.1:{incoming}"' in template
        and 'player-info-forwarding-mode = "MODERN"' in template
    )
    (home / "velocity.toml").write_text(template, encoding="utf8")
    (home / "forwarding.secret").write_text(secret, encoding="ascii")
    (home / "plugins/bStats").mkdir(parents=True)
    (home / "plugins/bStats/config.txt").write_text(
        "enabled=false\nlogFailedRequests=false\n", encoding="ascii"
    )


@contextlib.contextmanager
def proxy(home):
    proc = run(
        home,
        args=(
            "-Xmx384M",
            "-XX:ActiveProcessorCount=2",
            "-Dterminal.jline=false",
            "-Dterminal.ansi=false",
            "-jar",
            str(VELOCITY),
        ),
    )
    try:

        def listening():
            check(proc, home)
            return "Listening on" in log(home / "console.log")

        wait(listening, 120, "Velocity ready")
        print("Velocity running", flush=True)
        yield proc
    finally:
        if proc.poll() is None:
            command(proc, "shutdown")
            print("Velocity stopped", proc.wait(timeout=90), flush=True)


def backend(work, key, runtime, probe, eula, secret, db, modded):
    sd, cd = stage(work / key, runtime, probe, eula, raid=key == "raid", modded=modded)
    assert "server-ip=127.0.0.1" in log(sd / "server.properties")
    (sd / "config/contribution").mkdir(parents=True)
    (sd / "config/FabricProxy-Lite.toml").write_text(
        'secret = "'
        + secret
        + '"\nhackOnlineMode = false\nhackEarlySend = false\nhackMessageChain = true\n',
        encoding="ascii",
    )
    s.write_json(sd / "config/contribution/server.json", db.config(key))
    (sd / "mods").mkdir(exist_ok=True)
    shutil.copyfile(FORWARDER, sd / "mods" / FORWARDER.name)
    return sd, cd, int(server_port(sd))


def test(eula, modded, seed=None, schema_only=False, vanilla_version=None, recheck=None):
    assert (
        hashlib.sha512(FORWARDER.read_bytes()).hexdigest()
        == "b479c3ed1fe83929cad40e5c925ae2702da879b88a0271a24266cd21ecc037953f347cbe61ac7b7334e087544ee2ce5bf1f041fc3e64f50474404ad564c146f7"
    )
    assert (
        hashlib.sha256(VELOCITY.read_bytes()).hexdigest()
        == "b42e65870c967e066c4ec464fcebfa115658facb676e0cce6077116b094e0b78"
    )
    work, runtime, probe = prepare("velocity-")
    db = Database(work, seed)
    secret = secrets.token_hex(32)
    survival, cd, sp1 = backend(work, "survival", runtime, probe, eula, secret, db, modded)
    raid, _, sp2 = backend(work, "raid", runtime, probe, eula, secret, db, modded)
    if recheck is not None:
        import casting
        # Keep the transfer exercise's draw random. Only subsequent reaction
        # trials have a specified opponent. No lab mod is sent to the proxy.
        casting.install(raid, runtime, selection=-1)
        casting.fixture(raid, runtime, "wardrobe", "Wardrobe")
    extra = []
    incoming = port()
    proxy_config(
        work / "proxy",
        dict(survival=sp1, raid=sp2),
        incoming,
        secret,
        prefer_raid=bool(vanilla_version),
    )
    args = (
        (cd / "run.args")
        .read_text(encoding=ENC)
        .replace(f"127.0.0.1:{sp1}", f"127.0.0.1:{incoming}")
    )
    (cd / "run.args").write_text(args, encoding=ENC)

    def ready(sd, key):
        def until():
            data = log(sd / "console.log")
            if " ERROR]" in data or "/ERROR]" in data or "could not be loaded" in data:
                raise RuntimeError(data[-1300:])
            return f"Database is available for server_id={key}" in data

        wait(until, 900, "DB " + key)

    with db.temporary(), proxy(work / "proxy"), server(survival, db.env) as primary:
        ready(survival, "survival")
        with server(raid, db.env) as secondary:
            ready(raid, "raid")
            assert "Raid void dimension count=1" in log(raid / "console.log")
            if vanilla_version:
                import vanilla

                vanilla.exercise(vanilla_version, work, cd, runtime, incoming, raid)
            elif not schema_only:
                extra = exercise(db, cd, primary, secondary, modded, raid, recheck)
        assert "ERROR]" not in log(raid / "console.log")
    assert "ERROR]" not in log(survival / "console.log")
    if not schema_only and not vanilla_version:
        check_receipts(survival)
        contacts = []
        rows = check_receipts(
            raid, ["ABANDONED"] + ["EXTRACTED"] * len(extra), [("EXCHANGE", 200)],
            contacts=contacts,
        )
        assert rows[0]["outcome"] == "ABANDONED"
        assert rows[0]["earned"] == 0 and rows[0]["credits"] == 200
        if extra:
            from responses import verify_cases
            verify_cases(raid.parent, extra, rows[1:], contacts[1:])
    print("SCHEMA PASS" if schema_only else "VELOCITY PASS", modded, flush=True)


def exercise(db, cd, primary, secondary, modded, raid, recheck):
    with client(cd) as c:
        first = c.until(lambda text: text.startswith("- ") and len(text.split()) >= 7, timeout=320)
        print("Survival", first, flush=True)
        uuid = first.split()[1]
        assert len(uuid) == 36
        wait(
            lambda: (
                db.query("SELECT count(*) FROM contribution_account WHERE player_name='RailFox'")
                == "1"
            ),
            30,
        )
        command(primary, 'contribution admin balance add RailFox 10 "test" true')
        command(primary, "give RailFox minecraft:diamond 3")
        c.until(lambda t: "3 " in t, "read", 12)
        wait(
            lambda: (
                db.query("SELECT balance FROM contribution_account WHERE player_name='RailFox'")
                == "10"
            ),
            18,
            "credit on survival",
        )
        db.query(
            "INSERT INTO reward_delivery(delivery_id,player_uuid,item_id,item_count,source,status,created_at) SELECT UUID_TO_BIN(UUID()),player_uuid,'minecraft:apple',2,'test:lab','PENDING',CURRENT_TIMESTAMP(6) FROM contribution_account WHERE player_name='RailFox';"
        )
        c.input("command server raid")
        second = c.at(8.5, 81, 12.5, timeout=65)
        assert second.split()[1] == uuid
        time.sleep(2)
        assert not c.input("read")
        c.input("command raid")
        c.visible("集结大厅", 16)
        c.picture("raid-board")
        assert c.input("status").startswith("RaidScreen" if modded else "ContainerScreen")
        if modded:
            c.press("补给", "补给")
            c.press("兑换战备", "核对交易")
            c.press("确认交易", "补给")
        else:
            for slot, title in [(3, "补给"), (49, "核对交易"), (49, "补给")]:
                c.input(f"slot {slot} PICKUP")
                c.visible(title, 12)
                time.sleep(0.45)
        row = "SELECT CONCAT(a.balance,':',a.total_income,':',p.credits) FROM contribution_account a JOIN raid_profile p ON a.player_uuid=p.player_uuid WHERE a.player_name='RailFox'"
        wait(lambda: db.query(row) == "8:10:200", 20, "single weekly exchange")
        assert db.query("SELECT status FROM reward_delivery WHERE source='test:lab'") == "PENDING"
        print("Raid", second, "after exchange", db.query(row), "reward held", flush=True)
        c.input("close")
        time.sleep(0.5)
        c.input("command server survival")
        time.sleep(3)
        third = c.until(
            lambda t: t.startswith("- ") and len(t.split()) >= 7 and float(t.split()[3]) < 40,
            timeout=70,
        )
        assert third.split()[1] == uuid
        wait(
            lambda: (
                db.query("SELECT status FROM reward_delivery WHERE source='test:lab'")
                == "DELIVERED"
            ),
            30,
            "delivery on survival",
        )
        items = c.until(lambda t: "3 " in t and "2 " in t, "read", 15)
        assert db.query(row) == "8:10:200"
        assert db.query("SELECT count(*) FROM raid_order WHERE action_key='EXCHANGE'") == "1"
        print("Survival returned", third, items, flush=True)
        c.input("command server raid")
        fourth = c.at(8.5, 81, 12.5, timeout=65)
        assert fourth.split()[1] == uuid
        time.sleep(2)
        c.input("command raid vanilla")
        c.visible("集结大厅", 15)
        for slot in [3, 49]:
            c.input(f"slot {slot} PICKUP")
            time.sleep(0.7)
        c.until(lambda t: "本周已兑换" in t, "read", 15)
        assert db.query(row) == "8:10:200"
        c.input("close")
        time.sleep(0.7)
        assert not c.input("read")
        c.input("command raid vanilla")
        c.visible("集结大厅", 16)
        c.input("slot 7 PICKUP")
        c.visible("地图选择", 12)
        c.input("slot 12 PICKUP")
        c.visible("集结大厅", 12)
        c.until(lambda t: "分拣中心" in t, "read", 15)
        c.input("slot 49 PICKUP")
        c.visible("确认出击", 12)
        time.sleep(0.6)
        c.input("slot 49 PICKUP")
        arrival(c, "depot", compass=False)
        c.until(lambda t: "巡检短剑" in t and "行动终端" in t, "read", 15)
        assert db.query("SELECT count(*) FROM raid_profile WHERE active_run IS NOT NULL") == "1"
        if recheck is not None:
            import wardrobe
            wardrobe.inspect(raid, c, pictures=False)
        c.input("command server survival")
        time.sleep(2)
        returned = c.until(
            lambda t: t.startswith("- ") and len(t.split()) >= 7 and float(t.split()[3]) < 40,
            timeout=70,
        )
        assert returned.split()[1] == uuid
        wait(
            lambda: db.query("SELECT phase FROM raid_run") == "ABANDONED",
            28,
            "mid-run server switch",
        )
        assert db.query("SELECT count(*) FROM raid_profile WHERE active_run IS NOT NULL") == "0"
        items = c.until(lambda t: "3 钻石" in t and "2 苹果" in t, "read", 24)
        assert len(items.strip().splitlines()) == 2 and db.query(row) == "8:10:200"
        print("Switched mid-run, ABANDONED, survival inventory", items, flush=True)
        c.input("command server raid")
        c.at(8.5, 81, 12.5, timeout=70)
        time.sleep(2)
        assert not c.input("read")
        assert db.query("SELECT phase FROM raid_run") == "ABANDONED"
        print("TRANSFER PASS", flush=True)
        if recheck:
            from responses import run_cases
            return run_cases(raid, secondary, c, recheck, modded)
        return []


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--eula", required=True, type=Path)
    parser.add_argument("--modded", action="store_true")
    parser.add_argument("--seed", help="Reuse a stopped lab instance name with zero accounts")
    parser.add_argument("--schema-only", action="store_true")
    parser.add_argument(
        "--vanilla", type=Path, help="Manual test with a local PCL 26.3 version directory"
    )
    from responses import CASES
    parser.add_argument("--recheck", nargs="*", choices=CASES,
                        help="Check all 148 names then replay selected reactions without reopening the game")
    opt = parser.parse_args()
    if opt.recheck is not None and (opt.schema_only or opt.vanilla or len(set(opt.recheck)) != len(opt.recheck)):
        parser.error("Choose one automated client and distinct opponents for --recheck")
    if opt.vanilla and (opt.modded or opt.schema_only):
        parser.error("Choose a single client type")
    test(opt.eula, opt.modded, opt.seed, opt.schema_only, opt.vanilla, opt.recheck)
