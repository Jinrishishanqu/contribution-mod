package cn.contribution.raid;

import static cn.contribution.raid.RaidFrame.Tone.*;
import static cn.contribution.raid.RaidStore.Action.*;

import cn.contribution.raid.RaidStore.Action;
import cn.contribution.raid.world.RaidLayout.Theme;

import net.minecraft.server.level.ServerPlayer;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Detached account snapshot for one viewer. A mutation must pass an optimistic database revision
 * check.
 */
final class RaidPages {
    enum Page {
        HOME("出击", "compass"),
        KIT("配装", "iron_chestplate"),
        STOCK("仓库", "barrel"),
        STORE("补给", "gold_ingot"),
        ATLAS("图鉴", "book"),
        LOG("战报", "writable_book"),
        HELP("手册", "knowledge_book"),
        MAP("地图", "map");
        final String title, icon;

        Page(String title, String icon) {
            this.title = title;
            this.icon = icon;
        }
    }

    private final RaidConsole ui;
    private final RaidEngine engine;
    private final ServerPlayer player;
    private final RaidAccount account;
    private final boolean vanilla;

    RaidPages(RaidConsole ui, ServerPlayer player, RaidAccount account, boolean vanilla) {
        this.ui = ui;
        this.engine = ui.engine;
        this.player = player;
        this.account = account;
        this.vanilla = vanilla;
    }

    private String credits() {
        return "战备 " + account.credits() + "  ·  贡献 " + account.balance();
    }

    RaidBoard base(Page page, String title, String note) {
        var board = new RaidBoard(player, ui, vanilla, title, note, credits());
        for (var tab : Page.values()) {
            board.add(
                    tab.ordinal(),
                    tab.icon,
                    tab.title,
                    tab == page ? "当前页面" : "进入" + tab.title,
                    tab == page ? JADE : NORMAL,
                    tab == page,
                    () -> show(tab, 0));
        }
        board.close();
        return board;
    }

    void show(Page page, int index) {
        switch (page) {
            case HOME -> home();
            case MAP -> maps();
            case KIT, STORE, ATLAS, STOCK -> items(page, index);
            case LOG -> log();
            case HELP -> guide();
        }
    }

    private RaidAssembly party() {
        return new RaidAssembly(this, ui, player, account);
    }

    void home() {
        var room = engine.parties.find(player.getUUID());
        var theme = room == null ? ui.theme(player) : room.theme();
        String name = theme == null ? "随机地图" : theme.title;
        var board = base(Page.HOME, "集结大厅", "12 分钟 · 搜索、修复供电，带着收获撤离");
        board.card(
                theme == null ? "map" : theme.icon,
                name,
                room == null ? "点击更换地图" : "队伍已选定",
                JADE,
                room == null ? this::maps : () -> party().show(),
                "每局重新布置房间和货柜");
        board.card(
                "bundle",
                "本次配装",
                account.kit().title(),
                GOLD,
                () -> items(Page.KIT, 0),
                "携行容量 " + account.kit().capacity() + " 件",
                "武器 ×1 · 护甲 ×1 · 道具 ×2");
        board.card(
                "emerald_block",
                "撤离入口",
                "南门常开 · 站定 5 秒",
                NORMAL,
                this::guide,
                "西电开北门，东电开东门",
                account.escapes() == 0
                        ? "首次撤离另得 " + RaidStore.FIRST_EXTRACT + " 战备点"
                        : "进入绿垫后不要跳跃");
        board.card(
                "book",
                "我的战报",
                "撤离 " + account.escapes() + " / " + account.departures(),
                NORMAL,
                this::log);
        board.card(
                "gold_nugget", "战备补给", credits(), NORMAL, () -> items(Page.STORE, 0), "零战备也能免费出击");
        board.card(
                "chest",
                "回收零件",
                "可售 " + account.resale() + " 战备点",
                NORMAL,
                () -> items(Page.STOCK, 0));
        board.card(
                "amethyst_shard",
                "发现图鉴",
                account.collected().size() + " / " + Goods.values().length,
                NORMAL,
                () -> items(Page.ATLAS, 0));
        board.card(
                "campfire",
                "多人集结",
                room == null
                        ? "合作或争夺 · 2 至 6 人"
                        : room.mode() + " · " + room.members().size() + " 人",
                room == null ? NORMAL : JADE,
                () -> party().show(),
                room == null ? "组队前请先选好地图" : "地图 · " + room.mapName());
        var route = ui.route(player);
        board.card(
                route.icon,
                "个人路线",
                route.title,
                NORMAL,
                () -> routes(null),
                route.objective,
                "点击更换个人指引");
        if (room != null) board.primary("campfire", "回到队伍", "核对队员与出击", () -> party().show());
        else board.primary("lime_concrete", "准备出发", "核对配装与行动风险", this::ready);
        if (room == null) board.secondary("map", "选择地图", name, this::maps);
        else board.secondary("compass", "个人路线", route.title, () -> routes(null));
        board.send();
    }

