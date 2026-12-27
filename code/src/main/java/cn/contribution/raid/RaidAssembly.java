package cn.contribution.raid;

import static cn.contribution.raid.RaidFrame.Tone.*;

import cn.contribution.raid.RaidParties.Room;
import cn.contribution.raid.world.RaidLayout.Theme;

import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/** Lobby views. A member first joins, then accepts the displayed risk for this roster. */
final class RaidAssembly {
    private final RaidPages pages;
    private final RaidConsole ui;
    private final RaidEngine engine;
    private final RaidParties parties;
    private final ServerPlayer viewer;
    private final UUID id;
    private final RaidAccount account;

    RaidAssembly(RaidPages pages, RaidConsole ui, ServerPlayer player, RaidAccount account) {
        this.pages = pages;
        this.ui = ui;
        this.engine = ui.engine;
        this.parties = engine.parties;
        this.viewer = player;
        this.id = player.getUUID();
        this.account = account;
    }

    private String name(UUID member) {
        var user = engine.player(member);
        return user == null ? "离线" : user.getGameProfile().name();
    }

    void show() {
        var room = parties.find(id);
        if (room == null) list(0);
        else roster(room);
    }

    private void list(int requested) {
        var rooms = parties.open();
        int index = Math.clamp(requested, 0, Math.max(0, (rooms.size() - 1) / 8));
        var theme = ui.theme(viewer);
        var map = theme == null ? "随机地图" : theme.title;
        var board = pages.base(RaidPages.Page.HOME, "多人集结", "先选地图再建队 · 加入后仍需本人确认 · 每队 2 至 6 人");
        board.card(
                "shield",
                "创建合作队",
                map,
                JADE,
                () -> create(theme, false),
                "同起点，无队友伤害",
                "共用供电与撤离口，物资先到先得");
        board.card(
                "iron_sword",
                "创建争夺局",
                engine.pvp() ? map : "本服未启用对战",
                WARN,
                engine.pvp() ? () -> create(theme, true) : null,
                "分散入场，可互相攻击",
                "全员独立撤离，失败损失配装");
        for (int i = index * 8; i < Math.min(rooms.size(), (index + 1) * 8); i++) {
            Room room = rooms.get(i);
            board.card(
                    room.contested() ? "iron_sword" : "shield",
                    room.mode() + " · " + name(room.host()),
                    room.mapName() + "  " + room.members().size() + "/6",
                    room.contested() ? WARN : JADE,
                    () -> join(room),
                    room.contested() ? "加入争夺，允许互相攻击" : "加入合作，一起出发",
                    "加入不会立即扣留战备");
        }
        if (rooms.isEmpty()) board.info("lantern", "暂无队伍", "创建队伍等待其他玩家");
        if (index > 0) board.add(46, "arrow", "上页", "上一批队伍", NORMAL, false, () -> list(index - 1));
        if ((index + 1) * 8 < rooms.size())
            board.add(52, "arrow", "下页", "下一批队伍", NORMAL, false, () -> list(index + 1));
        board.back(pages::home);
        board.primary("clock", "刷新列表", "查看新队伍", this::show);
        board.send();
    }

    private void create(Theme theme, boolean contested) {
        if (!engine.available(viewer)
                || contested && !engine.pvp()
                || !parties.create(id, theme, contested, engine.now()))
            RaidEngine.tell(viewer, "目前不能创建该队伍");
        show();
    }

    private void join(Room view) {
        if (engine.available(viewer) && parties.join(id, view, engine.now()))
            engine.changed(view, id, name(id) + " 加入，所有队员需重新准备");
        else RaidEngine.tell(viewer, "队伍已经变化，请重新选择");
        show();
    }

