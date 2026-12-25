package cn.contribution.client;

import cn.contribution.ui.ContributionUiNetwork.Action;

import java.util.List;

/** The same logical bounds drive home rendering, keyboard focus and click targets. */
record AccountLayout(int x, int y, int width, int height, int rail, int gap) {
    /**
     * Optional enhancement of the existing text payload. Unknown formats keep their original note.
     */
    record CheckIn(String label, int elapsed, int goal) {
        private static final java.util.regex.Pattern ONLINE =
                java.util.regex.Pattern.compile("^今日在线 ([0-9]{1,9})/([0-9]{1,9}) 秒，(尚未签到|已签到)");
        private static final java.util.regex.Pattern NEW =
                java.util.regex.Pattern.compile("^今日尚未累计在线；满 ([0-9]{1,9}) 秒自动签到");

        static CheckIn from(String note) {
            var online = ONLINE.matcher(note);
            if (online.find()) {
                int elapsed = Integer.parseInt(online.group(1)),
                        goal = Integer.parseInt(online.group(2));
                return new CheckIn(
                        "今日在线  "
                                + elapsed
                                + " / "
                                + goal
                                + " 秒   ·   "
                                + (online.group(3).equals("已签到") ? "已签到" : "达标后自动签到"),
                        elapsed,
                        goal);
            }
            var fresh = NEW.matcher(note);
            if (fresh.find())
                return new CheckIn(
                        "今日在线  0 / " + fresh.group(1) + " 秒   ·   达标后自动签到",
                        0,
                        Integer.parseInt(fresh.group(1)));
            return null;
        }

        int filled(int width) {
            return goal <= 0 ? 0 : (int) Math.min(width, (long) elapsed * width / goal);
        }
    }

    record Box(int x, int y, int width, int height) {
        int right() {
            return x + width;
        }

        int bottom() {
            return y + height;
        }
    }

    static AccountLayout fit(int width, int height) {
        int w = Math.min(580, width - 24);
        int h = Math.min(286, height - 49);
        int rail = Math.max(104, w * 31 / 100);
        return new AccountLayout(
                (width - w) / 2, 27 + (height - 27 - h) / 2, w, h, rail, w < 385 ? 8 : 14);
    }

    int right() {
        return x + width;
    }

    int mainX() {
        return x + rail + gap;
    }

    int mainWidth() {
        return right() - mainX();
    }

    int pad() {
        return rail < 135 ? 6 : 10;
    }

    int sectionTop(int section) {
        int gapY = height < 235 ? 6 : 11;
        return y + section * (height + gapY) / 3;
    }

    Box tile(int section, int index) {
        if (section == 0) {
            int row = height / 9;
            return new Box(x + 4, y + height - 5 - (4 - index) * (row + 2), rail - 8, row);
        }
        int group = section - 1;
        int columns = section == 3 ? 3 : 2;
        int space = mainWidth() < 230 ? 4 : 8;
        int a = mainX() + index * (mainWidth() + space) / columns;
        int b = mainX() + (index + 1) * (mainWidth() + space) / columns - space;
        int top = sectionTop(group) + (height < 235 ? 14 : 19);
        int end = section == 3 ? y + height : sectionTop(group + 1) - (height < 235 ? 6 : 11);
        return new Box(a, top, b - a, end - top);
    }

    static int section(String destination) {
        return switch (destination) {
            case "account", "history", "activity", "honors" -> 0;
            case "checkin", "tasks" -> 1;
            case "shop", "stock" -> 2;
            case "community", "industries", "leaderboards" -> 3;
            case "admin" -> 4;
            default -> -1;
        };
    }

    /** Fixed table row rhythm with no hidden partial row at the bottom. */
    static int rowHeight(String view, int viewport) {
        return switch (view) {
            case "ranking" -> Math.clamp(viewport / 10, 17, 30);
            case "industries", "leaderboard_industries", "activity_raw" ->
                    Math.clamp(viewport / 9, 17, 30);
            case "history", "activity" -> Math.clamp(viewport / 11, 17, 22);
            case "checkin" -> 27;
            default -> Math.clamp(viewport / 8, 20, 28);
        };
    }

    static String summary(String view, String note) {
        return switch (view) {
            case "profile" -> "";
            case "history" -> note.replace(" · 每条流水一行", "");
            case "ranking" -> note.replace(" · 同值按UUID稳定排序", "");
            default -> note;
        };
    }

    /**
     * A refresh identifies the actual cursor, filters and metric. Matching view names alone don't.
     */
    static boolean samePage(List<Action> before, List<Action> after) {
        for (var a : before)
            if (a.label().equals("刷新") && !a.command().isBlank()) return after.contains(a);
        return false;
    }

