package cn.contribution.raid;

import cn.contribution.raid.world.RaidLayout.Site;
import cn.contribution.raid.world.RaidLayout.Spot;

import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Real overworld barrels, shared by the party. The ledger is authoritative for settlement, while
 * gameplay transfers the actual ItemStack between the block and vanilla inventory.
 */
final class RaidContainers {
    static final int FIRST_SLOT = 10;
    private final RaidSession session;
    private final Map<Spot, BarrelBlockEntity> visited = new HashMap<>();

    RaidContainers(RaidSession session) {
        this.session = session;
    }

    void open(RaidSession.Runner member, Site site) {
        if (!session.belt.stow(member)) return;
        var manifest = session.mission.search(site, session.elapsed);
        if (manifest == null) {
            session.message(member, session.mission.lockReason(site));
            return;
        }
        var pos = session.ground.pos(site.at(), site.height());
        if (!(session.engine.level.getBlockEntity(pos) instanceof BarrelBlockEntity barrel)) {
            session.message(member, "容器已失效");
            return;
        }
        var old = visited.putIfAbsent(site.at(), barrel);
        if (old == null) {
            barrel.clearContent();
            session.guards.investigate(member, false);
        } else if (old != barrel) {
            session.message(member, "容器已更换，不能重新生成物资");
            return;
        }
        reveal(manifest, barrel);
        var player = member.player;
        player.openMenu(
                new SimpleMenuProvider(
                        (id, inventory, viewer) ->
                                new RaidLootMenu(id, session, member, manifest, barrel),
                        Component.literal(
                                        "搜寻 · "
                                                + site.name()
                                                + " · "
                                                + member.bag.kit().capacity()
                                                + " 格")
                                .withColor(0x1D4544)));
        session.message(member, "Shift 快取或拖入背包 · 可放回和交换 · 撤离后入库");
    }

    void reveal(RaidCache cache, BarrelBlockEntity barrel) {
        int slot;
        while ((slot = cache.reveal(session.elapsed)) >= 0) {
            var goods = cache.stored(slot);
            if (goods == null) throw new IllegalStateException("Missing unrevealed item");
            var stack =
                    RaidGear.make(
                            session.run.id(),
                            "loot/" + goods.key(),
                            goods.icon,
                            goods.title,
                            goods.use);
            if (goods.type == Goods.Type.TOOL) RaidEquipment.prepare(stack, goods);
            stack.set(DataComponents.MAX_STACK_SIZE, 1);
            var text =
                    slot != cache.primary()
                            ? ""
                            : switch (cache.site.role()) {
                                case COLLECTION -> "馆藏原件 · ";
                                case SURVEY -> "聚落原件 · ";
                                default -> "";
                            };
            stack.set(
                    DataComponents.LORE,
                    new ItemLore(
                            List.of(
                                    Component.literal(
                                                    text
                                                            + goods.type.name
                                                            + " · 可售 "
                                                            + goods.sale
                                                            + " 战备")
                                            .withStyle(ChatFormatting.AQUA),
                                    Component.literal(goods.use).withStyle(ChatFormatting.GRAY),
                                    Component.literal("撤离存入个人仓库 · 不自动出售")
                                            .withStyle(ChatFormatting.YELLOW))));
            barrel.setItem(slot, stack);
        }
    }

    boolean matches(ItemStack stack, Goods goods) {
        return goods == null
                ? stack.isEmpty()
                : stack.getCount() == 1
                        && RaidGear.key(stack, session.run.id()).equals("loot/" + goods.key())
                        && stack.is(RaidGear.icon(goods.icon).getItem());
    }

    void discard(ServerPlayer player, RaidMission.Pack pack, int index, Goods expected) {
        int slot = pack.physicalSlot(index);
        if (slot < 0 || pack.item(slot) != expected) return;
        var inv = player.getInventory();
        if (!matches(inv.getItem(FIRST_SLOT + slot), expected)) return;
        if (pack.discard(index)) inv.setItem(FIRST_SLOT + slot, ItemStack.EMPTY);
        player.inventoryMenu.broadcastFullState();
    }

    /**
     * No credit for something removed from the player by another mod or command. Never import
     * unknown inventory contents into the account. Closing first cancels an unfinished drag.
     */
    void reconcile(RaidSession.Runner member) {
        var p = member.player;
        if (p.containerMenu instanceof RaidLootMenu) p.closeContainer();
        session.belt.stow(member);
        for (int i = 0; i < RaidMission.Pack.SLOTS; i++) {
            Goods expected = member.bag.item(i);
            if (expected != null && !matches(p.getInventory().getItem(FIRST_SLOT + i), expected))
                member.bag.set(i, null);
        }
    }

    void close() {
        for (var barrel : visited.values()) if (!barrel.isRemoved()) barrel.clearContent();
        visited.clear();
    }
}
