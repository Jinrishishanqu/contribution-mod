package cn.contribution.raid;

import static cn.contribution.raid.RaidFrame.Tone.*;

import cn.contribution.raid.RaidPages.Page;
import cn.contribution.raid.world.RaidLayout.Kind;
import cn.contribution.raid.world.RaidLayout.Site;
import cn.contribution.raid.world.RaidLayout.Theme;

/** The same map brief is available before launch and as an actionable field notebook. */
final class RaidFieldGuide {
    private final RaidPages menu;
    private final RaidSession session;
    private final RaidSession.Runner member;

    RaidFieldGuide(RaidPages menu, RaidSession session) {
        this.menu = menu;
        this.session = session;
        member = session == null ? null : session.runners.get(menu.player.getUUID());
    }

    void show(Theme theme, Runnable back) {
        boolean live = session != null;
        if (live && (member == null || session != menu.engine.active(menu.player))) return;
        var summary = theme.field().size() + " · " + theme.approach();
        String title = theme.title + " · 场地简报";
        var b =
                live
                        ? new RaidBoard(
                                menu.player,
                                menu.ui,
                                menu.vanilla,
                                title,
                                summary,
                                "剩余 " + (RaidMission.LIMIT - session.elapsed) / 20 + " 秒")
                        : menu.base(Page.MAP, title, summary);
        if (live) b.close();
        b.info(
                theme.icon,
                "行进建议",
                theme.approach(),
                theme.field().advice(),
                "前哨运输箱有"
                        + RaidPart.transport(theme).title
                        + " · "
                        + RaidPart.transport(theme).part.title,
                "聚落黄座桶的主格算寻珍，主控柜在核心区");
        b.card(
                "crying_obsidian",
                "停机取证",
                live ? session.mission.step() : RaidObjective.rule(theme),
                GOLD,
                live && !session.mission.offline()
                        ? () -> session.follow(member, RaidRoute.CORE)
                        : null,
                RaidObjective.rule(theme),
                "核心纪念品 · " + RaidMission.coreRelic(theme).title,
                live ? "点击追踪尚未完成的步骤" : "停机并非撤离前提");
        b.card(
                "writable_book",
                live ? "本局敌人" : "敌人图鉴",
                live ? session.mission.cast.boss().title : "3 名首领 · 8 种精英",
                GOLD,
                () -> roster(theme, () -> show(theme, back)),
                live ? "西电 · " + session.mission.cast.west().title : RaidCast.candidates(theme),
                live ? "东电 · " + session.mission.cast.east().title : "每局抽取一名首领和两名不同精英",
                "查看对策和遗物，战斗中打开面板仍会受到伤害");
        for (int side : new int[] {-1, 1}) {
            var at = find(Kind.CONTROL, side);
            boolean open = live && session.mission.controlled(side);
            b.card(
                    "target",
                    (side < 0 ? "西" : "东") + theme.control(),
                    open ? "已启动" : theme.effect(),
                    open ? JADE : NORMAL,
                    open ? null : track(at),
                    theme.effect(),
                    live ? "点击追踪靶子" : "靠近靶子右键启动");
        }
        for (int i = 1; i <= 2; i++) {
            var site = find(Kind.POWER, i);
            boolean open = live && (session.mission.power() & i) != 0;
            b.card(
                    "lodestone",
                    i == 1 ? "西侧电源" : "东侧电源",
                    open ? "已接通" : theme.gates().get(i).name(),
                    open ? JADE : NORMAL,
                    open ? null : track(site),
                    "通电后开放" + theme.gates().get(i).name(),
                    theme == Theme.GROVE ? "沿树台的任意一道楼梯登上五格高的平台" : "右键磁石通电，留意精英和增援");
        }
        for (var gate : theme.gates()) {
            int id = gate.value();
            boolean available = id == 0 || live && session.mission.enabled(gate);
            String mark =
                    switch (id) {
                        case 0 -> "绿环 · 常开";
                        case 1 -> "蓝色单柱 · 西电";
                        default -> "金色双柱 · 东电";
                    };
            var target = live ? session.ground.layout().exit(id) : null;
            String hint = mark;
            if (live && available)
                hint =
                        "可撤离 · 约"
                                + session.mission.walking(
                                        target,
                                        menu.player.getX() - session.ground.x() - .5,
                                        menu.player.getZ() - session.ground.z() - .5)
                                + " 格";
            b.card(
                    "emerald_block",
                    gate.name(),
                    hint,
                    available ? JADE : QUIET,
                    available ? track(target) : track(find(Kind.POWER, id)),
                    mark,
                    "绿垫内" + RaidMission.hold(gate),
                    live ? (available ? "点击追踪出口" : "点击追踪所需电源") : "点亮一侧电源即可打开对应出口");
        }
        b.info(
                "compass",
                "看懂导航",
                "箭头指路 · 指南针指终点",
                "撤离时按估算步行路程选择可用出口",
                "按剩余路程提前提醒撤离，至少预留 90 秒",
                "预估不含战斗和等待，屋顶与临时捷径可能改变实际走法",
                "蓄力时集中攻击可打断，躲到墙后可避开技能");
        b.back(back);
        if (live) {
            b.primary("emerald_block", "最近出口", "自动选择可用出口", () -> session.navigate(member, null));
            b.secondary("bundle", "携行袋", "查看已搜物资", () -> menu.bag(session, false));
        } else {
            var all = Theme.values();
            int index = theme.ordinal();
            b.add(
                    46,
                    "arrow",
                    "上一页",
                    "",
                    NORMAL,
                    false,
                    () -> show(all[Math.floorMod(index - 1, all.length)], back));
            b.add(
                    52,
                    "arrow",
                    "下一页",
                    "",
                    NORMAL,
                    false,
                    () -> show(all[(index + 1) % all.length], back));
            if (menu.engine.parties.find(menu.player.getUUID()) == null) {
                b.primary(
                        theme.icon,
                        "选这张图",
                        theme.title,
                        () -> {
                            menu.ui.select(menu.player, theme);
                            menu.home();
                        });
            }
        }
        b.send();
    }

