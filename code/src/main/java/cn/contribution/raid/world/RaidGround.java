package cn.contribution.raid.world;

import cn.contribution.raid.RaidArt;

import com.mojang.math.Transformation;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.entity.npc.villager.VillagerType;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.phys.AABB;

import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** One leased area on the *marked* raid backend. All level writes happen on the server thread. */
public final class RaidGround implements AutoCloseable {
    public static final int FLOOR = 80;
    public static final int MAX_ARENAS = 4;
    // Private, non-persistent and load-only. Player simulation controls remote AI, not this ticket.
    private static final TicketType TERRAIN =
            new TicketType(TicketType.NO_TIMEOUT, TicketType.FLAG_LOADING);
    // A short load-only handover on the first slot prevents an immediate rematch from waiting
    // on the previous save. Expiration is owned by vanilla. No chunk ticket survives a restart.
    private static final TicketType REMATCH = new TicketType(30 * 20L, TicketType.FLAG_LOADING);
    private final boolean primary;
    private int loadPolls, writePasses, chunkMisses;
    private long nanos, slowest;
    public static final String TAG = "contribution.raid.unit";
    private final Map<RaidLayout.Spot, Display.TextDisplay> signs = new HashMap<>();
    private final List<Entity> decorations = new ArrayList<>();
    private final Map<Entity, Integer> keepers = new HashMap<>();
    private final ServerLevel level;
    private final RaidLayout layout;
    private final ChunkPos origin;
    private final int radius;
    private final int cx, cz;
    private final CompletableFuture<?> loading;
    private final FieldPrinter printer;
    private final TicketType ticket;
    private boolean closed;

    /** Slot zero holds the hub. The other four are reused after their last participant leaves. */
    public RaidGround(ServerLevel level, int slot, RaidLayout layout) {
        if (slot < 0 || slot > MAX_ARENAS || (slot == 0) != (layout.isHub()))
            throw new IllegalArgumentException("Unknown arena");
        this.level = level;
        primary = slot == 1;
        this.layout = layout;
        this.cx = 8 + 512 * slot;
        this.cz = 8;
        origin = new ChunkPos(cx >> 4, cz >> 4);
        radius = layout.isHub() ? 1 : FieldPlan.MAX_RADIUS >> 4;
        ticket = layout.isHub() ? TicketType.DRAGON : TERRAIN;
        printer = new FieldPrinter(level, layout, cx, cz, radius);
        loading =
                level.getChunkSource()
                        .addTicketAndLoadWithRadius(
                                ticket, origin, layout.isHub() ? radius + 2 : radius);
        if (primary) level.getChunkSource().removeTicketWithRadius(REMATCH, origin, radius);
    }

    public static BlockState resolve(String id) {
        // Static bridge rails are written without neighbour updates. Set the two rails explicitly.
        if ("jungle_fence_ew".equals(id) || "jungle_fence_ns".equals(id)) {
            boolean ew = id.endsWith("_ew");
            return Blocks.JUNGLE_FENCE
                    .defaultBlockState()
                    .setValue(ew ? BlockStateProperties.EAST : BlockStateProperties.NORTH, true)
                    .setValue(ew ? BlockStateProperties.WEST : BlockStateProperties.SOUTH, true);
        }
        // Static roof tiles, bench seats and lanterns must carry their shape when placed.
        int split = id.indexOf('@');
        String block = split < 0 ? id : id.substring(0, split);
        BlockState state =
                BuiltInRegistries.BLOCK
                        .getOptional(Identifier.withDefaultNamespace(block))
                        .orElseThrow(() -> new IllegalStateException(id))
                        .defaultBlockState();
        if (split >= 0) {
            String orientation = id.substring(split + 1);
            if (orientation.equals("hanging"))
                return state.setValue(BlockStateProperties.HANGING, true);
            if (orientation.equals("top"))
                return state.setValue(BlockStateProperties.SLAB_TYPE, SlabType.TOP);
            boolean inverted = orientation.endsWith("_up");
            String facing =
                    inverted ? orientation.substring(0, orientation.length() - 3) : orientation;
            Direction dir =
                    switch (facing) {
                        case "north" -> Direction.NORTH;
                        case "south" -> Direction.SOUTH;
                        case "east" -> Direction.EAST;
                        case "west" -> Direction.WEST;
                        default -> throw new IllegalArgumentException(id);
                    };
            state = state.setValue(BlockStateProperties.HORIZONTAL_FACING, dir);
            if (inverted) state = state.setValue(BlockStateProperties.HALF, Half.TOP);
        }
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
        return printer.complete() && !closed;
    }

