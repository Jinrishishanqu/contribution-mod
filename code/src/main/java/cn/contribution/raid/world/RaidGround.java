package cn.contribution.raid.world;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.entity.npc.villager.VillagerType;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** One leased area on the *marked* raid backend. All level writes happen on the server thread. */
public final class RaidGround implements AutoCloseable {
    public static final int FLOOR = 80;
    public static final int MAX_ARENAS = 4;
    private static final int FLAGS =
            Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;
    public static final String TAG = "contribution.raid.unit";
    private final List<Entity> decorations = new ArrayList<>();
    private final Map<Entity, Integer> keepers = new HashMap<>();
    private final ServerLevel level;
    private final RaidLayout layout;
    private final ChunkPos origin;
    private final int radius;
    private final int cx, cz;
    private final CompletableFuture<?> loading;
    private final Map<String, BlockState> palette = new HashMap<>();
    private int cursor, checks, writes;
    private boolean loaded, closed;

    /** Slot zero holds the hub. The other four are reused after their last participant leaves. */
    public RaidGround(ServerLevel level, int slot, RaidLayout layout) {
        if (slot < 0 || slot > MAX_ARENAS || (slot == 0) != (layout.radius() == 16))
            throw new IllegalArgumentException("Unknown arena");
        this.level = level;
        this.layout = layout;
        this.cx = 8 + 512 * slot;
        this.cz = 8;
        origin = new ChunkPos(cx >> 4, cz >> 4);
        radius = (layout.radius() + 8) >> 4;
        // An in-memory load+simulation ticket, no permanent force-loaded chunks.
        loading =
                level.getChunkSource()
                        .addTicketAndLoadWithRadius(TicketType.DRAGON, origin, radius + 2);
    }

    public static BlockState resolve(String id) {
        BlockState state =
                BuiltInRegistries.BLOCK
                        .getOptional(Identifier.withDefaultNamespace(id))
                        .orElseThrow(() -> new IllegalStateException(id))
                        .defaultBlockState();
        return state.hasProperty(BlockStateProperties.PERSISTENT)
                ? state.setValue(BlockStateProperties.PERSISTENT, true)
                : state;
    }

    public int x() {
        return cx;
    }

    public int z() {
        return cz;
    }

    public RaidLayout layout() {
        return layout;
    }

    boolean closed() {
        return closed;
    }

    public boolean ready() {
        return cursor == layout.volume() && !closed;
    }

    public int progress() {
        return cursor * 100 / layout.volume();
    }

    public int changes() {
        return writes;
    }

    public BlockPos pos(RaidLayout.Spot at, int y) {
        return new BlockPos(cx + at.x(), FLOOR + y, cz + at.z());
    }

    public boolean contains(double x, double y, double z) {
        return Math.abs(x - cx - .5) < layout.radius()
                && Math.abs(z - cz - .5) < layout.radius()
                && y >= FLOOR
                && y < FLOOR + RaidLayout.HEIGHT;
    }

    public void replace(RaidLayout.Spot at, int y, String id) {
        if (!ready()) throw new IllegalStateException();
        level.setBlock(
                pos(at, y),
                id == null
                        ? Blocks.AIR.defaultBlockState()
                        : palette.computeIfAbsent(id, RaidGround::resolve),
                FLAGS,
                0);
    }

    private boolean available() {
        if (!loading.isDone()) return false;
        if (loading.isCompletedExceptionally() || loading.isCancelled())
            throw new IllegalStateException("Raid chunk load failed");
        // The ticket future alone only guarantees the centre.
        var source = level.getChunkSource();
        int span = radius * 2 + 1;
        while (checks < span * span) {
            if (source.getChunkNow(
                            (cx >> 4) - radius + checks % span, (cz >> 4) - radius + checks / span)
                    == null) return false;
            checks++;
        }
        return true;
    }

    /**
     * The caller gives every builder in this tick the same deadline. No synchronous chunk
     * generation.
     */
    public void advance(long deadline) {
        if (closed || ready() || System.nanoTime() - deadline >= 0) return;
        if (!loaded) {
            loaded = available();
            if (!loaded) return;
        }
        int width = layout.width(), rad = layout.radius();
        var at = new BlockPos.MutableBlockPos();
        int end = Math.min(cursor + 16000, layout.volume()), limit = writes + 1200;
        for (; cursor < end && writes < limit; cursor++) {
            // Check sparse air scans in batches, but never start an expensive write after the
            // budget.
            if ((cursor & 31) == 0 && System.nanoTime() - deadline >= 0) return;
            int row = cursor / width;
            at.set(cx + cursor % width - rad, FLOOR + row / width, cz + row % width - rad);
            var actual = level.getBlockState(at);
            String id = layout.material(cursor);
            if (id == null && actual.isAir()) continue;
            BlockState next =
                    id == null
                            ? Blocks.AIR.defaultBlockState()
                            : palette.computeIfAbsent(id, RaidGround::resolve);
            if (actual != next) {
                if (System.nanoTime() - deadline >= 0) return;
                if (!level.setBlock(at, next, FLAGS, 0) && level.getBlockState(at) != next)
                    throw new IllegalStateException("Raid block placement failed at " + at);
                writes++;
            }
        }
    }