    private void maps() {
        if (engine.parties.find(player.getUUID()) != null) {
            RaidEngine.tell(player, "队伍地图已锁定，离队后可重新选图");
            party().show();
            return;
        }
        var b = base(Page.MAP, "地图选择", "选好地点后返回集结大厅，出击时生成新布局");
        var selected = ui.theme(player);
        b.card(
                "map",
                "随机地图",
                selected == null ? "已选择" : "从三处设施抽选",
                selected == null ? JADE : NORMAL,
                () -> {
                    ui.select(player, null);
                    home();
                },
                "所有地图都有免费出口");
        for (var t : Theme.values()) {
            String summary =
                    switch (t) {
                        case DEPOT -> "分拣车间 · 运输箱";
                        case FROST -> "冰面栈桥 · 冷藏间";
                        case FORGE -> "熔炉走廊 · 铸造台";
                    };
            b.card(
                    t.icon,
                    t.title,
                    selected == t ? "已选择" : summary,
                    t == selected ? JADE : GOLD,
                    () -> {
                        ui.select(player, t);
                        home();
                    },
                    "靶子 · " + t.control(),
                    t.effect());
        }
        b.back(this::home);
        b.send();
    }

    private void ready() {
        if (engine.parties.find(player.getUUID()) != null) {
            party().show();
            return;
        }
        var selected = ui.theme(player);
        var b = base(Page.HOME, "确认出击", "阵亡、掉线、主动离场、超时都会损失带入配装及本局物资");
        b.info(
                "map",
                selected == null ? "随机地图" : selected.title,
                "单人 · 12 分钟",
                "个人路线 · " + ui.route(player).title);
        b.info("bundle", "携行袋", "最多 " + account.kit().capacity() + " 件", "撤离后收获和未消耗的配装入库");
        b.card(
                "redstone_torch",
                "失败风险",
                account.kit().risk(),
                WARN,
                null,
                "失败遗失本次配装和战利品，不另扣战备点",
                "已存入仓库的其余物品不受影响");
        if (account.kit().items().isEmpty()) b.info("stone_sword", "免费巡检包", "损失后仍可免费再领");
        for (var g : account.kit().items()) b.info(g.icon, g.title, "带入 1 件", g.use);
        b.back(this::home);
        b.primary(
                "lime_concrete",
                "确认出击",
                "准备地图后立即进入",
                () -> {
                    var theme =
                            selected == null
                                    ? Theme.values()[
                                            ThreadLocalRandom.current()
                                                    .nextInt(Theme.values().length)]
                                    : selected;
                    engine.launch(
                            List.of(player),
                            Map.of(player.getUUID(), account.revision()),
                            theme,
                            false);
                });
        b.send();
    }