    private void roster(Theme theme, Runnable back) {
        boolean live = session != null;
        if (live && (member == null || session != menu.engine.active(menu.player))) return;
        var caption =
                live ? "点击卡片追踪目标 · 首领守西台，两名精英共守东台 · 战斗不会暂停" : "每局随机 1 名首领、2 名不同精英 · 点击头像看打法和遗物";
        var b =
                live
                        ? new RaidBoard(
                                menu.player, menu.ui, menu.vanilla, "本局敌人", caption, theme.title)
                        : menu.base(Page.MAP, "敌人图鉴 · " + theme.title, caption);
        if (live) b.close();
        if (live) {
            for (var foe : session.mission.cast.present()) combatant(b, foe);
        } else {
            for (var foe : RaidCast.roster(theme)) {
                var opening = foe.opener;
                var attacks =
                        foe.boss()
                                ? opening.title + " / " + foe.finisher.title
                                : opening.title + " · " + opening.effect.label;
                b.card(
                        RaidArt.face(foe),
                        foe.heading(),
                        attacks,
                        foe.boss() ? GOLD : NORMAL,
                        () -> profile(foe, back),
                        foe.firstMove,
                        RaidPursuit.pace(foe).label + " · 生命 " + foe.hp(1),
                        foe.mechanic(),
                        "点击查看对策与遗物");
            }
        }
        b.back(back);
        b.send();
    }

    private Site find(Kind kind, int value) {
        if (session == null) return null;
        for (var s : session.ground.layout().sites().values())
            if (s.kind() == kind && s.value() == value) return s;
        throw new IllegalArgumentException("Missing objective " + kind + "/" + value);
    }

    private Runnable track(Site site) {
        if (site == null) return null;
        return () -> {
            if (menu.engine.active(menu.player) == session) session.navigate(member, site);
        };
    }

