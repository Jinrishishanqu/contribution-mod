package cn.contribution.raid;

import static cn.contribution.raid.RaidFrame.Tone.*;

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

    final RaidConsole ui;
    final RaidEngine engine;
    final ServerPlayer player;
    final RaidAccount account;
    final boolean vanilla;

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
        var board = base(Page.HOME, "集结大厅", "30 分钟 · 搜索物资，选择要不要深入核心区");
        board.card(
                theme == null ? "map" : theme.icon,
                name,
                room == null ? (theme == null ? "点击更换地图" : theme.field().size()) : "队伍已选定",
                JADE,
                room == null ? this::maps : () -> party().show(),
                theme == null ? "出发时随机选择场地" : theme.approach(),
                "每局重置据点和物资");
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
                theme == null ? "绿环常开 · 站定 15 秒" : theme.gates().getFirst().name(),
                NORMAL,
                theme == null ? this::guide : () -> brief(theme, this::home),
                "绿环常开，蓝色单柱需西电，金色双柱需东电",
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

    void maps() {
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
                selected == null ? "已选择" : "从八处场地抽选",
                selected == null ? JADE : NORMAL,
                () -> {
                    ui.select(player, null);
                    home();
                },
                "所有地图都有免费出口");
        for (var t : Theme.values()) {
            String summary = t.approach();
            b.card(
                    t.icon,
                    t.title,
                    selected == t ? "已选择" : summary,
                    t == selected ? JADE : GOLD,
                    () -> {
                        ui.select(player, t);
                        home();
                    },
                    t.field().size() + " · " + t.approach(),
                    "停机 · " + RaidObjective.rule(t),
                    "常开 · " + t.gates().getFirst().name(),
                    "随机首领 · " + RaidCast.candidates(t),
                    "靶子 · " + t.effect());
        }
        b.primary("book", "场地简报", "翻阅各图路线、敌人和撤离条件", () -> brief(selected, this::maps));
        b.back(this::home);
        b.send();
    }

    private void brief(Theme selection, Runnable back) {
        new RaidFieldGuide(this, null).show(selection == null ? Theme.DEPOT : selection, back);
    }

    void ready() {
        if (engine.parties.find(player.getUUID()) != null) {
            party().show();
            return;
        }
        var selected = ui.theme(player);
        var b = base(Page.HOME, "确认出击", "阵亡、掉线、主动离场、超时都会损失带入配装及本局物资");
        b.info(
                "map",
                selected == null ? "随机地图" : selected.title,
                "单人 · 30 分钟",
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
        if (selected != null) {
            b.info("emerald_block", "常开出口", selected.gates().getFirst().name(), "寻找绿环并在绿垫站定 15 秒");
            b.info("crying_obsidian", "停机条件", RaidObjective.rule(selected), "可不解锁核心直接撤离");
            b.info(
                    "shield",
                    "随机首领",
                    RaidCast.candidates(selected),
                    "出击抽一名首领，东西两侧各有不同精英",
                    "场地简报内可查阅所有敌人和对应遗物");
            b.secondary(
                    "book", "场地简报", selected.field().size(), () -> brief(selected, this::ready));
        }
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

    private void items(Page page, int index) {
        new RaidInventoryPages(this, null).items(page, index);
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
        var b = base(Page.HELP, "行动手册", "大厅右键柜台 · 行动中右键指南针或输入 /raid");
        b.info("stone_sword", "出发", "免费巡检包不限次", "初次体验推荐「外围巡检」，先搜前哨再撤离");
        b.card("map", "场地简报", "各地图路线、守卫与出口", JADE, () -> brief(ui.theme(player), this::guide));
        b.info(
                "barrel",
                "搜索",
                "Shift 快取 · 点击两格交换",
                "白色普通、黄色中级、金块主控柜。物资逐件显现",
                "可放回、共享。撤离存入仓库，自选保留或出售");
        b.card("stone_axe", "冒险与异能", "拆障、矿藏、铜座与临时装备", JADE, this::workshop);
        b.info("target", "场地机关", "右键两侧靶子", "每张图有独立效果，查看简报或局内点「简报」");
        b.info("lodestone", "配电", "西电开蓝柱，东电开金柱", "电源对所有人有效，可能招来增援");
        b.info("crying_obsidian", "停机", "点携行袋上方的核心追踪步骤", "主控柜与核心共用本图解锁条件", "不解锁也能撤离");
        b.info(
                "emerald_block",
                "撤离",
                RaidMission.EXIT_HINT,
                "撤离时箭头指向前方转弯，指南针指向终点",
                "按地面路程提前引导返程，至少预留 90 秒");
        b.info("shield", "集结", "全员确认后出发", "每局抽取起点，合作队一起落地且免友伤", "争夺分散落地可互攻，换人需重新确认");
        b.info("gilded_blackstone", "遗物", "首领与两名精英各解锁一台", "击败首领后到核心西台，击败两名精英后到东台", "每台一份，成功撤离才入库");
        b.info("clock", "损失", "阵亡、放弃、超时、掉线均失败", "携行物资和带入装备全部损失");
        b.info("gold_ingot", "补给", "出售物资或每周单向兑换", "战备点不能换回贡献值");
        b.back(this::home);
        b.send();
    }

    private void workshop() {
        var b = base(Page.HELP, "冒险与异能", "冒险模式 · 只允许指定工具和场地 · 设施会随本局清除");
        b.info("mangrove_planks", "红树木封板", "选第 8 格拆障短斧，长按左键", "每次打通一格宽。拆板钳可在附近一次拆开整扇");
        b.info(
                "deepslate_copper_ore",
                "聚落矿藏",
                "探层镐凿开一块深层铜矿",
                "每座外围聚落一处 · 凿开后记得打开木桶",
                "矿藏也可由同伴或对手取走");
        b.info("waxed_chiseled_copper", "錾制铜座", "物资前哨、聚落与电站周边", "手持设施右键铜座顶面。上方要空，不能站人");
        b.info("bundle", "现搜现用", "携行袋 → 道具 → 临时装备", "放在第 6 格，再开桶或打开携行袋会收回", "消耗品用掉后消失，未使用的随撤离入库");
        for (var g :
                List.of(
                        Goods.SCREEN,
                        Goods.UPDRAFT,
                        Goods.BIVOUAC,
                        Goods.ZEPHYR,
                        Goods.SWITCH,
                        Goods.PROSPECT,
                        Goods.STILL,
                        Goods.PARRY)) {
            b.info(
                    g.icon,
                    g.title,
                    g.cooldownSeconds() > 0
                            ? "右键 · " + g.cooldownSeconds() + " 秒冷却 · 可重复"
                            : "安装到铜座 · 消耗一件",
                    g.use);
        }
        b.back(this::guide);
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
                        : new RaidBoard(player, ui, vanilla, "个人路线", "满袋或接近返程时限时指引最近出口", "行动不会暂停");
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
                    route == RaidRoute.CORE && (!lobby || ui.theme(player) != null)
                            ? RaidObjective.rule(
                                    lobby ? ui.theme(player) : session.ground.layout().theme())
                            : "撤离时箭头指示步行方向，指南针指向终点");
        }
        b.back(lobby ? this::home : () -> bag(session, false));
        b.send();
    }

    void bag(RaidSession session, boolean next) {
        var member = session.runners.get(player.getUUID());
        if (member == null) return;
        if (!session.belt.stow(member)) return;
        var pack = member.bag;
        var weapon = pack.kit().weapon();
        var armor = pack.kit().armor();
        String action =
                RaidWeapons.manual(weapon)
                        ? weapon.title + " · " + member.weapon.hint(session.elapsed, weapon)
                        : "点击零件改装，道具可临用";
        String gear =
                RaidOutfit.manual(armor)
                        ? "潜行右键终端 · " + member.outfit.hint(armor, session.elapsed)
                        : "行动不会暂停";
        var b =
                new RaidBoard(
                        player,
                        ui,
                        vanilla,
                        "行动携行袋",
                        action + "  /  " + gear,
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
                RaidMission.EXIT_HINT
                        + (pack.bypass() ? " · 已备旁路" : "")
                        + (pack.stub() ? " · 已备存根" : ""));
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
                            : used ? "已完成" : slot == 6 ? session.mission.step() : site.name();
            b.add(
                    slot,
                    icon,
                    label,
                    note,
                    used ? QUIET : NORMAL,
                    member.waypoint == site || slot == 6 && member.route == RaidRoute.CORE && !used,
                    used
                            ? null
                            : () -> {
                                if (engine.active(player) != session) return;
                                if (slot == 6) session.follow(member, RaidRoute.CORE);
                                else if (exit && !session.mission.enabled(site))
                                    session.navigate(
                                            member,
                                            session.targets.power().stream()
                                                    .filter(p -> p.value() == site.value())
                                                    .findFirst()
                                                    .orElseThrow());
                                else session.navigate(member, site);
                            },
                    used
                            ? "已完成"
                            : slot == 6
                                    ? "按本图条件逐步追踪"
                                    : exit && !session.mission.enabled(site)
                                            ? "先追踪所需电源"
                                            : "点击用指南针追踪",
                    "完成目标后恢复自动导航");
        }
        b.add(
                7,
                "book",
                "简报",
                session.ground.layout().theme().title
                        + " · 剩余 "
                        + (RaidMission.LIMIT - session.elapsed) / 20
                        + " 秒",
                GOLD,
                false,
                () ->
                        new RaidFieldGuide(this, session)
                                .show(session.ground.layout().theme(), () -> bag(session, next)),
                "追踪机关和遗物，查看首领招式",
                weapon == null ? "巡检短剑和短弓" : weapon.title + " · " + weapon.use,
                armor == null ? "巡检背心" : armor.title + " · " + armor.use,
                "点击零件改装，道具可临用 · 行动不会暂停");
        b.close();
        var items = pack.cargo();
        if (items.isEmpty()) b.info("barrel", "携行袋为空", "右键打开木桶，Shift 快取或移入背包");
        for (int i = next ? 12 : 0; i < Math.min(next ? 24 : 12, items.size()); i++) {
            Goods g = items.get(i);
            int index = i;
            b.card(
                    g.icon,
                    g.title,
                    g.part == null ? "可售 " + g.sale + " 战备" : g.part.title + " · 可售 " + g.sale,
                    g.part == null ? NORMAL : JADE,
                    () -> discard(session, pack, index, g),
                    g.type.name + " · " + g.use,
                    g.part != null
                            ? "可消耗此件改装，或撤离后出售"
                            : g.type == Goods.Type.TOOL ? "临时装备到快捷栏或丢弃" : "点击决定是否丢弃");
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
        boolean equip = !leave && item.type == Goods.Type.TOOL;
        boolean part = !leave && item.part != null;
        var b =
                new RaidBoard(
                        player,
                        ui,
                        vanilla,
                        leave ? "确定放弃？" : part ? "现场改装" : equip ? "取用或丢弃" : "确认丢弃",
                        "行动中不会暂停 · 此操作无法撤销",
                        "携行 " + pack.size() + " 件");
        String text = leave ? "损失带入配装和本局物资" : "丢弃后无法拾回";
        b.info(
                leave ? "redstone_torch" : item.icon,
                leave ? "放弃行动" : item.title,
                equip || part ? item.use : text);
        if (part) {
            b.info(
                    "bundle",
                    "保留或消耗",
                    "保留可在撤离后出售，价值 " + item.sale + " 战备",
                    "成功消耗 1 件，失败不扣。两次改装间隔 2 秒");
            b.primary(
                    item.icon,
                    "消耗 1 件 · " + item.part.title,
                    item.part.detail,
                    () ->
                            RaidWorkshop.use(
                                    session, session.runners.get(player.getUUID()), index, item));
        }
        if (equip) {
            b.info("bundle", "取用说明", "快捷栏第 6 格 · 仍占携行容量", "打开容器或携行袋即收回", "用掉的道具不能带出，异能道具可带出");
            b.primary(
                    item.icon,
                    "临时装备",
                    "收回后仍可撤离入库",
                    () -> {
                        var member = session.runners.get(player.getUUID());
                        if (member != null) session.belt.take(member, index, item);
                    });
        }
        b.back(() -> bag(session, false));
        Runnable destroy =
                () -> {
                    if (engine.active(player) != session) return;
                    if (leave)
                        session.end(
                                player.getUUID(),
                                RaidRun.Report.lost(RaidRun.Outcome.ABANDONED, "主动放弃 · 行动物资遗失"));
                    else {
                        session.containers.discard(player, pack, index, item);
                        bag(session, false);
                    }
                };
        if (equip || part) b.add(51, "red_concrete", "确认丢弃", text, WARN, false, destroy);
        else b.danger(leave ? "确认放弃" : "确认丢弃", text, destroy);
        b.close();
        b.send();
    }
}
