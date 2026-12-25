package cn.contribution.items;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.random.RandomGenerator;

/** Server-thread snapshots taken only on use. Nothing is attached to a world, chunk or item. */
final class PocketTools {
    private PocketTools() {}

    private record Mark(Object dimension, BlockPos pos) {}

    private record Start(long nanos, int tick) {}

    private static final Map<UUID, Mark> marks = new HashMap<>();
    private static final Map<UUID, Start> timers = new HashMap<>();
    private static final String[] directions = {"南", "西南", "西", "西北", "北", "东北", "东", "东南"};
    private static final String[] hands = {"石头", "布", "剪刀"};
    private static final String[] palettes = {
        "深板岩 · 凝灰岩 · 氧化铜",
        "红砖 · 花岗岩 · 红树木",
        "白桦木 · 砂岩 · 方解石",
        "云杉木 · 泥砖 · 缠根泥土",
        "黑石 · 玄武岩 · 紫水晶",
        "诡异木 · 海晶石 · 暗海晶石",
        "樱花木 · 粉色陶瓦 · 骨块",
        "安山岩 · 黄色混凝土 · 黑色混凝土"
    };
    private static final String[] accents = {
        "末地烛 · 紫水晶簇",
        "铜活板门 · 灯笼",
        "蓝色玻璃 · 海晶灯",
        "荧石 · 蜂蜜块",
        "杜鹃花叶 · 垂根",
        "灵魂灯笼 · 铁链",
        "蘑菇柄 · 赭黄蛙明灯",
        "白色旗帜 · 营火"
    };
    private static final String[] notes = {"低音 Do", "Re", "Mi", "Fa", "Sol", "La", "Si", "高音 Do"};
    private static final float[] pitch = {
        .7071f, .7937f, .8909f, .9439f, 1.0595f, 1.1892f, 1.3348f, 1.4142f
    };

    static void forget(UUID id) {
        marks.remove(id);
        timers.remove(id);
    }

    static void clear() {
        marks.clear();
        timers.clear();
    }

    static String measure(UUID id, Object dimension, BlockPos pos, boolean reset) {
        if (reset) {
            marks.remove(id);
            return "起点已清除";
        }
        Mark from = marks.get(id);
        if (from == null || !from.dimension().equals(dimension)) {
            marks.put(id, new Mark(dimension, pos.immutable()));
            return (from == null ? "起点 " : "切换维度，重设起点 ") + pos.toShortString();
        }
        BlockPos d = pos.subtract(from.pos());
        return String.format(
                Locale.ROOT,
                "ΔXYZ %s · 直线 %.2f 格",
                d.toShortString(),
                Math.sqrt(d.distSqr(BlockPos.ZERO)));
    }

    static String watch(UUID id, long nanos, int tick, boolean reset) {
        if (reset) {
            timers.remove(id);
            return "已清零";
        }
        Start from = timers.putIfAbsent(id, new Start(nanos, tick));
        if (from == null) return "开始计时，再按读数";
        return String.format(
                Locale.ROOT,
                "%.2f 秒 · %d 游戏刻",
                (nanos - from.nanos()) / 1e9,
                Integer.toUnsignedLong(tick - from.tick()));
    }

    static String chunk(BlockPos p, boolean edges) {
        int x = Math.floorMod(p.getX(), 16), z = Math.floorMod(p.getZ(), 16);
        return edges
                ? "西 " + x + " · 东 " + (15 - x) + " · 北 " + z + " · 南 " + (15 - z)
                : "区块 "
                        + Math.floorDiv(p.getX(), 16)
                        + ", "
                        + Math.floorDiv(p.getZ(), 16)
                        + " · 局部 XZ "
                        + x
                        + ", "
                        + z;
    }

    static String play(int a, int b) {
        return hands[a]
                + " 对 "
                + hands[b]
                + " · "
                + switch (Math.floorMod(a - b, 3)) {
                    case 0 -> "平局";
                    case 1 -> "你赢了";
                    default -> "对手胜";
                };
    }

    record Pose(UUID id, Object dimension, BlockPos pos, int tick, float yaw, float pitch) {
        static Pose of(ServerPlayer player) {
            return new Pose(
                    player.getUUID(),
                    player.level().dimension(),
                    player.blockPosition(),
                    player.level().getServer().getTickCount(),
                    player.getYRot(),
                    player.getXRot());
        }
    }

    static FunEffect use(FunItems.Entry entry, boolean sneak, RandomGenerator random, Pose player) {
        float angle = player.pitch();
        String prefix = entry.name() + " · ";
        if (entry.key().equals("reed_pipe")) {
            int index = Math.clamp((int) Math.floor((90 - angle) / 22.5), 0, 7);
            return new FunEffect(
                    prefix + notes[index] + (sneak ? " · 木音" : " · 铃音"),
                    0x86e6cc,
                    ParticleTypes.NOTE,
                    sneak ? SoundEvents.NOTE_BLOCK_XYLOPHONE : SoundEvents.NOTE_BLOCK_CHIME,
                    pitch[index],
                    FunEffect.Pattern.SPARKS);
        }
        String result =
                switch (entry.key()) {
                    case "fold_rule" ->
                            measure(player.id(), player.dimension(), player.pos(), sneak);
                    case "pocket_watch" ->
                            watch(player.id(), System.nanoTime(), player.tick(), sneak);
                    case "chunk_dial" -> chunk(player.pos(), sneak);
                    case "hand_game" ->
                            (sneak ? "随机 · " : "")
                                    + play(
                                            sneak
                                                    ? random.nextInt(3)
                                                    : angle < -20 ? 2 : angle > 20 ? 1 : 0,
                                            random.nextInt(3));
                    case "palette_fan" -> {
                        String[] choices = sneak ? accents : palettes;
                        yield choices[random.nextInt(choices.length)];
                    }
                    case "wind_rose" ->
                            sneak
                                    ? "面向 "
                                            + directions[
                                                    Math.floorMod(
                                                            Math.round(player.yaw() / 45f), 8)]
                                    : "试试向"
                                            + directions[random.nextInt(8)]
                                            + "走 "
                                            + (128 << random.nextInt(5))
                                            + " 格";
                    default -> throw new IllegalArgumentException("Unknown fun item");
                };
        return new FunEffect(
                prefix + result,
                sneak ? 0xffcc82 : 0x9dedff,
                ParticleTypes.WAX_OFF,
                SoundEvents.NOTE_BLOCK_PLING,
                sneak ? .9f : 1.15f,
                FunEffect.Pattern.SPARKS);
    }
}
