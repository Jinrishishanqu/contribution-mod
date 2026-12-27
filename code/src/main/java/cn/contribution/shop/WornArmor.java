package cn.contribution.shop;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

import java.util.EnumMap;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Function;

/** One request, never a tick listener. All reads and writes run on the server thread. */
public final class WornArmor {
    private static final List<EquipmentSlot> HEAD = List.of(EquipmentSlot.HEAD);
    private static final List<EquipmentSlot> WINGS = List.of(EquipmentSlot.CHEST);
    private static final List<EquipmentSlot> SUIT =
            List.of(
                    EquipmentSlot.HEAD,
                    EquipmentSlot.CHEST,
                    EquipmentSlot.LEGS,
                    EquipmentSlot.FEET);

    private final EnumMap<EquipmentSlot, ItemStack> expected = new EnumMap<>(EquipmentSlot.class);

    public WornArmor(Function<EquipmentSlot, ItemStack> read) {
        for (var slot : SUIT) expected.put(slot, read.apply(slot).copy());
    }

    public record Result(boolean stale, int matched, int skipped) {}

    public Result equip(
            Cosmetic skin,
            Function<EquipmentSlot, ItemStack> read,
            BiConsumer<EquipmentSlot, ItemStack> write) {
        if (!skin.wearable()) throw new IllegalArgumentException("Not wearable");
        var slots = skin.wings() ? WINGS : skin.hat() ? HEAD : SUIT;
        // Include empty slots. Never partially dress a different outfit after the ownership query.
        for (var slot : slots) {
            if (!ItemStack.matches(expected.get(slot), read.apply(slot)))
                return new Result(true, 0, 0);
        }
        return update(slots, skin, read, write);
    }

    public static Result restore(
            boolean headOnly,
            Function<EquipmentSlot, ItemStack> read,
            BiConsumer<EquipmentSlot, ItemStack> write) {
        return update(headOnly ? HEAD : SUIT, null, read, write);
    }

    private static Result update(
            List<EquipmentSlot> slots,
            Cosmetic skin,
            Function<EquipmentSlot, ItemStack> read,
            BiConsumer<EquipmentSlot, ItemStack> write) {
        int matched = 0;
        int skipped = 0;
        for (var slot : slots) {
            var current = read.apply(slot);
            if (current.isEmpty()) continue;
            var equipment = current.get(DataComponents.EQUIPPABLE);
            if (equipment == null || equipment.slot() != slot) {
                skipped++;
                continue;
            }
            var changed = skin == null ? Wardrobe.restore(current) : Wardrobe.apply(current, skin);
            if (changed.isEmpty()) {
                skipped++;
                continue;
            }
            if (!ItemStack.matches(current, changed)) write.accept(slot, changed);
            matched++;
        }
        return new Result(false, matched, skipped);
    }
}
