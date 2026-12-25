package cn.contribution.ui;

import cn.contribution.runtime.ContributionRuntime;
import cn.contribution.stock.StockService;
import cn.contribution.stock.StockUiNetwork;
import cn.contribution.stock.StockView;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.server.dialog.ActionButton;
import net.minecraft.server.dialog.Dialog;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/** Server-side vanilla stock navigation. Views are scoped to one player and one page revision. */
public final class StockDialogs {
    private static final Map<UUID, StockDialogSession> SESSIONS = new ConcurrentHashMap<>();

    private StockDialogs() {}

    public static void forget(UUID id) {
        SESSIONS.remove(id);
    }

    public static void clear() {
        SESSIONS.clear();
    }

    public static boolean active(UUID id) {
        return version(id) != 0;
    }

    public static long version(UUID id) {
        var s = SESSIONS.get(id);
        return s == null || s.clientBrief ? 0 : s.version;
    }

    private static StockDialogSession start(CommandSourceStack source) {
        if (source.getPlayer() == null) {
            source.sendFailure(Component.literal("请在游戏内打开股市"));
            return null;
        }
        var s = new StockDialogSession();
        SESSIONS.put(source.getPlayer().getUUID(), s);
        return s;
    }

    public static void market(CommandSourceStack source, int page, String sort, String filter) {
        var s = start(source);
        if (s == null) return;
        s.search(filter);
        s.page = page;
        s.sort = sort;
        home(source, s, true);
    }

    public static void portfolio(CommandSourceStack source) {
        var s = start(source);
        if (s == null) return;
        s.holdings = true;
        home(source, s, true);
    }

    public static void detail(CommandSourceStack source, String symbol, int days) {
        var s = start(source);
        if (s == null) return;
        s.range = days;
        quote(source, s, symbol, days, "quote");
    }

    public static void sectors(CommandSourceStack source) {
        var s = start(source);
        if (s == null) return;
        s.clientBrief = StockUiNetwork.clientUi(source.getPlayer());
        var service = service(source, s);
        if (service != null)
            query(
                    source,
                    s,
                    service.market(source.getPlayer().getUUID()),
                    market -> show(source, UiPage.SECTORS, sectorDialog(market, s.clientBrief)));
    }

    static Dialog sectorDialog(StockView.Market market, boolean clientUi) {
        var back =
                StockDialogSession.command(
                        DialogStyle.action("返回市场"), clientUi ? "stock" : "stock browse name all");
        return ContributionDialogs.cancelTo(
                ContributionDialogs.create(
                        "公司与行业简报",
                        StockBriefing.sectors(market),
                        List.of(),
                        List.of(
                                StockDialogSession.command(
                                        DialogStyle.action("刷新简报"), "stock sectors"))),
                back);
    }

