package cn.contribution.hub;

import static cn.contribution.hub.HubService.*;

import static net.minecraft.commands.Commands.*;

import cn.contribution.command.RequestLimiter;
import cn.contribution.runtime.ContributionRuntime;
import cn.contribution.ui.*;

import com.google.gson.JsonPrimitive;
import com.mojang.brigadier.arguments.*;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.serialization.JsonOps;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.*;
import net.minecraft.server.dialog.*;
import net.minecraft.server.dialog.action.*;
import net.minecraft.server.dialog.body.*;
import net.minecraft.server.dialog.input.TextInput;

import java.util.*;
import java.util.concurrent.CompletableFuture;

public final class HubCommands {
    private HubCommands() {}

    private static final String HUB = "contribution hub";
    private static final String ADMIN = "contribution admin economy";
    private static final int PAGE = 6;
    private static final Map<UUID, Session> sessions = new HashMap<>();

    private static final class Session {
        volatile Results list = new Results("", false, false, 1, List.of());
    }

    private record Results(
            String query, boolean saved, boolean sorted, int page, List<Entry> items) {}

    public static void forget(UUID id) {
        sessions.remove(id);
        if (ContributionRuntime.hub() != null) ContributionRuntime.hub().forget(id);
    }

    public static void clear() {
        sessions.clear();
    }

    public static LiteralArgumentBuilder<CommandSourceStack> hub() {
        return literal("hub")
                .executes(ctx -> route(ctx.getSource(), "", ""))
                .then(
                        literal("find")
                                .then(
                                        argument("keyword", StringArgumentType.greedyString())
                                                .executes(
                                                        ctx ->
                                                                route(
                                                                        ctx.getSource(),
                                                                        "find",
                                                                        StringArgumentType
                                                                                .getString(
                                                                                        ctx,
                                                                                        "keyword")))))
                .then(literal("saved").executes(ctx -> route(ctx.getSource(), "saved", "")))
                .then(literal("results").executes(ctx -> route(ctx.getSource(), "results", "")))
                .then(literal("features").executes(ctx -> route(ctx.getSource(), "find", "")))
                .then(literal("style").executes(ctx -> route(ctx.getSource(), "style", "")))
                .then(
                        literal("action")
                                .then(
                                        argument("choice", StringArgumentType.word())
                                                .executes(
                                                        ctx ->
                                                                route(
                                                                        ctx.getSource(),
                                                                        "action",
                                                                        StringArgumentType
                                                                                .getString(
                                                                                        ctx,
                                                                                        "choice")))));
    }

    private static int route(CommandSourceStack src, String route, String arg) {
        if (arg.length() > 32 || arg.chars().anyMatch(Character::isISOControl))
            return fail(src, "关键词最多 32 个字符，请勿换行");
        return CommunityDialogs.run(
                src,
                () -> {
                    var id = src.getPlayer().getUUID();
                    Session state = sessions.computeIfAbsent(id, k -> new Session());
                    HubService service = ContributionRuntime.hub();
                    Results old = state.list;
                    return switch (route) {
                        case "find" ->
                                list(
                                        service,
                                        id,
                                        state,
                                        new Results(arg.strip(), false, false, 1, List.of()),
                                        "");
                        case "saved" ->
                                list(
                                        service,
                                        id,
                                        state,
                                        new Results("", true, false, 1, List.of()),
                                        "");
                        case "results" -> list(service, id, state, old, "");
                        case "style" ->
                                service.focus(id, false).thenApply(f -> style(f, f.theme()));
                        case "action" -> action(service, id, state, arg);
                        default ->
                                service.focus(id, true)
                                        .thenCombine(service.saved(id), HubCommands::dashboard);
                    };
                });
    }

    private static CompletableFuture<Dialog> action(
            HubService service, UUID id, Session state, String arg) {
        Results old = state.list;
        var parts = arg.split("_", 2);
        String option = parts.length > 1 ? parts[1] : "";
        switch (parts[0]) {
            case "preview" -> {
                if (THEMES.contains(option))
                    return service.focus(id, false).thenApply(f -> style(f, option));
            }
            case "apply" -> {
                return service.customize(id, option).thenApply(f -> style(f, f.theme()));
            }
            case "sort", "prev", "next" -> {
                int delta = arg.equals("prev") ? -1 : arg.equals("next") ? 1 : 0;
                return list(
                        service,
                        id,
                        state,
                        new Results(
                                old.query,
                                old.saved,
                                delta == 0 ? !old.sorted : old.sorted,
                                delta == 0 ? 1 : old.page + delta,
                                List.of()),
                        "");
            }
            case "pick", "save", "remove" -> {
                for (Entry entry : old.items)
                    if (token(entry).equals(option)) {
                        if (parts[0].equals("pick")) {
                            if (!entry.kind().equals("facility"))
                                return CompletableFuture.completedFuture(detail(entry, old.saved));
                            return (old.saved ? service.saved(id) : service.search(id, old.query))
                                    .thenCompose(
                                            live -> {
                                                for (Entry current : live)
                                                    if (token(current).equals(option))
                                                        return CompletableFuture.completedFuture(
                                                                detail(current, old.saved));
                                                return list(service, id, state, old, "设施已变更，请重新选择");
                                            });
                        }
                        if (entry.canSave() && old.saved == parts[0].equals("remove"))
                            return service.update(id, entry, !old.saved)
                                    .thenCompose(note -> list(service, id, state, old, note));
                    }
            }
        }
        return list(service, id, state, old, "页面已更新，请重新选择");
    }

