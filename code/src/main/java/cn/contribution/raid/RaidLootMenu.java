package cn.contribution.raid;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;

/**
 * A real vanilla barrel. Accept only regular single-item transfers and shift-click. The hotbar,
 * issued arrows, equipment and crafting slots are never destinations. A pending cursor stack leaves
 * its physical slot empty but still reserved by the server manifest, even for other viewers.
 */
final class RaidLootMenu extends ChestMenu {
    private final RaidSession game;
    private final RaidSession.Runner member;
    private final RaidCache cache;
    private final BarrelBlockEntity barrel;
    private int held = -1;
    private ItemStack picked = ItemStack.EMPTY;

    RaidLootMenu(
            int id,
            RaidSession game,
            RaidSession.Runner member,
            RaidCache cache,
            BarrelBlockEntity barrel) {
        super(MenuType.GENERIC_9x3, id, member.player.getInventory(), barrel, 3);
        this.game = game;
        this.member = member;
        this.cache = cache;
        this.barrel = barrel;
    }

    @Override
    public boolean stillValid(Player p) {
        return p == member.player
                && game.live
                && game.engine.active(member.player) == game
                && game.runners.get(p.getUUID()) == member
                && p.isAlive()
                && !barrel.isRemoved()
                && super.stillValid(p)
                && member.player.isWithinBlockInteractionRange(barrel.getBlockPos(), .5);
    }

    @Override
    public void broadcastChanges() {
        if (cache != null && cache.pending() && !barrel.isRemoved())
            game.containers.reveal(cache, barrel);
        super.broadcastChanges();
    }

    // Vanilla slot 27 is inventory index 9 (the issued arrows). Skip it in the compact ledger.
    private static int ledger(int slot) {
        if (slot < 0 || slot >= 54 || slot == 27) return -1;
        return slot < 27 ? slot : slot - 1;
    }

    private Slot physical(int index) {
        return getSlot(index < RaidCache.SLOTS ? index : index + 1);
    }

    private boolean matches(int index) {
        return cache.valid(index)
                && game.containers.matches(
                        physical(index).getItem(), cache.item(member.bag, index));
    }

    @Override
    public void clicked(int slot, int button, ContainerInput type, Player player) {
        if (player != member.player || player.containerMenu != this) return;
        int index = ledger(slot);
        try {
            if (!stillValid(player) || (button != 0 && button != 1)) return;
            if (type == ContainerInput.QUICK_MOVE && held < 0 && matches(index)) {
                int to = cache.destination(member.bag, index);
                if (to < 0) {
                    if (cache.item(member.bag, index) != null)
                        game.message(member, "空间不足，可以点选两件物品交换");
                } else move(index, to);
            } else if (type == ContainerInput.PICKUP) {
                if (held >= 0) {
                    if (index != held && matches(index)) move(held, index);
                    cancelPick();
                } else if (matches(index)
                        && !physical(index).getItem().isEmpty()
                        && getCarried().isEmpty()) {
                    held = index;
                    picked = physical(index).remove(1);
                    setCarried(picked);
                }
            }
        } finally {
            // Correct vanilla predictions including rejected swaps, hotbar moves and outside drops.
            sendAllDataToRemote();
        }
    }

    private void move(int from, int to) {
        if (!matches(to)) return;
        var src = physical(from);
        var dst = physical(to);
        ItemStack moving = held < 0 ? src.getItem() : picked;
        if (!game.containers.matches(moving, cache.item(member.bag, from))
                || held >= 0 && !src.getItem().isEmpty()) return;
        ItemStack other = dst.getItem();
        int before = cache.primary();
        var result = game.mission.transfer(member.bag, cache, from, to);
        if (!result.changed()) {
            game.message(member, result.text());
            return;
        }
        src.set(other);
        dst.set(moving);
        held = -1;
        picked = ItemStack.EMPTY;
        setCarried(ItemStack.EMPTY);
        if ((from < RaidCache.SLOTS) != (to < RaidCache.SLOTS))
            game.looted(member, cache.site, before >= 0 && cache.primary() < 0, result);
    }

    private void cancelPick() {
        if (held < 0) return;
        Slot source = physical(held);
        if (source.getItem().isEmpty() && (held >= RaidCache.SLOTS || !barrel.isRemoved()))
            source.set(picked);
        held = -1;
        picked = ItemStack.EMPTY;
        setCarried(ItemStack.EMPTY);
    }

    @Override
    public void removed(Player p) {
        cancelPick();
        super.removed(p);
    }

    @Override
    public ItemStack quickMoveStack(Player p, int slot) {
        return ItemStack.EMPTY;
    }
}
