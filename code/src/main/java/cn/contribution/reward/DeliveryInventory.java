package cn.contribution.reward;

import net.minecraft.world.item.ItemStack;

import java.util.List;

/** Main-inventory slots only. Inventory.add may silently consume overflow in creative mode. */
final class DeliveryInventory {
    private DeliveryInventory() {}

    static boolean hasRoom(List<ItemStack> slots, ItemStack prototype) {
        for (ItemStack stack : slots)
            if (stack.isEmpty() || compatible(stack, prototype)) return true;
        return false;
    }

    private static boolean compatible(ItemStack stack, ItemStack prototype) {
        return stack.isStackable()
                && stack.getCount() < stack.getMaxStackSize()
                && ItemStack.isSameItemSameComponents(stack, prototype);
    }

    /** Called only on the server thread, once per handoff. Return the exact inserted count. */
    static int insert(List<ItemStack> slots, ItemStack prototype, int count) {
        int left = count;
        for (var stack : slots) {
            if (!compatible(stack, prototype)) continue;
            int part = Math.min(left, stack.getMaxStackSize() - stack.getCount());
            stack.grow(part);
            stack.setPopTime(5);
            left -= part;
            if (left == 0) return count;
        }
        for (int i = 0; i < slots.size() && left > 0; i++) {
            if (!slots.get(i).isEmpty()) continue;
            int part = Math.min(left, prototype.getMaxStackSize());
            var copy = prototype.copyWithCount(part);
            copy.setPopTime(5);
            slots.set(i, copy);
            left -= part;
        }
        return count - left;
    }
}
