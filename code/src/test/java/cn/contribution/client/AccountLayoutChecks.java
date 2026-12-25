package cn.contribution.client;

import cn.contribution.ui.ContributionUiNetwork.Action;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** No game boot required. Exercise logical GUI coordinates including the smallest GUI scale. */
public final class AccountLayoutChecks {
    private AccountLayoutChecks() {}

    public static void main(String[] args) {
        run();
    }

    public static void run() {
        checkFooters();
        for (int width : new int[] {320, 321, 400, 408, 409, 453, 454, 480, 520, 604, 640, 1280})
            for (int height : new int[] {240, 241, 270, 283, 284, 300, 334, 338, 720})
                checkHome(width, height);
        for (String view :
                List.of(
                        "ranking",
                        "history",
                        "industries",
                        "admin",
                        "checkin",
                        "activity",
                        "activity_raw")) {
            for (int n : new int[] {245, 278, 369, 370, 555, 600}) {
                int[] widths = AccountLayout.columns(view, n);
                if (Arrays.stream(widths).sum() != n || Arrays.stream(widths).min().orElse(0) < 30)
                    throw new AssertionError(
                            "Account table column bounds " + view + " " + Arrays.toString(widths));
            }
            for (int viewport : new int[] {111, 136, 209, 265, 634}) {
                int row = AccountLayout.rowHeight(view, viewport);
                if (row < 17 || row > 30 || viewport / row < 4)
                    throw new AssertionError("Account row outside useful range " + view);
            }
        }
        String all = "contribution ui history self -";
        String sell = " type=STOCK source=contribution:stock";
        String page = "contribution ui history self 250";
        if (!AccountLayout.selected(all, page + " ")
                || AccountLayout.selected(all, page + sell)
                || !AccountLayout.selected(all + sell, page + sell)
                || AccountLayout.selected(all, page + " type=DEVELOP"))
            throw new AssertionError("Cursor must preserve the highlighted ledger filter");
        if (!AccountLayout.selected(
                        "contribution ui ranking balance 0", "contribution ui ranking balance 2")
                || !AccountLayout.selected(
                        "contribution ui leaderboard_industries",
                        "contribution ui ranking custom 0")
                || AccountLayout.selected(
                        "contribution ui leaderboard_industries",
                        "contribution ui ranking income 1"))
            throw new AssertionError("Current ranking tab disagrees with server metric");
        if (!AccountLayout.format("history", 4, "TASK_REWARD").equals("任务奖励")
                || !AccountLayout.format("history", 4, "FUTURE_TYPE").equals("FUTURE_TYPE")
                || !AccountLayout.format("history", 1, "ADMIN").equals("ADMIN"))
            throw new AssertionError("Only localize known ledger types in the type column");
        if (AccountLayout.CheckIn.from("今日在线 120/480 秒，尚未签到 · 领取活动").filled(300) != 75
                || AccountLayout.CheckIn.from("今日在线 920/480 秒，已签到").filled(300) != 300
                || AccountLayout.CheckIn.from("今日尚未累计在线；满 480 秒自动签到").filled(300) != 0
                || AccountLayout.CheckIn.from("本日数据尚不可用") != null)
            throw new AssertionError(
                    "Check-in progress must honor configured thresholds and preserve unknown"
                            + " messages");
    }

