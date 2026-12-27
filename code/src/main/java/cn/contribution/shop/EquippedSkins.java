package cn.contribution.shop;

import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Function;

/** Detached snapshots for one ownership lookup. Only the server thread reads or writes slots. */
final class EquippedSkins {
    private static final List<EquipmentSlot> SLOTS =
            List.of(
                    EquipmentSlot.MAINHAND,
                    EquipmentSlot.OFFHAND,
                    EquipmentSlot.HEAD,
                    EquipmentSlot.CHEST,
                    EquipmentSlot.LEGS,
                    EquipmentSlot.FEET);

    private record Candidate(
            EquipmentSlot slot, ItemStack original, ItemStack snapshot, Wardrobe.Layers layers) {}

    private final List<Candidate> candidates = new ArrayList<>();

    EquippedSkins(Function<EquipmentSlot, ItemStack> read, EquipmentSlot using, Set<String> owned) {
        for (var slot : SLOTS) {
            if (slot == using) continue;
            var stack = read.apply(slot);
            var layers = Wardrobe.layers(stack);
            if (layers != null && layers.firstLocked(owned) != null)
                candidates.add(new Candidate(slot, stack, stack.copy(), layers));
        }
    }

    boolean needsConfirmation() {
        return !candidates.isEmpty();
    }

    String restore(
            Function<EquipmentSlot, ItemStack> read,
            BiConsumer<EquipmentSlot, ItemStack> write,
            EquipmentSlot using,
            Set<String> owned) {
        int changed = 0;
        Cosmetic first = null;
        for (var c : candidates) {
            if (c.slot() == using) continue;
            var item = read.apply(c.slot());
            // A different hotbar item can have exactly the same components. Also guard in-place
            // damage.
            if (item != c.original() || !ItemStack.matches(item, c.snapshot())) continue;
            var skin = c.layers().firstLocked(owned);
            if (skin == null) continue;
            var result = c.layers().restoreLocked(item, owned);
            if (result.isEmpty() || ItemStack.matches(result, item)) continue;
            write.accept(c.slot(), result);
            if (first == null) first = skin;
            changed++;
        }
        if (changed == 0) return null;
        if (changed == 1) return "「" + first.name() + "」未解锁，已还原外观";
        return "已还原 " + changed + " 件装备上尚未解锁的外观";
    }
}
