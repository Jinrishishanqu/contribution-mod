package cn.contribution.monthly;

import static cn.contribution.monthly.MonthlyService.*;

import cn.contribution.config.ServerConfig;
import cn.contribution.database.DatabaseService;
import cn.contribution.database.DatabaseState;

import com.mojang.serialization.JsonOps;

import io.netty.buffer.Unpooled;

import net.minecraft.server.dialog.Dialog;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.*;
import java.time.*;
import java.util.*;

/** Exercise Flyway, JDBC ranges, visibility and immutable honors with a disposable H2 database. */
public final class MonthlyChecks {
    private static final UUID OWNER = new UUID(0, 1), READER = new UUID(0, 2);
    private static final YearMonth MONTH = YearMonth.of(2023, 12);
    private static final Instant START = Instant.parse("2023-11-30T16:00:00Z");

    private MonthlyChecks() {}

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    private static void insert(Connection c, String sql, Object... values) throws SQLException {
        try (var q = query(c, sql, values)) {
            q.executeUpdate();
        }
    }

    public static void main(String[] args) throws Exception {
        run();
    }

    public static void run() throws Exception {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        var config = new ServerConfig();
        config.database.mode = "embedded";
        config.rewards.timeZone = "Asia/Shanghai";
        config.databaseThreads = 2;
        var temp = Files.createTempDirectory(Path.of("build"), "monthly-").resolve("server");
        try (var db = new DatabaseService(config, temp)) {
            check(db.start().join() == DatabaseState.AVAILABLE, "monthly migration");
            var first = new MonthlyService(db, config);
            var second = new MonthlyService(db, config);
            db.transaction(
                            c -> {
                                seed(c, db);
                                return null;
                            })
                    .join();
            var report = first.view(OWNER, "Owner", MONTH).join();
            for (int i = 1; i <= 3; i++) codec(MonthlyCommands.report(report, i));
            codec(MonthlyCommands.directory(first.list(OWNER, null, 1).join(), 1));
            check(
                    report != null && report.income() == 1100 && report.positive() == 1125,
                    "boundary and archive de-duplication");
            check(report.online() == 1234 && report.jobs() == 1, "online, acceptance timestamp");
            check(report.titles().count() == 1 && report.skins().count() == 1, "typed unlocks");
            check(
                    report.sites().count() == 1 && report.events().count() == 1,
                    "exact builder attribution and event attendance");
            check(
                    report.build().placed().intValue() == 25
                            && report.build().leading().equals("土建园林 · 80"),
                    "monthly totals");
            check(
                    second.view(READER, "Owner", MONTH).join() == null
                            && second.list(READER, "Owner", 1).join().months().isEmpty(),
                    "private by default");
            check(
                    first.preference(OWNER, MONTH, "forest").join()
                            && second.view(READER, "Owner", MONTH).join() == null,
                    "cover does not publish");
            check(
                    first.preference(OWNER, MONTH, "on").join()
                            && second.view(READER, "Owner", MONTH)
                                    .join()
                                    .preferences()
                                    .cover()
                                    .equals("forest"),
                    "cross-node share");
            String guest =
                    codec(MonthlyCommands.report(second.view(READER, "Owner", MONTH).join(), 3));
            check(
                    !guest.contains("monthly share") && !guest.contains("monthly cover"),
                    "read-only published page");
            check(
                    second.list(READER, "Owner", 1).join().months().equals(List.of(MONTH))
                            && second.view(READER, "Owner", MONTH.plusMonths(1)).join() == null,
                    "only selected month");
            check(
                    first.preference(OWNER, MONTH, "off").join()
                            && second.view(READER, "Owner", MONTH).join() == null,
                    "revocation on direct reads");
            check(!first.preference(OWNER, MONTH, "unknown").join(), "invalid settings");
            check(
                    !first.nominate(false, 1).join()
                            && first.nominate(false, 2).join()
                            && first.nominate(true, 1).join(),
                    "nomination sources");
            first.scan().join();
            second.scan().join();
            db.transaction(
                            c -> {
                                check(
                                        scalar(
                                                        c,
                                                        "SELECT COUNT(*) FROM monthly_honor WHERE"
                                                                + " honor_key LIKE 'year:2023:%'")
                                                == 2,
                                        "yearly tie");
                                check(
                                        scalar(
                                                        c,
                                                        "SELECT COUNT(*) FROM monthly_honor WHERE"
                                                                + " honor_key LIKE 'first:%'")
                                                == 2,
                                        "challenge participants");
                                check(
                                        scalar(
                                                        c,
                                                        "SELECT COUNT(*) FROM monthly_honor WHERE"
                                                                + " honor_key LIKE 'income:%'")
                                                == 1,
                                        "first income");
                                check(
                                        scalar(
                                                        c,
                                                        "SELECT running_income FROM monthly_income"
                                                                + " WHERE player_uuid=?",
                                                        OWNER)
                                                == 1101,
                                        "idempotent archive cursor");
                                check(
                                        scalar(
                                                        c,
                                                        "SELECT COUNT(*) FROM monthly_honor WHERE"
                                                                + " honor_key LIKE 'activity:%'")
                                                == 1,
                                        "attendance record");
                                return null;
                            })
                    .join();
            check(
                    first.history(OWNER, "2023-12", "all", 1).join().stories().size() == 4,
                    "merged ticket and activity");
            check(
                    first.history(OWNER, "2023", "tickets", 1).join().stories().size() == 1
                            && first.history(READER, "2023", "tickets", 1)
                                    .join()
                                    .stories()
                                    .isEmpty(),
                    "private ticket overlay");
            check(first.history(OWNER, "2023-13", "all", 1).join() == null, "invalid period");
            check(
                    first.history(OWNER, "2024-01", "facility", 1).join().stories().isEmpty(),
                    "different month");
            db.transaction(
                            c -> {
                                insert(c, "UPDATE community_event SET hidden=TRUE");
                                insert(c, "UPDATE landmark SET archived=2");
                                insert(c, "UPDATE monthly_build SET points=0");
                                return null;
                            })
                    .join();
            second.scan().join();
            check(
                    second.history(READER, "2023", "all", 1).join().stories().isEmpty(),
                    "withdrawn and deleted sources");
            check(
                    second.history(OWNER, "all", "hall", 1).join().stories().size() == 3,
                    "hidden sources and frozen annual evidence");
            var after = first.view(OWNER, "Owner", MONTH).join();
            check(
                    after.events().count() == 0 && after.sites().count() == 0,
                    "source visibility on reread");
        }
        System.out.println("MONTHLY_PASS");
    }