    /** The lobby is safe to browse. Each detail has its own route back to the same field. */
    private void profile(RaidThreat foe, Runnable back) {
        var all = RaidCast.roster(foe.theme);
        int index = all.indexOf(foe);
        var b =
                menu.base(
                        Page.MAP,
                        foe.title,
                        foe.theme.title + " · 敌人图鉴 " + (index + 1) + "/" + all.size());
        var keepsake = foe.relic;
        b.card(
                RaidArt.face(foe),
                foe.heading(),
                RaidPursuit.pace(foe).label,
                foe.boss() ? GOLD : NORMAL,
                null,
                foe.mechanic(),
                "单人生命 " + foe.hp(1) + " · 每多一人加 " + (foe.hp(2) - foe.hp(1)),
                "单人打断 " + foe.stagger(1) + " · 每多一人加 " + (foe.stagger(2) - foe.stagger(1)),
                tempo(foe),
                foe.boss() ? "半血后进入第二阶段" : "另一名精英倒下后出招加快");
        b.info(
                "target",
                "招式与应对",
                "趁蓄力集中攻击可打断",
                attack(foe.opener),
                foe.opener.shape.dodge,
                foe.boss() ? attack(foe.finisher) : "近身攻击",
                foe.boss() ? foe.finisher.shape.dodge : "看到短弧，移出正面或退后",
                "以实际亮区为准，连招分段打断");
        b.card(
                keepsake.icon,
                keepsake.title,
                "回收 " + keepsake.sale + " 战备点",
                JADE,
                null,
                keepsake.use,
                foe.boss() ? "本局首领倒下后取核心区西台" : "两名精英都倒下后取核心区东台",
                foe.boss() ? "每名首领有自己的遗物" : "同地图精英共同守一件遗物",
                "全场一份，开桶取物后成功撤离才入库");
        b.back(() -> roster(foe.theme, back));
        b.add(
                46,
                "arrow",
                "上一位",
                "",
                NORMAL,
                false,
                () -> profile(all.get(Math.floorMod(index - 1, all.size())), back));
        b.add(
                52,
                "arrow",
                "下一位",
                "",
                NORMAL,
                false,
                () -> profile(all.get((index + 1) % all.size()), back));
        b.send();
    }

    /** During a raid the single click is reserved for navigation. No extra modal page. */
    private void combatant(RaidBoard b, RaidThreat foe) {
        boolean west = foe == session.mission.cast.west();
        var relic = find(Kind.TROPHY, foe.boss() ? 1 : 2);
        boolean taken = session.mission.opened(relic.at());
        boolean unlocked = session.mission.unlocked(relic);
        boolean down = session.mission.down(foe);
        var side = foe.boss() ? "核心区" : west ? "西电" : "东电";
        var label = side + " · " + (down ? "已击败" : RaidPursuit.pace(foe).label);
        Site destination =
                taken
                        ? null
                        : unlocked || foe.boss()
                                ? relic
                                : down ? null : find(Kind.POWER, west ? 1 : 2);
        if (destination != null && session.mission.opened(destination.at())) destination = null;
        String state =
                taken
                        ? "已取走"
                        : unlocked
                                ? "可取"
                                : foe.boss()
                                        ? "击败后可取"
                                        : "精英 " + session.mission.elitesDown() + "/2";
        String action =
                destination == null
                        ? (down ? "查阅另一名守卫的状态" : "电源已接通")
                        : destination == relic ? (foe.boss() ? "点击追踪西台" : "点击追踪东台") : "点击追踪" + side;
        b.card(
                RaidArt.face(foe),
                foe.heading(),
                label,
                taken ? QUIET : unlocked ? JADE : foe.boss() ? GOLD : NORMAL,
                track(destination),
                foe.mechanic(),
                foe.opener.cue(),
                foe.boss() ? foe.finisher.cue() : "近身短弧 · 退后或移到侧面",
                "初始生命 "
                        + session.guards.startingHealth(foe)
                        + " · 打断 "
                        + session.guards.stagger(foe),
                tempo(foe),
                foe.relic.title + " · " + state,
                taken ? "本场不再补货" : action);
    }

    private static String attack(RaidStrike spell) {
        String sign = spell.gesture.isEmpty() ? "" : " · " + spell.gesture;
        return spell.title + sign + " · " + spell.damage + " 点 · " + spell.effect.label;
    }

    private String tempo(RaidThreat foe) {
        return "蓄力 " + seconds(foe.windup()) + " 秒 · 间隔 " + seconds(foe.cooldown()) + " 秒";
    }

    private String seconds(int ticks) {
        return ticks % 20 == 0 ? Integer.toString(ticks / 20) : Float.toString(ticks / 20f);
    }
}