    /**
     * Public command dispatch owns rate limiting. Unknown, stale and cross-page actions never load
     * data.
     */
    public static int ui(CommandSourceStack source, String raw) {
        var player = source.getPlayer();
        var s = player == null ? null : SESSIONS.get(player.getUUID());
        var request = s == null ? null : s.parse(raw);
        if (request == null) {
            source.sendFailure(Component.literal("股票页面已更新或操作无效，请用 /stock 重新打开"));
            return 0;
        }
        s.advance();
        String arg = request.argument();
        switch (request.verb()) {
            case "find", "clear" -> {
                s.search(arg);
                home(source, s, false);
            }
            case "sorts" -> show(source, UiPage.SORT, StockDialogLists.sort(s));
            case "sort" -> {
                s.sort = arg;
                s.page = 0;
                home(source, s, false);
            }
            case "page" -> {
                if (s.holdings) s.portfolioPage = Integer.parseInt(arg);
                else s.page = Integer.parseInt(arg);
                home(source, s, false);
            }
            case "market", "holdings" -> {
                s.holdings = request.verb().equals("holdings");
                home(source, s, false);
            }
            case "home", "reload" -> home(source, s, request.verb().equals("reload"));
            case "detail" -> {
                s.quantity = 1;
                s.range = 360;
                quote(source, s, arg, s.range, "quote");
            }
            case "quote" -> quote(source, s, stockId(s), s.range, "quote");
            case "chart" -> {
                s.range = Integer.parseInt(arg);
                if (s.detail.requestedDays() == s.range)
                    show(source, UiPage.CHART, StockDialogOrders.chart(s));
                else quote(source, s, stockId(s), s.range, "chart");
            }
            case "metrics" -> show(source, UiPage.METRICS, StockDialogOrders.metrics(s));
            case "rules" -> rules(source, s);
            case "sectors" -> {
                var service = service(source, s);
                if (service != null)
                    query(
                            source,
                            s,
                            service.market(player.getUUID()),
                            market ->
                                    show(
                                            source,
                                            UiPage.SECTORS,
                                            ContributionDialogs.cancelTo(
                                                    ContributionDialogs.create(
                                                            "公司与行业简报",
                                                            StockBriefing.sectors(market),
                                                            List.of(),
                                                            List.of(s.button("刷新简报", "sectors"))),
                                                    back(s))));
            }
            case "return" -> show(source, UiPage.DETAIL, StockDialogOrders.detail(s, ""));
            case "buy", "sell", "maxbuy", "maxsell" -> {
                boolean buy = request.verb().endsWith("buy");
                int quantity =
                        request.verb().startsWith("max")
                                ? (buy ? s.detail.order().maxBuy() : s.detail.order().maxSell())
                                : StockDialogSession.shares(arg);
                if (quantity == 0) {
                    show(source, UiPage.DETAIL, StockDialogOrders.detail(s, "股数应为 1—10000 的整数"));
                    return 0;
                }
                s.quantity = quantity;
                quote(source, s, stockId(s), 7, buy ? "buy" : "sell");
            }
            default -> {
                return 0;
            }
        }
        return 1;
    }

    private static String stockId(StockDialogSession s) {
        return Long.toString(s.detail.listing().id());
    }

    private static void home(CommandSourceStack source, StockDialogSession s, boolean refresh) {
        s.detail = null;
        if (!refresh && s.dashboard != null) {
            show(
                    source,
                    s.holdings ? UiPage.PORTFOLIO : UiPage.MARKET,
                    s.holdings ? StockDialogLists.holdings(s) : StockDialogLists.market(s));
            return;
        }
        var service = service(source, s);
        if (service != null)
            query(
                    source,
                    s,
                    service.dashboard(source.getPlayer().getUUID()),
                    dashboard -> {
                        s.dashboard = dashboard;
                        show(
                                source,
                                s.holdings ? UiPage.PORTFOLIO : UiPage.MARKET,
                                s.holdings
                                        ? StockDialogLists.holdings(s)
                                        : StockDialogLists.market(s));
                    });
    }

    private static void quote(
            CommandSourceStack source,
            StockDialogSession s,
            String symbol,
            int days,
            String action) {
        var service = service(source, s);
        if (service == null) return;
        query(
                source,
                s,
                service.detail(source.getPlayer().getUUID(), symbol, days),
                detail -> {
                    if (detail == null) {
                        s.dashboard = null;
                        message(source, s, "未找到这支股票，请刷新市场");
                        return;
                    }
                    var old = s.detail;
                    s.detail = detail;
                    boolean changed =
                            old != null
                                    && (old.listing().price() != detail.listing().price()
                                            || !java.util.Objects.equals(
                                                    old.listing().report(),
                                                    detail.listing().report())
                                            || old.order() != null
                                                    && detail.order() != null
                                                    && old.order().day() != detail.order().day());
                    var cached =
                            s.dashboard == null
                                    ? null
                                    : s.dashboard.orders().get(detail.listing().id());
                    if (changed || cached != null && !cached.equals(detail.order()))
                        s.dashboard = null;
                    show(
                            source,
                            switch (action) {
                                case "chart" -> UiPage.CHART;
                                case "buy", "sell" ->
                                        detail.order() != null
                                                        && s.quantity > 0
                                                        && s.quantity
                                                                <= (action.equals("buy")
                                                                        ? detail.order().maxBuy()
                                                                        : detail.order().maxSell())
                                                ? UiPage.REVIEW
                                                : UiPage.DETAIL;
                                default -> UiPage.DETAIL;
                            },
                            switch (action) {
                                case "chart" -> StockDialogOrders.chart(s);
                                case "buy", "sell" ->
                                        StockDialogOrders.review(s, action.equals("buy"), changed);
                                default -> StockDialogOrders.detail(s, "");
                            });
                });
    }

