package cn.contribution.raid;

import cn.contribution.raid.RaidSession.Runner;

import net.minecraft.world.item.ItemStack;

/**
 * Hotbar position six borrows one real backpack stack. Its original slot stays reserved. A barrel
 * always stows first, so its slot protocol never sees a second copy.
 */
final class RaidToolbelt {
    private static final int QUICK = 5;
    private final RaidSession game;

    RaidToolbelt(RaidSession game) {
        this.game = game;
    }

    boolean stow(Runner m) {
        if (m.fieldSlot < 0) return true;
        var p = m.player;
        var inv = p.getInventory();
        int index = m.fieldSlot;
        int back = RaidContainers.FIRST_SLOT + index;
        var stack = inv.getItem(QUICK);
        if (!inv.getItem(back).isEmpty()
                || m.bag.item(index) == null
                || !game.containers.matches(stack, m.bag.item(index))) {
            game.message(m, "临时装备槽状态异常 · 无法放回");
            return false;
        }
        inv.setItem(QUICK, ItemStack.EMPTY);
        inv.setItem(back, stack);
        m.fieldSlot = -1;
        p.inventoryMenu.broadcastFullState();
        return true;
    }

    void take(Runner m, int position, Goods item) {
        var p = m.player;
        if (game.engine.active(p) != game
                || !game.live
                || item.type != Goods.Type.TOOL
                || p.containerMenu != p.inventoryMenu
                || !stow(m)) return;
        int index = m.bag.physicalSlot(position);
        if (index < 0 || m.bag.item(index) != item) return;
        var inv = p.getInventory();
        int from = RaidContainers.FIRST_SLOT + index;
        var stack = inv.getItem(from);
        if (!game.containers.matches(stack, item) || !inv.getItem(QUICK).isEmpty()) return;
        inv.setItem(from, ItemStack.EMPTY);
        inv.setItem(QUICK, stack);
        m.fieldSlot = index;
        inv.setSelectedSlot(QUICK);
        p.connection.send(
                new net.minecraft.network.protocol.game.ClientboundSetHeldSlotPacket(QUICK));
        p.inventoryMenu.broadcastFullState();
        game.message(m, "已取用 " + item.title + " · " + item.use);
    }

    Goods held(Runner m) {
        var p = m.player;
        var stack = p.getMainHandItem();
        if (stack.isEmpty() || p.containerMenu != p.inventoryMenu) return null;
        if (m.fieldSlot >= 0 && p.getInventory().getSelectedSlot() == QUICK) {
            var g = m.bag.item(m.fieldSlot);
            if (g != null && g.type == Goods.Type.TOOL && game.containers.matches(stack, g))
                return g;
            return null;
        }
        var key = RaidGear.key(stack, game.run.id());
        for (var g : m.bag.kit().items()) {
            if (g.type == Goods.Type.TOOL && g.key().equals(key)) return g;
        }
        return null;
    }

    boolean spend(Runner m, Goods item) {
        if (held(m) != item || item.cooldownSeconds() > 0) return false;
        var inv = m.player.getInventory();
        if (inv.getSelectedSlot() == QUICK) {
            if (m.fieldSlot < 0 || m.bag.item(m.fieldSlot) != item) return false;
            m.bag.set(m.fieldSlot, null);
            m.fieldSlot = -1;
        } else if (!m.bag.consume(item)) return false;
        inv.setItem(inv.getSelectedSlot(), ItemStack.EMPTY);
        m.player.inventoryMenu.broadcastFullState();
        return true;
    }
}