    private void items(Page page, int requested) {
        var all =
                Arrays.stream(Goods.values())
                        .filter(
                                g ->
                                        switch (page) {
                                            case KIT -> g.price > 0 && account.count(g) > 0;
                                            case STORE -> g.price > 0;
                                            case STOCK -> account.count(g) > 0;
                                            default -> true;
                                        })
                        .toList();
        int pages = Math.max(1, (all.size() + RaidBoard.PAGE_SIZE - 1) / RaidBoard.PAGE_SIZE);
        int offset = Math.clamp(requested, 0, pages - 1);
        String hint =
                switch (page) {
                    case KIT -> "已选 " + account.kit().title();
                    case STORE -> "战备点购物 · 结算前可核对价格";
                    case STOCK -> "零件可售 " + account.resale() + " · 批量回收会保留装备和纪念品";
                    default ->
                            "已发现 "
                                    + account.collected().size()
                                    + " / "
                                    + Goods.values().length
                                    + " · 出售后仍保留记录";
                };
        var b = base(page, page.title + "  " + (offset + 1) + "/" + pages, hint);
        if (all.isEmpty()) {
            b.card("bundle", "免费巡检包", "无库存也能出击", JADE, this::ready, "短剑、弓、箭、基础护具、应急药包");
            b.card("gold_ingot", "前往补给", "战备点购买并配装", GOLD, () -> items(Page.STORE, 0));
        }
        for (int i = offset * RaidBoard.PAGE_SIZE;
                i < Math.min(all.size(), (offset + 1) * RaidBoard.PAGE_SIZE);
                i++) {
            var g = all.get(i);
            boolean wearing = account.kit().items().contains(g);
            String sub =
                    switch (page) {
                        case STORE -> g.price + " 战备 · 库存 " + account.count(g);
                        case ATLAS ->
                                account.collected().contains(g)
                                        ? "已发现 · " + g.type.name
                                        : "未发现 · " + g.type.name;
                        case STOCK -> "库存 " + account.count(g) + " · 可售 " + g.sale + "/件";
                        default -> (wearing ? "已选 · " : "") + g.type.name + " ×" + account.count(g);
                    };
            var color =
                    wearing
                            ? JADE
                            : page == Page.ATLAS && !account.collected().contains(g)
                                    ? QUIET
                                    : page == Page.STORE ? GOLD : NORMAL;
            b.card(g.icon, g.title, sub, color, () -> detail(page, offset, g), g.use, "点击查看详情");
        }
        if (offset > 0) b.add(46, "arrow", "上一页", "", NORMAL, false, () -> items(page, offset - 1));
        if (offset + 1 < pages)
            b.add(52, "arrow", "下一页", "", NORMAL, false, () -> items(page, offset + 1));
        b.back(this::home);
        if (page == Page.STORE)
            b.primary(
                    "emerald",
                    "兑换战备",
                    account.exchanged() ? "本周已兑换" : "2 贡献 → 200 战备",
                    () -> confirm(page, offset, EXCHANGE, null));
        else if (page == Page.STOCK && account.resale() > 0)
            b.primary(
                    "gold_nugget",
                    "出售全部零件",
                    "+" + account.resale() + " 战备",
                    () -> confirm(page, offset, LIQUIDATE, null));
        else if (page == Page.KIT) {
            b.primary(
                    "stone_sword", "使用免费包", "卸下所有配装，不消耗库存", () -> apply(page, offset, FREE, null));
            b.secondary("lodestone", "准备出发", "核对配装", this::ready);
        }
        b.send();
    }

    private void detail(Page page, int offset, Goods g) {
        var b = base(page, "物资详情", g.title + " · " + g.type.name + " · 库存 " + account.count(g));
        b.info(g.icon, g.title, g.use);
        b.info("gold_nugget", "出售单价", g.sale + " 战备点");
        b.info(
                "book",
                "取得方法",
                g.price > 0
                        ? "补给商人 · " + g.price + " 战备点"
                        : g.type == Goods.Type.RELIC ? "主控室或高级柜" : "搜索行动区域的桶");
        b.back(() -> items(page, offset));
        if (page == Page.STORE) {
            b.primary(
                    "gold_ingot",
                    "购买一件",
                    "−" + g.price + " 战备",
                    () -> confirm(page, offset, BUY, g));
            if (account.count(g) > 0)
                b.secondary("bundle", "前往配装", g.title, () -> detail(Page.KIT, 0, g));
        } else {
            if (g.price > 0 && account.count(g) > 0) {
                boolean active = account.kit().items().contains(g);
                b.primary(
                        "bundle",
                        active ? "卸下" : "带入下局",
                        g.title,
                        () -> apply(page, offset, EQUIP, g));
            }
            if (account.count(g) > 0)
                b.secondary(
                        "gold_nugget",
                        "出售一件",
                        "+" + g.sale + " 战备",
                        () -> confirm(page, offset, SELL, g));
            else if (g.price > 0)
                b.secondary("gold_ingot", "查看补给", g.price + " 战备", () -> detail(Page.STORE, 0, g));
        }
        b.send();
    }

