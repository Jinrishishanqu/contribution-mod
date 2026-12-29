package cn.contribution.raid;

import cn.contribution.raid.RaidSession.Runner;

/**
 * Resolve against the current arena, then debit exactly one real stack, all on the server thread.
 */
final class RaidWorkshop {
    private RaidWorkshop() {}

    static void use(RaidSession game, Runner m, int index, Goods item) {
        if (m == null
                || item == null
                || item.part == null
                || !game.live
                || game.engine.active(m.player) != game) return;
        if (m.nextWork > game.elapsed) {
            game.message(m, "还在收拾工具 · 零件未消耗");
            return;
        }
        Runnable action = prepare(game, m, item.part);
        if (action == null) return;
        if (!game.containers.discard(m.player, m.bag, index, item)) {
            game.message(m, "该格已变化 · 零件未消耗");
            return;
        }
        m.nextWork = game.elapsed + 40;
        m.bag.spent(item);
        action.run();
    }

    private static Runnable prepare(RaidSession game, Runner m, RaidPart part) {
        var p = m.player;
        return switch (part) {
            case PASS -> {
                if (m.bag.evacuation() > 0 || m.bag.stub() || m.bag.grace() > 0) {
                    game.message(m, "请在读秒前准备一张存根 · 不可重复办理");
                    yield null;
                }
                yield () -> {
                    m.bag.prime(part);
                    game.message(m, "存根已备好 · 同一绿垫累计可离开 5 秒");
                };
            }
            case BYPASS -> {
                if (m.bag.bypass()
                        || game.targets.power().stream()
                                .noneMatch(s -> !game.mission.opened(s.at()))) {
                    game.message(m, "已备接线或全场已通电 · 未消耗");
                    yield null;
                }
                yield () -> {
                    m.bag.prime(part);
                    game.message(m, "已备旁路 · 下次亲自通电不招增援");
                };
            }
            case SCAN -> {
                double x = p.getX() - game.ground.x() - .5, z = p.getZ() - game.ground.z() - .5;
                var target = game.mission.scan(x, z);
                if (target == null || game.mission.retreat(game.elapsed, x, z)) {
                    game.message(m, "附近没有目标或已到返程时间 · 未消耗");
                    yield null;
                }
                var first = game.mission.sample(target.site());
                yield () -> {
                    game.navigate(m, target.site());
                    game.message(
                            m,
                            "已指向"
                                    + target.site().name()
                                    + " · "
                                    + first.title
                                    + "等 · 全桶可售 "
                                    + target.sale());
                };
            }
            case DRILL -> game.fieldworks.pressureDrill(m);
            case ARROWS -> {
                Runnable reload = RaidSupplies.arrows(game, m, 6);
                if (reload == null) yield null;
                yield () -> {
                    reload.run();
                    game.message(m, "改装完成 · 箭槽补入 6 支");
                };
            }
            case SNARE -> game.powers.snare(m);
        };
    }
}
