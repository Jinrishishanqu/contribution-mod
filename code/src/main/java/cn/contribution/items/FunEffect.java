package cn.contribution.items;

import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

import java.util.random.RandomGenerator;

/** One private burst. There is no delayed task, entity, per-player session or broadcast. */
record FunEffect(
        String text,
        int color,
        SimpleParticleType particle,
        Holder<SoundEvent> sound,
        float pitch,
        Pattern pattern) {
    enum Pattern {
        SPARKS,
        RING,
        STAR,
        MAJOR,
        MINOR,
        HEART,
        LOOP
    }

    private static final String[] NOTES = {"宫", "商", "角", "徵", "羽"};
    private static final float[] PITCHES = {0.75f, 0.841f, 0.945f, 1.124f, 1.262f};

    static FunEffect draw(
            FunItems.Entry item, boolean sneak, RandomGenerator random, PocketTools.Pose player) {
        String title = item.name() + " · ";
        return switch (item.key()) {
            case "sugar_die" -> {
                int a = random.nextInt(1, 7);
                int b = sneak ? random.nextInt(1, 7) : 0;
                String roll = sneak ? a + " + " + b + " = " + (a + b) : a + " 点";
                yield new FunEffect(
                        title + roll,
                        0xBAE7FF,
                        ParticleTypes.WAX_OFF,
                        SoundEvents.NOTE_BLOCK_XYLOPHONE,
                        .8f + .1f * a,
                        Pattern.SPARKS);
            }
            case "sun_coin" -> {
                boolean a = random.nextBoolean();
                boolean b = sneak && random.nextBoolean();
                boolean c = sneak && random.nextBoolean();
                boolean sun = sneak ? (a && b) || (a && c) || (b && c) : a;
                String toss =
                        sneak
                                ? face(a) + " " + face(b) + " " + face(c) + " · " + face(sun) + "面胜"
                                : face(sun) + "面";
                yield new FunEffect(
                        title + toss,
                        sun ? 0xFFD276 : 0xA9C7FF,
                        sun ? ParticleTypes.SMALL_FLAME : ParticleTypes.END_ROD,
                        SoundEvents.NOTE_BLOCK_BELL,
                        sun ? 1.25f : .85f,
                        Pattern.SPARKS);
            }
            case "star_prism" ->
                    new FunEffect(
                            title + (sneak ? "双色星芒" : "流光环"),
                            0xD4BAFF,
                            random.nextBoolean() ? ParticleTypes.GLOW : ParticleTypes.CHERRY_LEAVES,
                            SoundEvents.NOTE_BLOCK_PLING,
                            sneak ? 1.4f : 1.1f,
                            sneak ? Pattern.STAR : Pattern.RING);
            case "wind_chime" -> {
                int note = random.nextInt(NOTES.length);
                yield new FunEffect(
                        title + NOTES[note] + (sneak ? " · 小三和弦" : " · 大三和弦"),
                        0x86E6CC,
                        ParticleTypes.NOTE,
                        SoundEvents.NOTE_BLOCK_CHIME,
                        PITCHES[note],
                        sneak ? Pattern.MINOR : Pattern.MAJOR);
            }
            case "heart_box" ->
                    new FunEffect(
                            title + (sneak ? "无限" : "心动"),
                            0xff98b3,
                            ParticleTypes.CHERRY_LEAVES,
                            SoundEvents.NOTE_BLOCK_CHIME,
                            sneak ? 1.3f : 1.1f,
                            sneak ? Pattern.LOOP : Pattern.HEART);
            default -> PocketTools.use(item, sneak, random, player);
        };
    }

    private static String face(boolean sun) {
        return sun ? "日" : "月";
    }

    void show(ServerPlayer player, RandomGenerator random) {
        player.sendOverlayMessage(Component.literal(text).withColor(color));
        play(player, pitch, random);
        if (pattern == Pattern.MAJOR || pattern == Pattern.MINOR) {
            play(player, pitch * (pattern == Pattern.MAJOR ? 1.25992f : 1.18921f), random);
            play(player, pitch * 1.49831f, random);
        }
        Vec3 forward = player.getLookAngle();
        Vec3 center = player.getEyePosition().add(forward.scale(1.25));
        if (pattern == Pattern.RING
                || pattern == Pattern.STAR
                || pattern == Pattern.HEART
                || pattern == Pattern.LOOP) {
            // Derive the horizontal axis from yaw so looking straight up still draws a circle.
            Vec3 right = Vec3.directionFromRotation(0, player.getYRot() + 90);
            Vec3 up = right.cross(forward).normalize();
            for (int i = 0; i < 8; i++) {
                double angle = Math.PI * i / 4;
                boolean inner = pattern == Pattern.STAR && (i & 1) != 0;
                double radius = inner ? .12 : .29;
                double x = radius * Math.cos(angle), y = radius * Math.sin(angle);
                if (pattern == Pattern.HEART) {
                    x = .36 * Math.pow(Math.sin(angle), 3);
                    y =
                            .021
                                    * (13 * Math.cos(angle)
                                            - 5 * Math.cos(2 * angle)
                                            - 2 * Math.cos(3 * angle)
                                            - Math.cos(4 * angle));
                } else if (pattern == Pattern.LOOP) {
                    x = .4 * Math.sin(angle);
                    y = .17 * Math.sin(2 * angle);
                }
                var point = center.add(right.scale(x)).add(up.scale(y));
                player.level()
                        .sendParticles(
                                player,
                                inner ? ParticleTypes.END_ROD : particle,
                                false,
                                false,
                                point.x,
                                point.y,
                                point.z,
                                1,
                                0,
                                0,
                                0,
                                0);
            }
        } else {
            player.level()
                    .sendParticles(
                            player,
                            particle,
                            false,
                            false,
                            center.x,
                            center.y - .17,
                            center.z,
                            4,
                            .1,
                            .04,
                            .1,
                            .015);
        }
    }

    private void play(ServerPlayer player, float note, RandomGenerator random) {
        player.connection.send(
                new ClientboundSoundPacket(
                        sound,
                        SoundSource.PLAYERS,
                        player.getX(),
                        player.getY(),
                        player.getZ(),
                        .16f,
                        note,
                        random.nextLong()));
    }
}
