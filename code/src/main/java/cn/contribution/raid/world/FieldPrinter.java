package cn.contribution.raid.world;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.util.HashMap;
import java.util.Map;

/**
 * Walk a slot in section order. Reads may use an already loaded section. Mutations always go
 * through ServerLevel so light, heightmaps and block entities stay consistent with vanilla. The
 * entire maximum footprint is inspected even after a crash or a large-to-small switch.
 */
final class FieldPrinter {
    static final int FLAGS =
            Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;
    private static final int CHUNK_AREA = 16 * 16;
    private static final int VOLUME = CHUNK_AREA * RaidLayout.HEIGHT;
    private static final int MAX_CHECKS = 114688, MAX_WRITES = 2400;
    private final ServerLevel level;
    private final RaidLayout layout;
    private final int cx, cz, span, firstX, firstZ, total;
    private final Map<String, BlockState> palette = new HashMap<>();
    private final BlockState[] resolved = new BlockState[256];
    private final BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
    private int cursor, writes;

    FieldPrinter(ServerLevel level, RaidLayout layout, int cx, int cz, int radius) {
        this.level = level;
        this.layout = layout;
        this.cx = cx;
        this.cz = cz;
        firstX = (cx >> 4) - radius;
        firstZ = (cz >> 4) - radius;
        span = radius * 2 + 1;
        total = span * span * VOLUME;
    }

    boolean complete() {
        return cursor == total;
    }

    int changes() {
        return writes;
    }

    int progress() {
        return cursor * 100 / total;
    }

    BlockState state(String id) {
        return id == null
                ? Blocks.AIR.defaultBlockState()
                : palette.computeIfAbsent(id, RaidGround::resolve);
    }

    private BlockState state(int code) {
        var found = resolved[code];
        if (found == null) resolved[code] = found = state(layout.materialName(code));
        return found;
    }

    // Never trust the plan to skip a nonempty section: old arenas may extend past the
    // current footprint and identical barrels can still contain another party's loot.
    static int scanLayers(boolean empty, int planned, int band) {
        return empty ? (planned >>> (band * 16)) & 0xffff : 0xffff;
    }

    boolean advance(long deadline) {
        int left = MAX_CHECKS, limit = writes + MAX_WRITES;
        while (cursor < total && left > 0 && writes < limit) {
            if (System.nanoTime() - deadline >= 0) return true;
            int tile = cursor / VOLUME;
            int chunkX = firstX + tile % span, chunkZ = firstZ + tile / span;
            var chunk = level.getChunkSource().getChunkNow(chunkX, chunkZ);
            if (chunk == null) return false;
            int x = (chunkX << 4) - cx, z = (chunkZ << 4) - cz;
            int band = cursor % VOLUME / (16 * CHUNK_AREA);
            int base = tile * VOLUME + band * 16 * CHUNK_AREA;
            int end = Math.min(base + 16 * CHUNK_AREA, (tile + 1) * VOLUME);
            int y = band * 16;
            LevelChunkSection section =
                    chunk.getSection(chunk.getSectionIndex(RaidGround.FLOOR + y));
            boolean empty = section.hasOnlyAir();
            int mask =
                    scanLayers(empty, layout.layers(chunkX - (cx >> 4), chunkZ - (cz >> 4)), band);
            if (mask == 0) {
                cursor = end;
                continue;
            }
            for (; cursor < end && writes < limit && left > 0; cursor++, left--) {
                if ((cursor & 31) == 0 && System.nanoTime() - deadline >= 0) return true;
                int i = cursor - base, dx = i & 15, dz = i >> 4 & 15, h = i >> 8;
                if ((mask & (1 << h)) == 0) {
                    cursor = base + (h + 1) * CHUNK_AREA - 1;
                    continue;
                }
                int px = x + dx, pz = z + dz;
                boolean inside =
                        Math.abs(px) <= layout.radiusX() && Math.abs(pz) <= layout.radiusZ();
                // Never clear the unused sides of the hub's edge chunks.
                if (!inside && layout.isHub()) continue;
                int code = inside ? layout.materialCode(px, y + h, pz) : 0;
                if (empty && code == 0) continue;
                BlockState actual =
                        empty ? Blocks.AIR.defaultBlockState() : section.getBlockState(dx, h, dz);
                if (code == 0 && actual.isAir()) continue;
                var desired = state(code);
                // Also clear an identically placed barrel left by an unclean shutdown,
                // before replacing its block or allowing a new party into the field.
                if (!layout.isHub() && actual.is(Blocks.BARREL)) {
                    at.set(cx + px, RaidGround.FLOOR + y + h, cz + pz);
                    if (level.getBlockEntity(at)
                                    instanceof
                                    net.minecraft.world.level.block.entity.BarrelBlockEntity bin
                            && !bin.isEmpty()) {
                        bin.clearContent();
                        bin.setChanged();
                    }
                }
                if (actual == desired) continue;
                if (System.nanoTime() - deadline >= 0) return true;
                at.set(cx + px, RaidGround.FLOOR + y + h, cz + pz);
                // Shrinking a void arena would otherwise force the height maps to descend from
                // the last solid block to minY in every retired column. Keep a single invisible
                // catch layer one block below the floor there. Never cover existing blocks, the
                // lobby or unbuilt columns. It is outside the playable slice and has no ticker.
                if (!inside && y + h == 0) {
                    at.setY(RaidGround.FLOOR - 1);
                    if (level.getBlockState(at).isAir()) {
                        place(Blocks.BARRIER.defaultBlockState());
                        if (writes >= limit || System.nanoTime() - deadline >= 0) return true;
                    }
                    at.setY(RaidGround.FLOOR);
                }
                place(desired);
            }
        }
        return true;
    }

    private void place(BlockState state) {
        if (!level.setBlock(at, state, FLAGS, 0) && level.getBlockState(at) != state)
            throw new IllegalStateException("Raid block placement failed at " + at);
        writes++;
    }
}