    private static void checkFooters() {
        var refresh = new Action("刷新", "contribution ui history self -");
        var later = new Action("刷新", "contribution ui history self 250");
        var prev = new Action("上一页", "contribution ui previous");
        var next = new Action("下一页", "contribution ui history self 250");
        var first = new Action("第一页", "contribution ui history self -");
        var tool = new Action("查看流水", "contribution ui history self");
        var ledger = List.of(refresh, new Action("上一页", ""), next);
        var end = List.of(later, prev, new Action("下一页", ""), first);
        if (!AccountLayout.samePage(ledger, List.of(refresh, next))
                || AccountLayout.samePage(ledger, end)
                || AccountLayout.samePage(
                        ledger,
                        List.of(new Action("刷新", "contribution ui history self - type=DEVELOP"))))
            throw new AssertionError("Preserve scroll only on same-cursor refresh");
        for (int width : new int[] {320, 321, 360, 420, 505, 506, 607, 640, 854, 1280}) {
            int left = Math.max(12, (width - 608) / 2), right = width - left;
            for (int height : new int[] {240, 338, 720}) {
                for (String view :
                        List.of(
                                "profile",
                                "activity",
                                "industries",
                                "ranking",
                                "checkin",
                                "history",
                                "admin")) {
                    var controls =
                            switch (view) {
                                case "profile" -> List.of(tool, refresh);
                                case "activity" ->
                                        List.of(refresh, new Action("行业原始分", "raw"), tool);
                                case "history" -> ledger;
                                case "ranking" -> List.of(prev, refresh, next);
                                case "admin" ->
                                        List.of(tool, new Action("经济看板", "admin"), prev, next);
                                default -> List.of(refresh);
                            };
                    var footer = AccountFooter.layout(view, controls, left, right, height);
                    int last = left;
                    for (var slot : footer.slots()) {
                        int expected =
                                switch (slot.action().label()) {
                                    case "刷新" -> left;
                                    case "第一页" -> right - 164;
                                    case "上一页" -> right - 108;
                                    case "下一页" -> right - 52;
                                    default -> slot.x();
                                };
                        if (slot.x() != expected
                                || slot.y() != height - 29
                                || slot.x() < last
                                || slot.x() + slot.width() > right
                                || (slot.x() < footer.rangeX() + footer.rangeWidth()
                                        && slot.x() + slot.width() > footer.rangeX()
                                        && footer.rangeWidth() > 0))
                            throw new AssertionError("Unstable or overlapping controls " + footer);
                        last = slot.x() + slot.width() + 4;
                    }
                    if (view.equals("history")) {
                        var finalPage = AccountFooter.layout(view, end, left, right, height);
                        if (footer.slots().size() != 4
                                || !footer.slots().get(1).action().command().isEmpty()
                                || !finalPage.slots().getLast().action().command().isEmpty())
                            throw new AssertionError("Missing disabled boundary");
                        for (int i = 0; i < 4; i++) {
                            var a = footer.slots().get(i);
                            var b = finalPage.slots().get(i);
                            if (a.x() != b.x()
                                    || a.y() != b.y()
                                    || !a.action().label().equals(b.action().label()))
                                throw new AssertionError("Ledger button moved " + b);
                        }
                    }
                }
            }
        }
    }

    private static void checkHome(int width, int height) {
        AccountLayout layout = AccountLayout.fit(width, height);
        if (layout.x() < 12
                || layout.y() < 35
                || layout.right() > width - 12
                || layout.y() + layout.height() > height - 8)
            throw new AssertionError("Home content clipped by navigation or screen " + layout);
        int[] counts = new int[4];
        var tiles = new ArrayList<AccountLayout.Box>();
        for (String key :
                List.of(
                        "account",
                        "history",
                        "activity",
                        "tasks",
                        "shop",
                        "stock",
                        "checkin",
                        "honors",
                        "community",
                        "industries",
                        "leaderboards")) {
            int group = AccountLayout.section(key);
            var box = layout.tile(group, counts[group]++);
            if (box.x() < layout.x()
                    || box.y() < layout.y()
                    || box.right() > layout.right()
                    || box.bottom() > layout.y() + layout.height()
                    || box.width() < 57
                    || box.height() < (group == 0 ? 20 : 38))
                throw new AssertionError("Invalid home destination " + key + " " + box);
            for (var earlier : tiles) {
                if (earlier.right() > box.x()
                        && earlier.x() < box.right()
                        && earlier.bottom() > box.y()
                        && earlier.y() < box.bottom())
                    throw new AssertionError(
                            "Overlapping home destinations " + earlier + " " + box);
            }
            tiles.add(box);
        }
        int[] compact = AccountLayout.columns("admin", 245);
        if (compact[0] < 104 || compact[1] < 86)
            throw new AssertionError("Compact accounts must reserve name and amount before UUID");
        if (!Arrays.equals(counts, new int[] {4, 2, 2, 3}) || AccountLayout.section("admin") != 4)
            throw new AssertionError("Unexpected entry grouping");
    }
}