    private void confirm(Page page, int index, Action action, Goods g) {
        String label =
                switch (action) {
                    case BUY -> "购买 " + g.title;
                    case SELL -> "出售 " + g.title;
                    case LIQUIDATE -> "出售全部零件";
                    case EXCHANGE -> "贡献兑换战备点";
                    default -> throw new IllegalArgumentException();
                };
        int change =
                switch (action) {
                    case BUY -> -g.price;
                    case SELL -> g.sale;
                    case LIQUIDATE -> account.resale();
                    default -> RaidStore.EXCHANGE_VALUE;
                };
        boolean exchange = action == EXCHANGE;
        var b = base(page, "核对交易", label);
        b.info(
                g == null ? "emerald" : g.icon,
                label,
                exchange ? "仅限每周一次，不能换回贡献" : g == null ? "不动装备和纪念品" : "数量 1 · " + g.use);
        b.info(
                "gold_ingot",
                "战备点",
                account.credits() + " → " + ((long) account.credits() + change));
        if (exchange)
            b.info(
                    "emerald",
                    "贡献值",
                    account.balance() + " → " + (account.balance() - RaidStore.EXCHANGE_COST));
        b.back(
                () -> {
                    if (g == null) items(page, index);
                    else detail(page, index, g);
                });
        String block =
                exchange && account.exchanged()
                        ? "本周已兑换"
                        : exchange && account.balance() < RaidStore.EXCHANGE_COST
                                ? "贡献余额不足"
                                : account.credits() + change < 0 ? "战备点不足" : "";
        if (!block.isEmpty()) b.add(49, "barrier", block, "交易不可用", WARN, false, null);
        else b.primary("lime_concrete", "确认交易", label, () -> apply(page, index, action, g));
        b.send();
    }

    private void apply(Page page, int index, Action action, Goods g) {
        engine.order(
                player,
                account,
                action,
                g,
                result -> {
                    RaidEngine.tell(player, result.message());
                    var next = new RaidPages(ui, player, result.account(), vanilla);
                    if (result.ok() && action == BUY) next.detail(Page.STORE, index, g);
                    else next.items(page, index);
                });
    }

    private void log() {
        var b =
                base(
                        Page.LOG,
                        "近期战报",
                        "最近八次出击 · 撤离 " + account.escapes() + " / " + account.departures());
        if (account.history().isEmpty())
            b.card("writable_book", "暂无记录", "完成第一局后查看", GOLD, this::home);
        for (var row : account.history()) {
            var result = row.outcome();
            b.card(
                    result == RaidRun.Outcome.EXTRACTED ? "emerald_block" : "iron_door",
                    Theme.title(row.theme()),
                    result.text + " · +" + row.credits() + " 战备",
                    result == RaidRun.Outcome.EXTRACTED ? JADE : NORMAL,
                    () -> history(row),
                    row.report());
        }
        b.back(this::home);
        b.send();
    }

    private void history(RaidAccount.Log row) {
        var b = base(Page.LOG, "行动记录", row.report());
        b.info("map", Theme.title(row.theme()), row.outcome().text);
        b.info("paper", "结算说明", row.report());
        b.info("gold_ingot", "战备奖励", "+" + row.credits());
        if (!row.cargo().isBlank())
            cargoSummary(b, Arrays.stream(row.cargo().split(",")).map(Goods::from).toList());
        b.back(this::log);
        b.send();
    }

    void receipt(RaidRun.Report report, int reward) {
        var b = base(Page.LOG, report.outcome().text, report.note());
        b.info("bundle", "下局配装", account.kit().title(), account.kit().risk(), "未消耗且成功带回的装备继续选用");
        // Read the committed personal receipt. Cargo resale and the first-exit bonus are distinct.
        int first = reward - report.reward();
        String detail =
                first > 0
                        ? (report.reward() == 0
                                ? "首次撤离奖励"
                                : "行动 " + report.reward() + "，首撤 " + first)
                        : "仅在搜打撤使用";
        if (reward > 0)
            b.info("gold_ingot", "战备到账", "+" + reward + " · 现有 " + account.credits(), detail);
        else
            b.info(
                    "gold_ingot",
                    "战备余额",
                    "现有 " + account.credits() + " 战备点",
                    report.outcome() == RaidRun.Outcome.EXTRACTED ? "物资另行回收" : "本局未扣战备点");
        if (report.outcome() == RaidRun.Outcome.EXTRACTED) {
            b.info(
                    "barrel",
                    "带回仓库",
                    report.cargo().size() + " 件 · 估值 " + report.value(),
                    report.cargo().isEmpty() ? "本次未携带物资" : "回收后才计入战备余额");
            cargoSummary(b, report.cargo());
        } else if (report.outcome() == RaidRun.Outcome.INTERRUPTED) {
            b.info("chest", "原配装已退回", "本次不计入出击数");
        } else b.info("stone_sword", "免费巡检包", "随时可以再出发");
        b.primary("barrel", "查看仓库", "管理带回的物资", () -> items(Page.STOCK, 0));
        b.secondary("map", "单人再战", "先核对地图、配装和风险", this::ready);
        b.back(this::home);
        b.send();
    }