    private static String token(Entry e) {
        return e.kind() + "_" + e.id();
    }

    private static ActionButton link(String name, String command) {
        return new ActionButton(
                DialogStyle.action(name),
                Optional.of(new StaticAction(new ClickEvent.RunCommand("/" + command))));
    }

    private static ActionButton act(String name, String action) {
        return link(name, HUB + " action " + action);
    }

    private static Dialog page(
            String replay,
            String title,
            List<DialogBody> body,
            List<Input> inputs,
            List<ActionButton> actions,
            ActionButton exit) {
        return DialogLinks.origin(
                replay, DialogStyle.page("home", title, body, inputs, actions, exit, 2));
    }

    private static Input searchBox(String initial) {
        return new Input(
                "keyword",
                new TextInput(
                        DialogStyle.WIDTH,
                        Component.literal("搜索设施、商品、玩家、任务、公司或功能"),
                        true,
                        initial,
                        32,
                        Optional.empty()));
    }

    private static ActionButton searchButton() {
        var template =
                ParsedTemplate.CODEC
                        .parse(JsonOps.INSTANCE, new JsonPrimitive(HUB + " find $(keyword)"))
                        .getOrThrow();
        return new ActionButton(
                DialogStyle.action("搜索"), Optional.of(new CommandTemplate(template)));
    }

    private static int tone(String theme) {
        return switch (theme) {
            case "copper" -> 0xffa470;
            case "amethyst" -> 0xc59df6;
            default -> DialogStyle.JADE;
        };
    }

    static Dialog dashboard(Focus focus, List<Entry> saved) {
        List<DialogBody> body = new ArrayList<>();
        var buttons = new ArrayList<ActionButton>();
        body.add(
                DialogStyle.line(
                        focus.links().isEmpty() ? "暂无待办  ·  可搜索或打开收藏" : "近期提醒  ·  点击查看详情",
                        tone(focus.theme())));
        for (Link item : focus.links())
            buttons.add(link(DialogStyle.cut(item.name(), 21), item.command()));
        buttons.add(searchButton());
        buttons.add(link("收藏  " + saved.size() + " / " + LIMIT, HUB + " saved"));
        buttons.add(link("全部入口", HUB + " features"));
        buttons.add(link("外观与布局", HUB + " style"));
        buttons.add(link("本月月报", "monthly"));
        buttons.add(link("荣誉殿堂", "chronicle hall"));
        buttons.add(link("时间轴", "chronicle timeline"));
        saved.stream()
                .filter(Entry::available)
                .limit(focus.density().equals("compact") ? 6 : 3)
                .forEach(e -> buttons.add(link("★ " + DialogStyle.cut(e.name(), 17), e.command())));
        return page(
                HUB,
                "我的待办与收藏",
                body,
                List.of(searchBox("")),
                buttons,
                link("贡献值首页", "contribution ui home"));
    }