    static boolean selected(String command, String refresh) {
        if (refresh.startsWith("contribution ui ranking ")) {
            String metric = refresh.split(" ", 5)[3];
            if (command.equals("contribution ui leaderboard_industries"))
                return !metric.equals("balance")
                        && !metric.equals("income")
                        && !metric.equals("development");
            return command.equals("contribution ui ranking " + metric + " 0");
        }
        if (refresh.startsWith("contribution ui history ")) {
            String[] parts = refresh.strip().split(" ", 6);
            return parts.length >= 5
                    && command.equals(
                            "contribution ui history "
                                    + parts[3]
                                    + " -"
                                    + (parts.length > 5 ? " " + parts[5] : ""));
        }
        return false;
    }

    static int[] columns(String view, int pixels) {
        int[] widths =
                switch (view) {
                    case "activity" -> new int[] {20, 80};
                    case "activity_raw" -> new int[] {50, 50};
                    case "ranking" -> new int[] {17, 47, 36};
                    case "history" ->
                            pixels < 370
                                    ? new int[] {24, 16, 13, 15, 14, 18}
                                    : new int[] {15, 18, 12, 14, 13, 28};
                    case "industries" -> new int[] {19, 18, 22, 18, 23};
                    case "admin", "accounts" ->
                            pixels < 370 ? new int[] {44, 37, 19} : new int[] {30, 25, 45};
                    case "checkin" -> new int[] {26, 42, 32};
                    default -> new int[] {100};
                };
        int used = 0;
        for (int i = 0; i < widths.length - 1; i++) {
            widths[i] = pixels * widths[i] / 100;
            used += widths[i];
        }
        widths[widths.length - 1] = pixels - used;
        return widths;
    }

    static boolean numeric(String view, int column) {
        return switch (view) {
            case "activity_raw" -> column == 1;
            case "ranking" -> column == 2;
            case "history" -> column == 2 || column == 3;
            case "industries" -> column != 0;
            case "admin", "accounts" -> column == 1;
            default -> false;
        };
    }

    static java.util.List<String> receiptRow(java.util.List<String> row) {
        if (row.size() != 1) return row;
        String line = row.getFirst();
        int gap = line.indexOf("  ");
        return gap <= 0
                ? row
                : java.util.List.of(line.substring(0, gap), line.substring(gap).strip());
    }

    static java.util.List<Integer> sorted(
            String view, java.util.List<java.util.List<String>> rows, int col, boolean descending) {
        var indices = new java.util.ArrayList<Integer>(rows.size());
        for (int i = 0; i < rows.size(); i++) indices.add(i);
        if (col < 0) return indices;
        java.util.Comparator<Integer> byColumn =
                (a, b) -> {
                    var x = rows.get(a);
                    var y = rows.get(b);
                    if (col >= x.size() || col >= y.size())
                        return Integer.compare(x.size(), y.size());
                    String u = x.get(col), v = y.get(col);
                    if (numeric(view, col)) {
                        var left = number(u);
                        var right = number(v);
                        if (left != null || right != null)
                            return left == null
                                    ? 1
                                    : right == null ? -1 : Long.compare(left, right);
                    }
                    return u.compareToIgnoreCase(v);
                };
        indices.sort(descending ? byColumn.reversed() : byColumn);
        return indices;
    }

    private static Long number(String value) {
        try {
            return Long.parseLong(value.replace(",", "").strip());
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    static String grouped(String raw) {
        if (raw.length() < 4 || raw.indexOf(',') >= 0) return raw;
        try {
            return String.format(java.util.Locale.ROOT, "%,d", Long.parseLong(raw));
        } catch (NumberFormatException ignored) {
            return raw;
        }
    }

    static String format(String view, int column, String raw) {
        if (numeric(view, column)) return grouped(raw);
        if (!view.equals("history") || column != 4) return raw;
        return switch (raw) {
            case "ADMIN" -> "调账";
            case "CHECK_IN" -> "签到";
            case "EVENT_CHECK_IN" -> "活动签到";
            case "DEVELOP" -> "行为奖励";
            case "SHOP_BUY" -> "购物";
            case "AUCTION_BID" -> "竞拍";
            case "AUCTION_REFUND" -> "竞拍退款";
            case "LOTTERY_DRAW" -> "抽奖";
            case "TASK_POST" -> "任务托管";
            case "TASK_FEE" -> "手续费";
            case "TASK_REWARD" -> "任务奖励";
            case "TASK_REFUND" -> "任务退款";
            case "SPEND" -> "消费";
            case "STOCK" -> "股票收入";
            case "BONUS" -> "额外收益";
            case "EXTERNAL" -> "外部调用";
            case "REFUND" -> "退款";
            case "TAX" -> "税费";
            case "STOCK_BUY" -> "股票买入";
            case "STOCK_SELL" -> "股票卖出";
            default -> raw;
        };
    }
}