    private void cargoSummary(RaidBoard b, List<Goods> goods) {
        for (int i = 0; i < goods.size(); i += 2) {
            var g = goods.get(i);
            b.info(g.icon, g.title, i + 1 < goods.size() ? goods.get(i + 1).title : "已入仓");
        }
    }

    private void guide() {
        var b = base(Page.HELP, "行动手册", "大厅右键三个柜台 · 行动中右键指南针或输入 /raid");
        b.info("stone_sword", "出发", "免费巡检包不限次", "初次体验推荐选「外围巡检」", "大厅选个人路线，局内右键指南针可更改");
        b.info("target", "场地机关", "右键两侧靶子，分别改变本侧场地", "分拣加速、霜港供暖、熔芯冷却");
        b.info("barrel", "搜索", "右键木桶 · 每桶仅一次", "查看携行袋，装满可丢弃");
        b.info("spruce_planks", "封板", "右键木板打通近路");
        b.info("lodestone", "配电", "西电开北门，东电开东门", "修复后守卫会赶来");
        b.info("crying_obsidian", "停机", "双路供电后搜中央控制室", "主控柜与停机核心会触发增援");
        b.info("emerald_block", "撤离", "南门常开 · 绿垫上站定 5 秒", "跟随屏幕下方箭头找最近出口");
        b.info("shield", "集结", "队伍全员确认后出发", "合作不伤队友，争夺允许玩家互相攻击", "离开或换人后需要重新确认");
        b.info("iron_helmet", "守卫", "避开岗哨与弓手的视线", "强行开启主控柜会招来增援");
        b.info("netherite_helmet", "监工", "看到蓄力环就退到圈外", "分拣击退 · 霜港冻结 · 熔芯引燃", "隔墙可躲，强磁线圈可打断");
        b.info("clock", "损失", "阵亡、放弃、超时、掉线均失败", "携行物资和带入装备全部损失");
        b.info("gold_ingot", "补给", "出售零件或每周单向兑换", "战备点不能换回贡献值");
        b.back(this::home);
        b.send();
    }

    private void routes(RaidSession session) {
        boolean lobby = session == null;
        var runner = lobby ? null : session.runners.get(player.getUUID());
        if (!lobby && runner == null) return;
        var selected = lobby ? ui.route(player) : runner.waypoint == null ? runner.route : null;
        var b =
                lobby
                        ? base(Page.HOME, "个人路线", "只改变自己的指引 · 不影响队友、奖励或撤离条件")
                        : new RaidBoard(
                                player, ui, vanilla, "个人路线", "选好即返回行动 · 满袋或最后一分钟自动指引出口", "行动不会暂停");
        if (!lobby) b.close();
        for (var route : RaidRoute.values()) {
            boolean current = selected == route;
            b.card(
                    route.icon,
                    route.title,
                    route.objective,
                    current ? JADE : NORMAL,
                    () -> {
                        if (lobby) {
                            ui.route(player, route);
                            home();
                        } else session.follow(runner, route);
                    },
                    current ? "当前 · " + route.hint : route.hint,
                    lobby ? "本次连接有效，局内可临时切换" : "只对本局生效，点击上方单个目标可覆盖",
                    "仅指示方位，需自行绕开建筑");
        }
        b.back(lobby ? this::home : () -> bag(session, false));
        b.send();
    }

