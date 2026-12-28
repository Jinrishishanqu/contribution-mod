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
                "普通物资遍布前哨与外围据点，主控柜集中在核心区");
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
        enemy(b, RaidThreat.boss(theme));
        enemy(b, RaidThreat.elite(theme));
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

    private void enemy(RaidBoard b, RaidThreat enemy) {
        var site = find(Kind.TROPHY, enemy.boss() ? 1 : 2);
        boolean taken = site != null && session.mission.opened(site.at());
        boolean unlocked = site != null && session.mission.unlocked(site);
        String hint =
                enemy.boss()
                        ? enemy.opener.title + " / " + enemy.finisher.title
                        : "两名 · " + enemy.opener.title;
        if (unlocked) hint = taken ? "遗物已取" : "遗物可取";
        else if (site != null && !enemy.boss())
            hint = "已击败 " + session.mission.elitesDown() + "/2 · " + enemy.opener.title;
        b.card(
                RaidArt.face(enemy),
                (enemy.boss() ? "首领 · " : "精英 · ") + enemy.title,
                hint,
                unlocked ? JADE : WARN,
                taken || (!enemy.boss() && !unlocked) ? null : track(site),
                enemy.opener.cue(),
                enemy.boss() ? enemy.finisher.cue() : "两侧电源各有一名精英",
                "遗物 · " + enemy.relic.title + " · 核心" + (enemy.boss() ? "西台" : "东台"),
                enemy.mechanic());
    }
}
