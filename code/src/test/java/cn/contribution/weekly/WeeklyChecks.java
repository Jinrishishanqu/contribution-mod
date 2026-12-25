package cn.contribution.weekly;

import static cn.contribution.account.AccountService.uuidBytes;
import static cn.contribution.weekly.WeeklyService.*;

import cn.contribution.config.ServerConfig;
import cn.contribution.database.DatabaseService;
import cn.contribution.database.DatabaseState;

import com.mojang.serialization.JsonOps;

import io.netty.buffer.Unpooled;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.dialog.Dialog;

import java.nio.file.*;
import java.sql.*;
import java.time.*;
import java.util.*;

public final class WeeklyChecks {
    private static final long BASE = Instant.parse("1995-01-02T00:00:00Z").getEpochSecond();

    private static void check(boolean b, String label) {
        if (!b) throw new AssertionError(label);
    }

    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        check(
                start(BASE - 1) == BASE - WEEK
                        && start(BASE) == BASE
                        && start(BASE + WEEK - 1) == BASE,
                "Monday start");
        var config = new ServerConfig();
        config.database.mode = "embedded";
        config.databaseThreads = 3;
        var file = Files.createTempDirectory(Path.of("build"), "weekly-").resolve("contribution");
        try (var db = new DatabaseService(config, file)) {
            check(db.start().join() == DatabaseState.AVAILABLE, "startup");
            shared(db, db);
            var service = new WeeklyService(db, config);
            check(service.edition(0).join().preview(), "first preview");
            check(service.edition(BASE).join() == null, "invalid issue");
            check(!db.transaction(c -> publish(c, BASE + 100)).join(), "initialization");
            var x = db.transaction(c -> publish(c, BASE + WEEK + GRACE));
            var y = db.transaction(c -> publish(c, BASE + WEEK + GRACE));
            check(x.join() != y.join(), "concurrent publication");
            for (int i = 2; i <= 7; i++) {
                long now = BASE + i * WEEK + GRACE;
                check(db.transaction(c -> publish(c, now)).join(), "catchup");
            }
            check(
                    service.archive(1).join().more()
                            && service.archive(2).join().starts().equals(List.of(BASE)),
                    "pagination");
            check(
                    wire(WeeklyCommands.archivePage(service.archive(1).join(), 1))
                            .contains("/weekly archive 2"),
                    "next page");
        }
        try (var db = new DatabaseService(config, file)) {
            check(db.start().join() == DatabaseState.AVAILABLE, "restart");
            check(
                    !db.transaction(c -> publish(c, BASE + 7 * WEEK + GRACE)).join(),
                    "restart cursor");
            var service = new WeeklyService(db, config);
            check(service.edition(0).join().digest().week() == BASE + 6 * WEEK, "latest issue");
            check(service.edition(BASE).join().digest().week() == BASE, "read first");
        }
        System.out.println("WEEKLY_PASS");
    }

    /**
     * Uses a reserved historical date and rolls back all fixtures, including the scheduler cursor.
     */
    public static void shared(DatabaseService db, DatabaseService other) {
        db.transaction(
                        c -> {
                            var before = c.setSavepoint();
                            try {
                                scenario(c);
                            } finally {
                                c.rollback(before);
                            }
                            return null;
                        })
                .join();
        var cfg = new ServerConfig();
        check(
                new WeeklyService(other, cfg).edition(BASE).join() == null,
                "rollback across readers");
        System.out.println("SHARED_WEEKLY_PASS");
    }

    private static void scenario(Connection c) throws SQLException {
        long until = BASE + WEEK;
        byte[] player = uuidBytes(UUID.randomUUID());
        sql(c, "UPDATE weekly_clock SET next_week=0 WHERE singleton_id=1");
        check(!publish(c, BASE + 100), "first week");
        check(!publish(c, until + GRACE - 1), "grace");
        // Do not infer a completion time from the order posting time.
        ledger(c, player, BASE, "TASK_POST", -15, false);
        ledger(c, player, BASE + 1, "TASK_REWARD", 15, true);
        ledger(c, player, until - 1, "TASK_REWARD", 8, false);
        ledger(c, player, until, "TASK_REWARD", 77, false);
        ledger(c, player, BASE + 2, "TASK_REFUND", 20, false);
        sql(
                c,
                "INSERT INTO verified_challenge_week(week_start,theme_key,scale_factor)"
                        + " VALUES(?,'HARVEST',1)",
                BASE);
        check(!publish(c, until + GRACE), "wait for challenge");
        sql(
                c,
                "UPDATE verified_challenge_week SET"
                    + " closed_at=?,succeeded=TRUE,participants=7,medal_count=4 WHERE week_start=?",
                until + 60,
                BASE);
        sql(
                c,
                "INSERT INTO market_report_clock(singleton_id,since_hour) VALUES(1,?) ON DUPLICATE"
                        + " KEY UPDATE since_hour=VALUES(since_hour)",
                BASE / 3600);
        sql(
                c,
                "INSERT INTO company_clock(singleton_id,epoch_hour) VALUES(1,?) ON DUPLICATE KEY"
                        + " UPDATE epoch_hour=VALUES(epoch_hour)",
                BASE / 3600 + 5);
        check(!publish(c, until + GRACE), "wait for market");
        sql(c, "UPDATE company_clock SET epoch_hour=? WHERE singleton_id=1", until / 3600);
        sql(
                c,
                "INSERT INTO"
                    + " stock_listing(stock_id,item_id,item_name,industry_id,listed_day,initial_price,price,high_price,low_price,wave_base,ou_noise,status,last_price_day)"
                    + " VALUES(-746,'stone','周报测试','test',0,20,20,20,20,0,0,'ACTIVE',0)");
        sql(
                c,
                "INSERT INTO stock_company(stock_id,company_key,fair,business)"
                        + " VALUES(-746,'testweekly',20,'weekly')");
        sql(
                c,
                "INSERT INTO market_work_day(company_key,quote_day,units)"
                        + " VALUES('testweekly',?,160),('testweekly',?,5000)",
                BASE / 86400,
                until / 86400);
        sql(
                c,
                "INSERT INTO market_payout(stock_id,week_end,budget,distributed)"
                        + " VALUES(-746,?,9,5)",
                until / 3600);
        sql(
                c,
                "INSERT INTO"
                    + " community_event(event_key,category,occurred_at,headline,narrative,author_name)"
                    + " VALUES('weekly-test','manual',?,'大厅开放','公开','管理员')",
                BASE);
        sql(
                c,
                "INSERT INTO"
                    + " server_event(creation_token,creator_uuid,creator_name,title,description,starts_at,ends_at,capacity,revision,server_id,dimension_id,block_x,block_y,block_z)"
                    + " VALUES(?,?,'Host','游园会','活动',?,?,4,1,'test','overworld',1,2,3)",
                player,
                player,
                until,
                until + 120);
        sql(
                c,
                "INSERT INTO"
                    + " landmark(creation_token,owner_uuid,last_editor_uuid,revision,name,facility_type,visit_status,server_id,dimension_id,block_x,block_y,block_z,completed_at,builders,designers,introduction,instructions,created_at,updated_at)"
                    + " VALUES(?,?,?,1,'新机房','机器','开放','test','overworld',1,2,3,1,'','','','',?,?)",
                player,
                player,
                player,
                BASE + 1,
                BASE + 1);
        check(publish(c, until + GRACE), "publish");
        check(!publish(c, until + GRACE), "publish once");
        var d = collect(c, BASE, until + GRACE);
        check(d.jobs().equals(new Jobs(1, 2, 23)), "ledger window");
        check(d.market().points() == 8 && d.market().paid() == 5, "market");
        check(d.challenge().medals() == 4 && d.challenge().phase().equals("won"), "settlement");
        var visible = WeeklyStories.links(c, BASE, until);
        check(visible.size() == 3, "visible headlines");
        var e = new Edition(d, false, visible);
        check(wire(WeeklyCommands.render(e, true)).contains("游园会"), "forecast");
        check(wire(WeeklyCommands.render(e, false)).contains("23 点"), "cover");
        sql(c, "UPDATE landmark SET archived=1 WHERE creation_token=?", player);
        sql(c, "UPDATE server_event SET cancelled=TRUE WHERE creation_token=?", player);
        sql(c, "UPDATE community_event SET hidden=TRUE WHERE event_key='weekly-test'");
        check(WeeklyStories.links(c, BASE, until).isEmpty(), "withdraw, archive and cancel");
        check(
                wire(WeeklyCommands.render(new Edition(d, false, List.of()), true))
                        .contains("本期暂无公开条目"),
                "empty highlights still encode a playable screen");
        check(
                count(c, "SELECT COUNT(*) FROM weekly_issue WHERE week_start=" + BASE) == 1,
                "one edition");
        check(
                count(
                                c,
                                "SELECT COUNT(*) FROM post_letter WHERE receiver_uuid IS NULL AND"
                                        + " source_key='weekly:"
                                        + BASE
                                        + "' AND destination='weekly view "
                                        + BASE
                                        + "'")
                        == 1,
                "one broadcast");
    }

    private static void ledger(
            Connection c, byte[] player, long when, String type, int amount, boolean archive)
            throws SQLException {
        String table = archive ? "contribution_transaction_archive" : "contribution_transaction";
        String columns = archive ? "record_no," : "";
        String key = archive ? "-1746," : "";
        try (var q =
                c.prepareStatement(
                        "INSERT INTO "
                                + table
                                + "("
                                + columns
                                + "transaction_id,idempotency_id,request_hash,player_uuid,player_name,amount,income_delta,balance_before,balance_after,type,source,reason,operator,server_id,created_at)"
                                + " VALUES("
                                + key
                                + "?,?,?,?,'User',?,0,100,?,?,'contribution:task','test','test','test',?)")) {
            q.setBytes(1, uuidBytes(UUID.randomUUID()));
            q.setBytes(2, uuidBytes(UUID.randomUUID()));
            q.setBytes(3, new byte[32]);
            q.setBytes(4, player);
            q.setInt(5, amount);
            q.setInt(6, 100 + amount);
            q.setString(7, type);
            q.setTimestamp(
                    8,
                    Timestamp.from(Instant.ofEpochSecond(when)),
                    Calendar.getInstance(TimeZone.getTimeZone("UTC")));
            q.executeUpdate();
        }
    }

    private static long count(Connection c, String sql) throws SQLException {
        try (var q = c.prepareStatement(sql);
                var r = q.executeQuery()) {
            r.next();
            return r.getLong(1);
        }
    }

    private static void sql(Connection c, String text, Object... values) throws SQLException {
        try (var q = c.prepareStatement(text)) {
            for (int i = 0; i < values.length; i++) q.setObject(i + 1, values[i]);
            q.executeUpdate();
        }
    }

    private static String wire(Dialog page) {
        var json = Dialog.DIRECT_CODEC.encodeStart(JsonOps.INSTANCE, page).getOrThrow();
        Dialog.DIRECT_CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();
        var buf = Unpooled.buffer();
        try {
            Dialog.CONTEXT_FREE_STREAM_CODEC.encode(buf, page);
            Dialog.CONTEXT_FREE_STREAM_CODEC.decode(buf);
        } finally {
            buf.release();
        }
        return json.toString();
    }
}