    void bag(RaidSession session, boolean next) {
        var member = session.runners.get(player.getUUID());
        if (member == null) return;
        var pack = member.bag;
        var b =
                new RaidBoard(
                        player,
                        ui,
                        vanilla,
                        "行动携行袋",
                        "点击上方目标切换指南针 · 选择物资可丢弃 · 行动不会暂停",
                        "携行 "
                                + pack.size()
                                + "/"
                                + pack.kit().capacity()
                                + " · 估值 "
                                + pack.value());
        b.add(
                0,
                "compass",
                "最近出口",
                session.mission.grid() + " · 击倒 " + pack.kills(),
                JADE,
                member.waypoint == null && member.route == RaidRoute.EXIT,
                () -> session.navigate(member, null),
                "根据供电自动指向可用出口",
                "绿垫上站定 5 秒完成撤离");
        for (var site : session.ground.layout().sites().values()) {
            int slot =
                    switch (site.kind()) {
                        case EXIT -> 1 + site.value();
                        case POWER -> 3 + site.value();
                        case CORE -> 6;
                        default -> -1;
                    };
            if (slot < 0) continue;
            boolean exit = site.kind() == cn.contribution.raid.world.RaidLayout.Kind.EXIT;
            boolean used = session.mission.opened(site.at());
            String label =
                    exit
                            ? site.name().substring(0, 2)
                            : site.kind() == cn.contribution.raid.world.RaidLayout.Kind.CORE
                                    ? "核心"
                                    : site.value() == 1 ? "西电" : "东电";
            String icon = exit ? "emerald_block" : slot == 6 ? "crying_obsidian" : "lodestone";
            String note =
                    exit
                            ? (session.mission.enabled(site)
                                    ? "可以撤离"
                                    : "需接通" + RaidMission.need(site.value()))
                            : used ? "已完成" : site.name();
            b.add(
                    slot,
                    icon,
                    label,
                    note,
                    used ? QUIET : NORMAL,
                    member.waypoint == site,
                    used ? null : () -> session.navigate(member, site),
                    "点击用指南针追踪",
                    "完成目标后恢复自动导航");
        }
        b.add(
                7,
                "clock",
                "时间",
                "打开背包时剩余 " + (RaidMission.LIMIT - session.elapsed) / 20 + " 秒",
                GOLD,
                false,
                null);
        b.close();
        var items = pack.cargo();
        if (items.isEmpty()) b.info("barrel", "携行袋为空", "找到木桶并右键搜索");
        for (int i = next ? 12 : 0; i < Math.min(next ? 24 : 12, items.size()); i++) {
            Goods g = items.get(i);
            int index = i;
            b.card(
                    g.icon,
                    g.title,
                    "可售 " + g.sale + " 战备",
                    NORMAL,
                    () -> discard(session, pack, index, g),
                    g.type.name,
                    "点击决定是否丢弃");
        }
        if (next) b.add(46, "arrow", "上一页", "", NORMAL, false, () -> bag(session, false));
        if (!next && items.size() > 12)
            b.add(52, "arrow", "下一页", "", NORMAL, false, () -> bag(session, true));
        b.add(
                45,
                "redstone_torch",
                "放弃行动",
                "再次确认后损失配装和物资",
                WARN,
                false,
                () -> discard(session, pack, -1, null));
        b.secondary(
                "map",
                "个人路线",
                member.waypoint == null ? member.route.title : member.waypoint.name(),
                () -> routes(session));
        b.primary("lime_concrete", "继续行动", "关闭携行袋", () -> {});
        b.send();
    }

    private void discard(RaidSession session, RaidMission.Pack pack, int index, Goods item) {
        if (engine.active(player) != session) return;
        boolean leave = item == null;
        var b =
                new RaidBoard(
                        player,
                        ui,
                        vanilla,
                        leave ? "确定放弃？" : "确认丢弃",
                        "行动中不会暂停 · 此操作无法撤销",
                        "携行 " + pack.size() + " 件");
        String text = leave ? "损失带入配装和本局物资" : "丢弃后无法拾回";
        b.info(leave ? "redstone_torch" : item.icon, leave ? "放弃行动" : item.title, text);
        b.back(() -> bag(session, false));
        b.danger(
                leave ? "确认放弃" : "确认丢弃",
                text,
                () -> {
                    if (engine.active(player) != session) return;
                    if (leave)
                        session.end(
                                player.getUUID(),
                                RaidRun.Report.lost(RaidRun.Outcome.ABANDONED, "主动放弃 · 行动物资遗失"));
                    else {
                        if (index < pack.size() && pack.cargo().get(index) == item)
                            pack.discard(index);
                        bag(session, false);
                    }
                });
        b.close();
        b.send();
    }
}