    private void purge() {
        int r = layout.radius() + 1;
        var box =
                new AABB(
                        cx - r,
                        FLOOR - 2,
                        cz - r,
                        cx + r + 1,
                        FLOOR + RaidLayout.HEIGHT + 3,
                        cz + r + 1);
        var stale =
                level.getEntities(
                        (Entity) null,
                        box,
                        e -> e.entityTags().contains(TAG) || e instanceof AbstractArrow);
        stale.forEach(Entity::discard);
    }

    public void sign(RaidLayout.Spot at, double y, String text, ChatFormatting color) {
        var label = new Display.TextDisplay(EntityTypes.TEXT_DISPLAY, level);
        label.snapTo(cx + at.x() + .5, FLOOR + y, cz + at.z() + .5, 0, 0);
        label.setBillboardConstraints(Display.BillboardConstraints.VERTICAL);
        label.setText(Component.literal(text).withStyle(color, ChatFormatting.BOLD));
        label.setFlags(Display.TextDisplay.FLAG_SHADOW);
        label.setBackgroundColor(0xB51B262E);
        label.setViewRange(.65f);
        label.addTag(TAG);
        if (level.addFreshEntity(label)) decorations.add(label);
    }

    public void open() {
        if (!ready()) throw new IllegalStateException("Ground not ready");
        purge();
        for (var site : layout.sites().values()) {
            switch (site.kind()) {
                case CONTROL -> sign(site.at(), 2.25, site.name(), ChatFormatting.AQUA);
                case DESK -> booth(site);
                case POWER ->
                        sign(
                                site.at(),
                                2.55,
                                site.name() + " · 接通" + (site.value() == 1 ? "北门" : "东门"),
                                ChatFormatting.YELLOW);
                case EXIT ->
                        sign(
                                site.at(),
                                3.4,
                                site.name()
                                        + (site.value() == 0
                                                ? " · 常开"
                                                : site.value() == 1 ? " · 需西电" : " · 需东电"),
                                ChatFormatting.GREEN);
                case CORE -> sign(site.at(), 2.65, "停机核心 · 需双路供电", ChatFormatting.LIGHT_PURPLE);
                default -> {}
            }
        }
        if (layout.radius() == 16)
            sign(new RaidLayout.Spot(0, -11), 4.65, "云台  /  集结大厅", ChatFormatting.AQUA);
    }

    private void booth(RaidLayout.Site desk) {
        int id = desk.value();
        sign(desk.at(), 3.28, desk.name(), id == 1 ? ChatFormatting.GREEN : ChatFormatting.GOLD);
        var villager = EntityTypes.VILLAGER.create(level, EntitySpawnReason.EVENT);
        if (villager == null) return;
        var pos = pos(desk.at(), 1).north();
        villager.snapTo(pos.getX() + .5, pos.getY(), pos.getZ() + .5, 0, 0);
        villager.setYBodyRot(0);
        villager.setYHeadRot(0);
        var data =
                villager.getVillagerData()
                        .withType(
                                level.registryAccess(),
                                switch (id) {
                                    case 0 -> VillagerType.TAIGA;
                                    case 1 -> VillagerType.SNOW;
                                    default -> VillagerType.DESERT;
                                })
                        .withProfession(
                                level.registryAccess(),
                                switch (id) {
                                    case 0 -> VillagerProfession.LIBRARIAN;
                                    case 1 -> VillagerProfession.CARTOGRAPHER;
                                    default -> VillagerProfession.ARMORER;
                                })
                        .withLevel(4);
        villager.setVillagerData(data);
        villager.setVillagerDataFinalized(true);
        villager.setNoAi(true);
        villager.setPersistenceRequired();
        villager.setCanPickUpLoot(false);
        villager.setSilent(true);
        villager.setPermanentlyInvulnerable(true);
        villager.addTag(TAG);
        if (level.addFreshEntity(villager)) {
            decorations.add(villager);
            keepers.put(villager, id);
        }
    }

    public Integer keeper(Entity entity) {
        return keepers.get(entity);
    }

    @Override
    public void close() {
        if (!closed) {
            decorations.forEach(Entity::discard);
            decorations.clear();
            keepers.clear();
            if (ready()) purge();
            closed = true;
            level.getChunkSource().removeTicketWithRadius(TicketType.DRAGON, origin, radius + 2);
        }
    }
}
