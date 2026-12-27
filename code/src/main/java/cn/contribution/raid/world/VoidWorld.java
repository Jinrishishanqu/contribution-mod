package cn.contribution.raid.world;

import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.FlatLevelSource;

import java.util.Set;

/** Refuse to stamp the raid lobby into a regular save, even if someone copied a marker. */
public final class VoidWorld {
    private VoidWorld() {}

    public static boolean empty(ChunkGenerator generator) {
        if (!(generator instanceof FlatLevelSource source)) return false;
        var settings = source.settings();
        return settings.getLayersInfo().stream().allMatch(layer -> layer.getBlockState().isAir())
                && settings.structureOverrides().map(set -> set.size() == 0).orElse(false);
    }

    public static void check(MinecraftServer server) {
        if (!empty(server.overworld().getChunkSource().getGenerator())
                || !server.levelKeys().equals(Set.of(Level.OVERWORLD)))
            throw new IllegalArgumentException(
                    "Raid requires one overworld, an air-only flat generator and empty"
                            + " structure_overrides. Use a new void save.");
    }
}