    private static String codec(Dialog page) {
        var json = Dialog.DIRECT_CODEC.encodeStart(JsonOps.INSTANCE, page).getOrThrow();
        Dialog.DIRECT_CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();
        var buffer = Unpooled.buffer();
        try {
            Dialog.CONTEXT_FREE_STREAM_CODEC.encode(buffer, page);
            var decoded = Dialog.CONTEXT_FREE_STREAM_CODEC.decode(buffer);
            check(
                    decoded.common().title().getString().equals(page.common().title().getString()),
                    "monthly dialog title");
        } finally {
            buffer.release();
        }
        return json.toString();
    }

    private static void seed(Connection c, DatabaseService db) throws SQLException {
        var key = key(MONTH);
        var epoch = START.getEpochSecond();
        for (var user : List.of(OWNER, READER)) {
            String name = user.equals(OWNER) ? "Owner" : "Reader";
            insert(
                    c,
                    "INSERT INTO"
                        + " contribution_account(player_uuid,player_name,player_name_normalized,created_at,updated_at)"
                        + " VALUES(?,?,?,?,?)",
                    user,
                    name,
                    name.toLowerCase(Locale.ROOT),
                    START,
                    START);
            insert(
                    c,
                    "INSERT INTO monthly_build VALUES(?,?,'construction_landscaping',0,0,80)",
                    user,
                    key);
        }
        insert(c, "UPDATE monthly_clock SET coverage_start=?", START);
        insert(c, "INSERT INTO monthly_build VALUES(?,?,'',25,99,0)", OWNER, key);
        try (var build = new MonthlyBuild(c, "Asia/Shanghai")) {
            build.blocks(OWNER, 3, 5);
            build.blocks(OWNER, 2, 6);
            build.industry(OWNER, "mining_metallurgy", 55);
            build.flush();
        }
        check(
                scalar(c, "SELECT SUM(placed) FROM monthly_build WHERE player_uuid=?", OWNER) == 30,
                "batch addition");
        insert(
                c,
                "INSERT INTO checkin_daily(player_uuid,calendar_day,online_seconds)"
                        + " VALUES(?,?,1234)",
                OWNER,
                db.rewardDates().store(MONTH.atDay(1)));
        insert(
                c,
                "INSERT INTO"
                    + " verified_task(request_id,publisher_name,goal_key,target_count,reward,fee,posted_at,expires_at,worker_uuid,progress_count,phase,completed_at)"
                    + " VALUES(?,'System','mine',1,5,0,0,1,?,1,'DONE',?)",
                UUID.randomUUID(),
                OWNER,
                START);
        insert(c, "INSERT INTO player_title_grant VALUES(?,'rescue',?)", OWNER, START);
        insert(
                c,
                "INSERT INTO player_cosmetic VALUES(?,'skin/axe/example',?,?,FALSE)",
                OWNER,
                UUID.randomUUID(),
                START);
        for (int n = 0; n < 3; n++) {
            int amount = n == 0 ? 1100 : n == 1 ? 25 : 1;
            insert(
                    c,
                    "INSERT INTO"
                        + " contribution_transaction(transaction_id,idempotency_id,request_hash,player_uuid,player_name,amount,income_delta,balance_before,balance_after,type,source,reason,operator,server_id,created_at)"
                        + " VALUES(?,?,?,?,'Owner',?,?,0,?,?,'test','test','test','test',?)",
                    UUID.randomUUID(),
                    UUID.randomUUID(),
                    new byte[32],
                    OWNER,
                    amount,
                    n == 1 ? 0 : amount,
                    amount,
                    n == 1 ? "REFUND" : "DEVELOP",
                    n == 2 ? Instant.parse("2023-12-31T16:00:00Z") : START);
        }
        insert(
                c,
                "INSERT INTO contribution_transaction_archive SELECT * FROM"
                        + " contribution_transaction WHERE record_no=1");
        insert(
                c,
                "INSERT INTO"
                    + " landmark(creation_token,owner_uuid,last_editor_uuid,revision,archived,name,facility_type,visit_status,server_id,dimension_id,"
                    + " block_x,block_y,block_z,completed_at,builders,designers,introduction,instructions,created_at,updated_at)"
                    + " VALUES(?,?,?,1,1,'Site','A','B','server','dim',0,0,0,?,'Other,Owner','','','',0,0)",
                UUID.randomUUID(),
                OWNER,
                OWNER,
                epoch);
        insert(
                c,
                "INSERT INTO"
                    + " server_event(creation_token,creator_uuid,creator_name,title,description,starts_at,ends_at,capacity,revision,server_id,dimension_id,block_x,block_y,block_z,recorded)"
                    + " VALUES(?,?,'Owner','Visit','show',?,?,2,1,'server','dim',0,0,0,TRUE)",
                UUID.randomUUID(),
                OWNER,
                epoch,
                epoch + 60);
        insert(c, "INSERT INTO server_event_guest VALUES(1,?,?,?)", OWNER, epoch, epoch + 2);
        insert(
                c,
                "INSERT INTO"
                    + " community_event(event_key,category,occurred_at,headline,narrative,author_name)"
                    + " VALUES"
                    + " ('activity:1','activity',?,'Visit','show','Owner'),('entry','manual',?,'Honor','result','Owner'),('week-50','challenge',?,'Done','Challenge','System')",
                epoch + 60,
                epoch,
                epoch);
        insert(c, "INSERT INTO community_ticket VALUES(?,1,'Owner')", OWNER);
        insert(c, "INSERT INTO verified_challenge_week VALUES(50,'abc',1,?,TRUE,2,0)", epoch);
        insert(
                c,
                "INSERT INTO verified_challenge_score VALUES(50,?,1,0,0),(50,?,0,1,0)",
                OWNER,
                READER);
    }
}