    private static CompletableFuture<Dialog> list(
            HubService service, UUID id, Session state, Results req, String note) {
        return (req.saved ? service.saved(id) : service.search(id, req.query))
                .thenApply(
                        found -> {
                            var items = new ArrayList<>(found);
                            if (req.sorted)
                                items.sort(
                                        Comparator.comparing(Entry::group)
                                                .thenComparing(
                                                        Entry::name,
                                                        String.CASE_INSENSITIVE_ORDER));
                            int pages = Math.max(1, Math.ceilDiv(items.size(), PAGE));
                            int number = Math.clamp(req.page, 1, pages);
                            var buttons = new ArrayList<ActionButton>();
                            var body = new ArrayList<DialogBody>();
                            if (!note.isEmpty()) body.add(DialogStyle.line(note, DialogStyle.GOLD));
                            body.add(
                                    DialogStyle.line(
                                            items.isEmpty()
                                                    ? (req.saved
                                                            ? "还没有收藏，请从搜索结果或全部入口添加"
                                                            : "没有匹配项，请尝试更短的关键词")
                                                    : items.size()
                                                            + " 项   ·   "
                                                            + number
                                                            + " / "
                                                            + pages
                                                            + (req.saved || req.query.isEmpty()
                                                                    ? ""
                                                                    : "   ·   每类最多 6 条，点击查看"),
                                            DialogStyle.MUTED));
                            List<Entry> visible =
                                    List.copyOf(
                                            items.subList(
                                                    (number - 1) * PAGE,
                                                    Math.min(number * PAGE, items.size())));
                            state.list =
                                    new Results(req.query, req.saved, req.sorted, number, visible);
                            for (var item : visible) {
                                var button =
                                        act(
                                                item.group()
                                                        + " · "
                                                        + DialogStyle.cut(item.name(), 15),
                                                "pick_" + token(item));
                                var b = button.button();
                                buttons.add(
                                        new ActionButton(
                                                new CommonButtonData(
                                                        b.label(),
                                                        Optional.of(
                                                                Component.literal(
                                                                        item.name()
                                                                                + "  "
                                                                                + item.detail())),
                                                        b.width()),
                                                button.action()));
                            }
                            if (number > 1) buttons.add(act("上一页", "prev"));
                            if (number < pages) buttons.add(act("下一页", "next"));
                            if (items.size() > 1)
                                buttons.add(act(req.sorted ? "恢复默认顺序" : "按类别与名称排序", "sort"));
                            if (!req.saved) buttons.add(searchButton());
                            return page(
                                    HUB + " results",
                                    req.saved ? "我的收藏" : req.query.isEmpty() ? "全部入口" : "搜索结果",
                                    body,
                                    req.saved ? List.of() : List.of(searchBox(req.query)),
                                    buttons,
                                    link("待办与搜索", HUB));
                        });
    }

    private static Dialog detail(Entry entry, boolean saved) {
        var buttons = new ArrayList<ActionButton>();
        boolean material = entry.command().startsWith("facility manual ");
        if (entry.available())
            buttons.add(link(material ? "查看手册" : "打开" + entry.group(), entry.command()));
        if (entry.available() && entry.kind().equals("facility"))
            buttons.add(
                    link(
                            material ? "设施详情" : "查看手册",
                            (material ? "facility view " : "facility manual ") + entry.id()));
        if (!entry.coords().isEmpty())
            buttons.add(
                    new ActionButton(
                            DialogStyle.action(material ? "复制取货点" : "复制坐标"),
                            Optional.of(
                                    new StaticAction(
                                            new ClickEvent.CopyToClipboard(entry.coords())))));
        if (entry.canSave())
            buttons.add(act(saved ? "取消收藏" : "加入收藏", (saved ? "remove_" : "save_") + token(entry)));
        return page(
                HUB + " results",
                entry.group() + "详情",
                List.of(
                        DialogStyle.line(entry.name(), DialogStyle.JADE),
                        DialogStyle.body(entry.detail())),
                List.of(),
                buttons,
                link(saved ? "返回收藏" : "返回结果", HUB + " results"));
    }

    private static String palette(String theme) {
        return switch (theme) {
            case "copper" -> "暮色铜坊";
            case "amethyst" -> "紫晶矿洞";
            default -> "翡翠林地";
        };
    }

    static Dialog style(Focus focus, String selected) {
        var body = new ArrayList<DialogBody>();
        body.add(
                DialogStyle.line(
                        "当前主题  "
                                + palette(focus.theme())
                                + "   ·   "
                                + (focus.density().equals("compact") ? "紧凑" : "标准"),
                        DialogStyle.MUTED));
        body.add(
                DialogStyle.line(
                        "◆  " + palette(selected) + "    ━━━━━━━━━━    ◆", tone(selected)));
        body.add(DialogStyle.line("名片样例    〔工程师〕  Alex    ·    12,480 点", tone(selected)));
        body.add(DialogStyle.body("试用免费。主题用于首页与待办。标准显示 3 个快捷收藏，紧凑显示 6 个。名片仅作预览。"));
        var buttons = new ArrayList<ActionButton>();
        for (String value : THEMES)
            buttons.add(
                    act((selected.equals(value) ? "✓ " : "") + palette(value), "preview_" + value));
        buttons.add(act("应用主题", "apply_" + selected));
        buttons.add(act("标准布局", "apply_normal"));
        buttons.add(act("紧凑布局", "apply_compact"));
        buttons.add(
                act(
                        focus.motion() ? "关闭首页动效" : "开启首页动效",
                        focus.motion() ? "apply_still" : "apply_animate"));
        buttons.add(link("选择月报封面", "monthly"));
        return page(HUB, "外观试衣间", body, List.of(), buttons, link("返回待办", HUB));
    }