    public int progress() {
        return printer.progress();
    }

    public int changes() {
        return printer.changes();
    }

    public BlockPos pos(RaidLayout.Spot at, int y) {
        return new BlockPos(cx + at.x(), FLOOR + y, cz + at.z());
    }

    public boolean contains(double x, double y, double z) {
        return Math.abs(x - cx - .5) < layout.radiusX()
                && Math.abs(z - cz - .5) < layout.radiusZ()
                && y >= FLOOR
                && y < FLOOR + RaidLayout.HEIGHT;
    }

    public void replace(RaidLayout.Spot at, int y, String id) {
        if (!ready()) throw new IllegalStateException();
        level.setBlock(pos(at, y), printer.state(id), FieldPrinter.FLAGS, 0);
    }

    /** Only the server thread may call this. A pending load yields to the other slots. */
    public void advance(long deadline) {
        if (closed || ready() || System.nanoTime() - deadline >= 0) return;
        if (!loading.isDone()) {
            loadPolls++;
            return;
        }
        if (loading.isCompletedExceptionally() || loading.isCancelled())
            throw new IllegalStateException("Raid chunk load failed");
        long start = System.nanoTime();
        if (!printer.advance(deadline)) chunkMisses++;
        writePasses++;
        long took = System.nanoTime() - start;
        nanos += took;
        slowest = Math.max(slowest, took);
    }

    public String constructionStats() {
        return "loadPolls="
                + loadPolls
                + " chunkMisses="
                + chunkMisses
                + " passes="
                + writePasses
                + " writeMs="
                + (nanos / 1000000L)
                + " peakUs="
                + (slowest / 1000L);
    }

    private void purge() {
        int r = layout.isHub() ? 17 : FieldPlan.MAX_RADIUS + 1;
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
        if (level.addFreshEntity(label)) {
            decorations.add(label);
            signs.put(at, label);
        }
    }

    public void relabel(RaidLayout.Spot at, String text, ChatFormatting color) {
        var label = signs.get(at);
        if (label != null)
            label.setText(Component.literal(text).withStyle(color, ChatFormatting.BOLD));
    }

    public void open() {
        if (!ready()) throw new IllegalStateException("Ground not ready");
        purge();
        for (var site : layout.sites().values()) {
            switch (site.kind()) {
                case TROPHY ->
                        sign(
                                site.at(),
                                2.35,
                                site.name() + (site.value() == 1 ? " · 击败首领" : " · 击败两名精英"),
                                ChatFormatting.GOLD);
                case CONTROL -> sign(site.at(), 2.25, site.name(), ChatFormatting.AQUA);
                case DESK -> booth(site);
                case POWER ->
                        sign(
                                site.at(),
                                site.height() + 1.55,
                                site.name()
                                        + " · "
                                        + layout.exit(site.value()).name().substring(0, 2)
                                        + "供电",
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
                case CORE -> sign(site.at(), 2.65, "停机核心", ChatFormatting.LIGHT_PURPLE);
                default -> {}
            }
        }
        layout.folds()
                .forEach(
                        (p, q) ->
                                sign(
                                        p,
                                        2.9,
                                        "紫砖上潜行右键 → " + layout.region(q.x(), q.z()),
                                        ChatFormatting.LIGHT_PURPLE));
        if (layout.isHub())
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
        villager.setItemSlot(EquipmentSlot.HEAD, RaidArt.clerkHat(id));
        villager.setDropChance(EquipmentSlot.HEAD, 0);
        villager.setPermanentlyInvulnerable(true);
        villager.addTag(TAG);
        if (level.addFreshEntity(villager)) {
            decorations.add(villager);
            keepers.put(villager, id);
            var prop = RaidArt.display(level, "booth_" + id);
            prop.snapTo(
                    pos.getX() + (id == 0 ? -.5 : 1.5), pos.getY() + 1.27, pos.getZ() + 1.5, 0, 0);
            prop.setTransformation(new Transformation(null, null, new Vector3f(.74f), null));
            prop.setViewRange(.6f);
            if (level.addFreshEntity(prop)) decorations.add(prop);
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
            signs.clear();
            keepers.clear();
            if (ready()) {
                purge();
                var server = level.getServer();
                if (primary && server.isRunning() && server.getPlayerCount() > 0)
                    level.getChunkSource().addTicketWithRadius(REMATCH, origin, radius);
            }
            closed = true;
            level.getChunkSource()
                    .removeTicketWithRadius(ticket, origin, layout.isHub() ? radius + 2 : radius);
        }
    }
}