    private void roster(Room room) {
        boolean leader = room.ledBy(id);
        boolean ready = room.ready().containsKey(id);
        String mode = room.contested() ? "争夺 · 可互相攻击" : "合作 · 无队友伤害";
        var b =
                pages.base(
                        RaidPages.Page.HOME,
                        "集结队伍",
                        mode + " · " + room.mapName() + " · " + room.members().size() + "/6");
        b.card(
                room.contested() ? "iron_sword" : "shield",
                mode,
                room.mapName(),
                room.contested() ? WARN : JADE,
                null,
                room.contested() ? "分散入场 · 各自撤离" : "共同入场 · 分别撤离",
                "战利品由首位搜到的玩家带走");
        b.card(
                "bundle",
                "我的配装",
                account.kit().title(),
                GOLD,
                () -> pages.show(RaidPages.Page.KIT, 0),
                "交易或修改配装自动取消准备");
        b.card(
                "redstone_torch",
                "失败损失",
                "遗失本次配装和战利品",
                WARN,
                null,
                "阵亡、超时、离场或掉线",
                "准备有效 2 分钟，成员变化需重签");
        for (var p : room.members()) {
            boolean voted = room.ready().containsKey(p);
            b.card(
                    room.ledBy(p) ? "golden_helmet" : voted ? "lime_dye" : "gray_dye",
                    name(p) + (p.equals(id) ? " · 我" : ""),
                    room.ledBy(p) ? "队长 · 负责出发" : voted ? "已准备" : "等待确认",
                    voted ? JADE : NORMAL,
                    null);
        }
        b.back(pages::home);
        b.secondary(
                "oak_door",
                leader ? "解散队伍" : "离开队伍",
                "不会扣留战备",
                () -> {
                    engine.disbandOrLeave(id);
                    show();
                });
        if (leader) {
            if (room.canStart())
                b.primary("campfire", "核对出发", "所有成员已准备", () -> confirm(room, true));
            else
                b.primary(
                        "clock",
                        "等待成员",
                        room.members().size() == 1 ? "等待其他玩家加入" : "仍有成员未准备",
                        this::show);
        } else if (ready)
            b.primary(
                    "gray_dye",
                    "取消准备",
                    "取消本人的出击许可",
                    () -> {
                        if (parties.unready(id)) engine.changed(room, id, name(id) + " 取消准备");
                        show();
                    });
        else b.primary("lime_dye", "准备出击", "查看本次风险", () -> confirm(room, false));
        b.send();
        ui.watch(viewer, this::show);
    }

    private void confirm(Room room, boolean leader) {
        var b =
                pages.base(
                        RaidPages.Page.HOME,
                        leader ? "确认全队出发" : "确认准备",
                        room.mapName()
                                + " · "
                                + room.mode()
                                + " · "
                                + (room.contested() ? "玩家互相攻击" : "无队友伤害"));
        b.card(
                "redstone_torch",
                "风险确认",
                account.kit().risk(),
                WARN,
                null,
                "阵亡、放弃、掉线、超时遗失配装与战利品",
                "重购价只作参考，不另扣战备点",
                leader ? "确认后将开始装配地图" : "确认后 2 分钟内队长可以带你出发");
        b.info(
                "campfire",
                "本局成员",
                room.members().size() + " 人",
                room.members().stream().map(this::name).toArray(String[]::new));
        b.info(
                "compass",
                "个人路线",
                ui.route(viewer).title,
                room.contested() ? "争夺局各自行动" : "合作巡检优先分开找箱，仍由先到的人领取",
                "入场后可以用指南针改道");
        if (account.kit().items().isEmpty()) b.info("stone_sword", "免费巡检包", "没有额外装备损失");
        for (var item : account.kit().items()) b.info(item.icon, item.title, "携带 1 件", item.use);
        b.back(this::show);
        String title = leader ? "确认全队出发" : "确认准备";
        Runnable accept = () -> submit(room, leader);
        if (room.contested()) b.danger(title, "允许玩家互相攻击", accept);
        else b.primary("lime_concrete", title, "合作行动", accept);
        b.send();
        ui.watch(viewer, this::show);
    }

    private void submit(Room seen, boolean leader) {
        if (!engine.available(viewer) || !RaidGear.empty(viewer)) {
            RaidEngine.tell(viewer, "请先清空背包与装备栏，等待账本就绪");
        } else if (leader) {
            var expected = parties.deployment(id, seen, account.revision(), engine.now());
            if (!expected.isEmpty()) {
                var players = new ArrayList<ServerPlayer>();
                for (var member : seen.members()) {
                    var user = engine.player(member);
                    if (user == null) {
                        show();
                        return;
                    }
                    players.add(user);
                }
                var theme =
                        seen.theme() == null
                                ? Theme.values()[
                                        ThreadLocalRandom.current().nextInt(Theme.values().length)]
                                : seen.theme();
                engine.launch(players, expected, theme, seen.contested());
                if (parties.find(id) == null) return;
            } else RaidEngine.tell(viewer, "准备已变化，请重新核对");
        } else if (parties.ready(id, seen, account.revision(), engine.now())) {
            engine.changed(seen, id, name(id) + " 已准备");
        } else RaidEngine.tell(viewer, "队伍已变化，请重新核对");
        show();
    }
}