    public static LiteralArgumentBuilder<CommandSourceStack> economy() {
        return literal("economy")
                .requires(hasPermission(LEVEL_ADMINS))
                .executes(c -> report(c.getSource(), "summary", 1))
                .then(
                        argument("tab", StringArgumentType.word())
                                .executes(
                                        c ->
                                                report(
                                                        c.getSource(),
                                                        StringArgumentType.getString(c, "tab"),
                                                        1))
                                .then(
                                        argument("page", IntegerArgumentType.integer(1))
                                                .executes(
                                                        c ->
                                                                report(
                                                                        c.getSource(),
                                                                        StringArgumentType
                                                                                .getString(
                                                                                        c, "tab"),
                                                                        IntegerArgumentType
                                                                                .getInteger(
                                                                                        c,
                                                                                        "page")))));
    }

    private static final List<String> TABS = List.of("summary", "daily", "balances", "sales");
    private static final List<String> TITLES = List.of("总览", "每日收支", "余额分布", "直购销量");

    private static int fail(CommandSourceStack src, String message) {
        src.sendFailure(Component.literal(message));
        return 0;
    }

    private static int report(CommandSourceStack src, String tab, int page) {
        if (!TABS.contains(tab)) return fail(src, "可选分类  summary / daily / balances / sales");
        if (!RequestLimiter.allow(src)) return fail(src, "请稍候再查询");
        var hub = ContributionRuntime.hub();
        if (hub == null) return fail(src, "数据服务尚未启动");
        var player = src.getPlayer();
        if (player != null && !ContributionUiNetwork.available(player))
            return fail(src, "请安装贡献值模组使用管理界面");
        hub.economy
                .load()
                .whenComplete(
                        (report, error) ->
                                src.getServer()
                                        .execute(
                                                () -> {
                                                    if (player != null
                                                            && (player.hasDisconnected()
                                                                    || src.getServer()
                                                                                    .getPlayerList()
                                                                                    .getPlayer(
                                                                                            player
                                                                                                    .getUUID())
                                                                            != player
                                                                    || !hasPermission(LEVEL_ADMINS)
                                                                            .test(
                                                                                    player
                                                                                            .createCommandSourceStack())
                                                                    || !ContributionUiNetwork
                                                                            .available(player)))
                                                        return;
                                                    if (error != null) {
                                                        cn.contribution.ContributionMod.LOGGER.warn(
                                                                "Economy report unavailable",
                                                                error);
                                                        fail(src, "统计暂不可用，请重试查询");
                                                        return;
                                                    }
                                                    var dialog = reportPage(report, tab, page);
                                                    if (player != null)
                                                        player.openDialog(Holder.direct(dialog));
                                                    else
                                                        for (var b : dialog.common().body())
                                                            if (b instanceof PlainMessage message)
                                                                src.sendSuccess(
                                                                        message::contents, false);
                                                }));
        return 1;
    }

    static MultiActionDialog reportPage(EconomyReport.Report report, String tab, int page) {
        var data =
                switch (tab) {
                    case "daily" -> report.dayLines();
                    case "balances" -> report.distribution();
                    case "sales" -> report.sales();
                    default -> report.overview();
                };
        var legend =
                switch (tab) {
                    case "daily" -> "发放 / 回收 / 托管 / 退款 / 委托到账 / 股票净额";
                    case "balances" -> "日末人数    0–99  /  100–499  /  500–1,999  /  2,000+";
                    case "sales" -> "近 30 天前 20 款。首次用时仅计有解锁凭据的直购。";
                    default -> "当日未结束。投资含持仓市值和分红，手续费已计入。";
                };
        int pages = Math.max(1, Math.ceilDiv(data.size(), 8)), number = Math.clamp(page, 1, pages);
        var body = new ArrayList<DialogBody>();
        body.add(
                DialogStyle.line(
                        "UTC  "
                                + report.at().toString().replace("T", " ").replace("Z", "")
                                + "   ·   "
                                + number
                                + " / "
                                + pages,
                        DialogStyle.JADE));
        body.add(DialogStyle.line(legend, DialogStyle.MUTED));
        for (String line : data.subList((number - 1) * 8, Math.min(data.size(), number * 8)))
            body.add(DialogStyle.body(line));
        body.add(DialogStyle.line("快照缓存 60 秒。按现存账户与流水反推，已清理记录无法还原。", DialogStyle.MUTED));
        var buttons = new ArrayList<ActionButton>();
        for (int i = 0; i < TABS.size(); i++)
            if (!tab.equals(TABS.get(i)))
                buttons.add(link(TITLES.get(i), ADMIN + " " + TABS.get(i)));
        if (number > 1) buttons.add(link("上一页", ADMIN + " " + tab + " " + (number - 1)));
        if (number < pages) buttons.add(link("下一页", ADMIN + " " + tab + " " + (number + 1)));
        return DialogStyle.page(
                "admin",
                "经济看板 · " + TITLES.get(TABS.indexOf(tab)),
                body,
                List.of(),
                buttons,
                link("账户管理", "contribution ui admin"),
                2);
    }
}