    public static void receipt(CommandSourceStack source, String message, boolean success) {
        if (source.getPlayer() == null) return;
        var s = SESSIONS.get(source.getPlayer().getUUID());
        if (s == null || s.clientBrief) return;
        s.advance();
        s.dashboard = null;
        if (success) s.quantity = 1;
        List<ActionButton> buttons = new ArrayList<>();
        if (s.detail != null) buttons.add(s.button("重新查看该股", "quote"));
        buttons.add(s.button(s.holdings ? "返回市场" : "查看持仓", s.holdings ? "market" : "holdings"));
        show(
                source,
                UiPage.RECEIPT,
                ContributionDialogs.cancelTo(
                        ContributionDialogs.create(
                                "stock",
                                success ? "成交回执" : "未成交",
                                List.of(message),
                                List.of(),
                                buttons,
                                2),
                        s.button(s.parent(), "home")));
    }

    private static ActionButton back(StockDialogSession s) {
        return s.detail == null ? s.button(s.parent(), "home") : s.button("返回详情", "return");
    }

    private static void rules(CommandSourceStack source, StockDialogSession s) {
        if (s.dashboard == null) {
            var service = service(source, s);
            if (service != null)
                query(
                        source,
                        s,
                        service.dashboard(source.getPlayer().getUUID()),
                        data -> {
                            s.dashboard = data;
                            show(source, UiPage.RULES, rulesDialog(s));
                        });
        } else show(source, UiPage.RULES, rulesDialog(s));
    }

    static Dialog rulesDialog(StockDialogSession s) {
        boolean company =
                s.detail != null
                        ? s.detail.listing().report() != null
                        : s.dashboard != null
                                && StockBriefing.companyHour(s.dashboard.market()) >= 0;
        var lines = new ArrayList<String>();
        if (s.dashboard != null) {
            lines.addAll(StockBriefing.announcements(s.dashboard.news()));
            String support =
                    s.dashboard.market().sectors().entrySet().stream()
                            .filter(e -> e.getValue().cold())
                            .map(Map.Entry::getKey)
                            .sorted()
                            .collect(java.util.stream.Collectors.joining("、"));
            lines.add("活跃日扶持 " + (support.isBlank() ? "暂无" : support));
        }
        lines.addAll(StockBriefing.rules(company));
        return ContributionDialogs.cancelTo(
                ContributionDialogs.create(
                        "市场公告与交易规则", lines, List.of(), List.of(s.button("公司与行业简报", "sectors"))),
                back(s));
    }

    private static StockService service(CommandSourceStack source, StockDialogSession s) {
        var service = ContributionRuntime.stocks();
        if (service == null) message(source, s, "股票数据服务尚未启动");
        return service;
    }

    private static void message(CommandSourceStack source, StockDialogSession s, String text) {
        show(
                source,
                UiPage.STOCK_MESSAGE,
                ContributionDialogs.create(
                        "股票", List.of(text), List.of(), List.of(s.button(s.parent(), "reload"))));
    }

    private static void show(CommandSourceStack source, UiPage page, Dialog dialog) {
        var player = source.getPlayer();
        player.openDialog(
                Holder.direct(
                        StockUiNetwork.clientUi(player) ? dialog : DialogStyle.nativeView(dialog)));
        page.sent(source.getPlayer().getUUID(), false);
    }

    private static <T> void query(
            CommandSourceStack source,
            StockDialogSession s,
            CompletableFuture<T> task,
            Consumer<T> done) {
        long version = s.version;
        var player = source.getPlayer();
        task.whenComplete(
                (value, error) ->
                        source.getServer()
                                .execute(
                                        () -> {
                                            if (player.hasDisconnected()
                                                    || SESSIONS.get(player.getUUID()) != s
                                                    || version != s.version) return;
                                            if (error != null)
                                                message(source, s, "股票数据暂时不可用，请稍后重试");
                                            else done.accept(value);
                                        }));
    }
}
