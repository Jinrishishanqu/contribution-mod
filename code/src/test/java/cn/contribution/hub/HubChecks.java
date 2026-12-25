package cn.contribution.hub;

import static cn.contribution.account.AccountService.uuidBytes;
import static cn.contribution.hub.HubService.*;

import cn.contribution.config.ServerConfig;
import cn.contribution.database.*;

import java.nio.file.*;
import java.sql.*;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.*;

public final class HubChecks {
    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
    }

    private static void sql(Connection c, String text, Object... args) throws SQLException {
        try (var q = c.prepareStatement(text)) {
            int i = 0;
            for (var v : args)
                if (v instanceof UUID id) q.setBytes(++i, uuidBytes(id));
                else q.setObject(++i, v);
            q.executeUpdate();
        }
    }

    private static void tx(Connection c, UUID p, String type, int amount, int income, String source)
            throws SQLException {
        sql(
                c,
                """
                INSERT INTO contribution_transaction(transaction_id,idempotency_id,request_hash,player_uuid,player_name,
                amount,income_delta,balance_before,balance_after,type,source,reason,operator,server_id,created_at)
                VALUES(?,?,?,?,'Foo_bar',?,?,50,?,?,?,'sample','system','node',CURRENT_TIMESTAMP)
                """,
                UUID.randomUUID(),
                UUID.randomUUID(),
                new byte[32],
                p,
                amount,
                income,
                50 + amount,
                type,
                source);
    }

    private static Entry fixture(Connection c, UUID id) throws SQLException {
        check(EconomyReport.collect(c, Instant.now()).overview().contains("暂无账户"), "empty");
        sql(
                c,
                "INSERT INTO contribution_account"
                    + " VALUES(?,'Foo_bar','foo_bar',110,110,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP),(?,'Second','second',20,20,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP),(?,'bot_2','bot_2',55,55,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)",
                id,
                UUID.randomUUID(),
                UUID.randomUUID());
        sql(
                c,
                "INSERT INTO shop_offer(name,item_id,item_count,price,updated_at)"
                        + " VALUES('样品%','minecraft:stone',1,11,CURRENT_TIMESTAMP)");
        sql(
                c,
                """
                INSERT INTO post_letter(source_key,category,sender_name,receiver_uuid,receiver_name,subject,message,destination,posted_at)
                VALUES('sample','system','test',?,'Foo_bar','notice','hidden text','',CURRENT_TIMESTAMP)
                """,
                id);
        check(readFocus(c, id).summary().equals("未读 1"), "personal unread");
        check(readFocus(c, UUID.randomUUID()).links().isEmpty(), "other mailbox hidden");
        sql(
                c,
                "INSERT INTO post_receipt(player_uuid,letter_id) SELECT ?,letter_id FROM"
                        + " post_letter",
                id);
        check(readFocus(c, id).links().isEmpty(), "mark read");
        check(
                search(c, id, "_").stream().filter(e -> e.kind().equals("player")).count() == 1,
                "literal underscore");
        check(search(c, id, "bot_").isEmpty(), "bot excluded");
        var daily = search(c, id, "系统").stream().filter(e -> e.kind().equals("task")).toList();
        check(
                daily.size() == 6
                        && daily.stream().allMatch(e -> e.command().startsWith("task detail -")),
                "system offers");
        check(search(c, id, "胡萝卜").stream().allMatch(e -> e.name().contains("胡萝卜")), "task filter");
        var goods = search(c, id, "%");
        check(goods.size() == 1 && goods.getFirst().kind().equals("shop"), "escaped wildcard");
        var e = goods.getFirst();
        check(update(c, id, e, true).equals("已收藏"), "save");
        check(update(c, id, e, true).equals("已收藏") && saved(c, id).size() == 1, "idempotent");
        sql(c, "UPDATE shop_offer SET listed=FALSE");
        check(!saved(c, id).getFirst().available() && search(c, id, "%").isEmpty(), "unlisted");
        check(!update(c, id, e, true).equals("已收藏"), "stale target");
        check(customize(c, id, "amethyst") && !customize(c, id, "admin"), "palette allowlist");
        tx(c, id, "CHECK_IN", 100, 100, "test");
        sql(
                c,
                "INSERT INTO contribution_transaction_archive SELECT * FROM"
                        + " contribution_transaction");
        sql(c, "DELETE FROM contribution_transaction");
        tx(c, id, "TASK_REWARD", 10, 0, "test");
        tx(c, id, "TASK_POST", -15, 0, "test");
        tx(c, id, "AUCTION_BID", -20, 0, "test");
        tx(c, id, "AUCTION_REFUND", 20, 0, "test");
        tx(c, id, "SHOP_BUY", -5, 0, "contribution:shop");
        tx(c, id, "SPEND", -7, 0, "contribution:stock");
        var report = EconomyReport.collect(c, Instant.now());
        String overview = report.overview().toString();
        check(
                overview.contains("中位数 65.0")
                        && overview.contains("发放 100  ·  回收 5")
                        && overview.contains("托管 35  ·  退款 20  ·  委托到账 10")
                        && overview.contains("股票净现金流 -7"),
                overview);
        check(report.dayLines().size() == 30 && report.distribution().size() == 30, "period");
        verifyEconomy(c, id);
        return e;
    }

    private static void verifyEconomy(Connection c, UUID id) throws SQLException {
        var time = LocalDateTime.of(2032, 4, 30, 0, 0);
        sql(c, "UPDATE contribution_account SET created_at=?", time.minusDays(31));
        tx(c, id, "TASK_FEE", -2, 0, "contribution:task");
        tx(c, id, "TASK_REWARD", 10, 10, "contribution:task");
        tx(c, id, "TASK_REFUND", 3, 0, "contribution:task");
        tx(c, id, "EVENT_CHECK_IN", 8, 8, "contribution:event/festival");
        tx(c, id, "DEVELOP", 2, 2, "contribution:development");
        tx(c, id, "LOTTERY_DRAW", -3, 0, "contribution:lottery");
        tx(c, id, "ADMIN", 4, 0, "contribution:admin_command");
        tx(c, id, "REFUND", 2, 0, "contribution:stock");
        tx(c, id, "STOCK", 1, 0, "contribution:stock");
        sql(c, "UPDATE contribution_transaction SET created_at=?", time.minusSeconds(1));
        sql(c, "UPDATE contribution_transaction_archive SET created_at=?", time.minusDays(29));
        sql(
                c,
                "INSERT INTO contribution_transaction_archive SELECT * FROM"
                        + " contribution_transaction WHERE type='TASK_REWARD'");
        tx(c, id, "EXTERNAL", 13, 13, "test");
        sql(
                c,
                "UPDATE contribution_transaction SET created_at=? WHERE type='EXTERNAL'",
                time.minusDays(29).minusSeconds(1));
        UUID leader = UUID.randomUUID();
        UUID receipt =
                UUID.nameUUIDFromBytes(
                        ("contribution:auction:" + leader + ":unlock")
                                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        // This lot closed several periods late. A scheduled close would be outside the window.
        sql(
                c,
                "INSERT INTO"
                    + " auction_lot(lot_id,period_no,cosmetic_key,item_name,start_price,price,leader_uuid,leader_name,leader_request,phase)"
                    + " VALUES(9,1,'skin/auction','test',1,35,?,'Foo_bar',?,'WON')",
                id,
                leader);
        sql(
                c,
                "INSERT INTO player_cosmetic(player_uuid,cosmetic_key,receipt_id,unlocked_at)"
                        + " VALUES(?,'skin/auction',?,?)",
                id,
                receipt,
                time);
        sql(
                c,
                "UPDATE contribution_account SET created_at=? WHERE player_uuid=?",
                time.minusHours(4),
                id);
        UUID purchase = UUID.randomUUID();
        sql(
                c,
                "INSERT INTO"
                    + " shop_order(order_id,player_uuid,offer_id,quantity,total_price,delivery_id,created_at)"
                    + " VALUES(?,?,'7',1,35,?,?)",
                UUID.randomUUID(),
                id,
                purchase,
                time.minusMinutes(150));
        sql(
                c,
                "INSERT INTO player_cosmetic(player_uuid,cosmetic_key,receipt_id,unlocked_at)"
                        + " VALUES(?,'skin/mine',?,?)",
                id,
                purchase,
                time.minusMinutes(150));
        sql(
                c,
                "INSERT INTO"
                    + " shop_order(order_id,player_uuid,offer_id,quantity,total_price,delivery_id,created_at)"
                    + " VALUES(?,?,'2',2,10,?,?)",
                UUID.randomUUID(),
                id,
                UUID.randomUUID(),
                time.minusHours(3));
        for (int stock : new int[] {81, 82}) {
            sql(
                    c,
                    "INSERT INTO"
                        + " stock_listing(stock_id,item_id,item_name,industry_id,listed_day,initial_price,price,high_price,low_price,wave_base,ou_noise,status,last_price_day)"
                        + " VALUES(?,'stone','sample','production',1,100,120,120,100,1,0,'ACTIVE',1)",
                    stock);
            sql(
                    c,
                    "INSERT INTO stock_company(stock_id,company_key,fair,business)"
                            + " VALUES(?,?,100,'test')",
                    stock,
                    stock == 81 ? "standard" : "p-test");
        }
        trade(c, id, 81, "BUY", 2, 200, 2, -202);
        trade(c, id, 81, "SELL", 1, 120, 1, 119);
        trade(c, id, 82, "BUY", 1, 100, 1, -101);
        trade(c, id, 82, "EXIT", 1, 91, 1, 90);
        sql(
                c,
                "INSERT INTO"
                    + " stock_position(player_uuid,stock_id,quantity,bought_day,bought_quantity)"
                    + " VALUES(?,81,1,1,1)",
                id);
        sql(
                c,
                "INSERT INTO market_payout(stock_id,week_end,budget,distributed)"
                        + " VALUES(81,168,8,7)");
        sql(
                c,
                "INSERT INTO stock_refund(player_uuid,stock_id,amount,claimed)"
                        + " VALUES(?,81,3,1),(?,82,4,1)",
                id,
                id);
        var result = EconomyReport.collect(c, time.toInstant(ZoneOffset.UTC));
        String overview = result.overview().toString();
        check(
                overview.contains("发放 124  ·  回收 45")
                        && overview.contains("含拍卖成交 35")
                        && overview.contains("委托发布费 2")
                        && overview.contains("托管 35  ·  退款 23  ·  委托到账 10")
                        && overview.contains("股票净现金流 -4"),
                overview);
        check(
                result.dayLines().getFirst().startsWith("04-30  发 0  收 35")
                        && result.dayLines().getLast().contains("发 100"),
                "UTC boundaries and actual settlement");
        check(
                result.sales().getFirst().contains("1.50 小时")
                        && result.sales().getFirst().contains("1 人")
                        && result.sales().get(1).contains("#2  ·  2 份"),
                result.sales().toString());
        check(
                overview.contains("累计净收益 33 点  ·  10.9%")
                        && overview.contains("含费买入 303")
                        && overview.contains("费用 5")
                        && overview.contains("待领权益 5"),
                overview);
    }

    private static void trade(
            Connection c,
            UUID player,
            int stock,
            String side,
            int qty,
            int gross,
            int fee,
            int delta)
            throws SQLException {
        sql(
                c,
                "INSERT INTO"
                    + " stock_trade(trade_id,idempotency_id,request_hash,player_uuid,stock_id,game_day,side,quantity,price,gross,fee,account_delta,created_at)"
                    + " VALUES(?,?,?,?,?,1,?,?,?,?,?,?,CURRENT_TIMESTAMP)",
                UUID.randomUUID(),
                UUID.randomUUID(),
                new byte[32],
                player,
                stock,
                side,
                qty,
                gross / qty,
                gross,
                fee,
                delta);
    }

    public static void main(String[] args) throws Exception {
        var config = new ServerConfig();
        config.database.mode = "embedded";
        config.databaseThreads = 3;
        var file = Files.createTempDirectory(Path.of("build"), "hub-").resolve("db");
        var id = UUID.randomUUID();
        Entry e;
        try (var db = new DatabaseService(config, file)) {
            check(db.start().join() == DatabaseState.AVAILABLE, "start");
            e = db.transaction(c -> fixture(c, id)).join();
        }
        try (var db = new DatabaseService(config, file)) {
            check(db.start().join() == DatabaseState.AVAILABLE, "restart");
            var a = new HubService(db);
            var b = new HubService(db);
            check(a.focus(id, false).join().theme().equals("amethyst"), "theme restored");
            check(a.saved(id).join().size() == 1, "saved across restart");
            b.update(id, e, false).join();
            check(a.saved(id).join().isEmpty(), "remove unavailable");
            var x = a.update(id, FEATURES.getFirst(), true);
            var y = b.update(id, FEATURES.getFirst(), true);
            x.join();
            y.join();
            check(b.saved(id).join().size() == 1, "two writers");
            for (var f : FEATURES) b.update(id, f, true).join();
            check(a.saved(id).join().size() == LIMIT, "capacity");
        }
    }
}
