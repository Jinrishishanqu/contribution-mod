package cn.contribution.reward;

import cn.contribution.account.AccountService;
import cn.contribution.config.ServerConfig;
import cn.contribution.database.DatabaseService;
import cn.contribution.database.DatabaseState;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.ItemStackWithSlot;
import net.minecraft.world.entity.EntityEquipment;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.*;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;

import java.nio.file.*;
import java.util.UUID;

/** Real main inventory, native NBT round trip, and a separate persisted H2 database. */
final class DeliveryInventoryChecks {
    private DeliveryInventoryChecks() {}

    private static void check(boolean ok, String msg) {
        if (!ok) throw new AssertionError(msg);
    }

    // Inventory.save/load and main-slot insertion do not consult a world or a Player.
    private static Inventory backpack() {
        return new Inventory(null, new EntityEquipment());
    }

    static void run(HolderLookup.Provider lookup) throws Exception {
        var tc = new ServerConfig();
        tc.database.mode = "embedded";
        var id = UUID.randomUUID();
        var path =
                Files.createTempDirectory(Path.of("build"), "inventory-reopen-").resolve("store");
        var inv = backpack();
        var proto = new ItemStack(Items.BREAD);
        var slots = inv.getNonEquipmentItems();
        check(slots.size() == 36, "Minecraft Inventory: 36 main and hotbar slots");
        for (int i = 0; i < 36; i++) inv.setItem(i, new ItemStack(Items.STONE, 64));
        check(
                !DeliveryInventory.hasRoom(slots, proto)
                        && DeliveryInventory.insert(slots, proto, 150) == 0
                        && slots.stream().allMatch(s -> s.is(Items.STONE) && s.getCount() == 64),
                "full: no new item, no old item lost");
        var test = backpack();
        var custom = new ItemStack(Items.STICK);
        custom.set(DataComponents.MAX_STACK_SIZE, 3);
        check(
                DeliveryInventory.insert(test.getNonEquipmentItems(), custom, 150) == 108
                        && test.getNonEquipmentItems().stream().allMatch(x -> x.getCount() == 3),
                "custom stack limit 3: accepted 108 of 150");
        check(
                DeliveryInventory.insert(
                                backpack().getNonEquipmentItems(),
                                new ItemStack(Items.DIAMOND_SWORD),
                                150)
                        == 36,
                "nonstackable: accepted 36 of 150");
        check(
                DeliveryInventory.insert(backpack().getNonEquipmentItems(), proto, 2304) == 2304,
                "36x64 full order");
        var out = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, lookup);
        var deliveryId = UUID.randomUUID();
        try (var db = new DatabaseService(tc, path)) {
            check(db.start().join() == DatabaseState.AVAILABLE, "H2 up");
            db.transaction(
                            c -> {
                                try (var q =
                                        c.prepareStatement(
                                                "INSERT INTO"
                                                    + " reward_delivery(delivery_id,player_uuid,item_id,item_count,source,created_at)"
                                                    + " VALUES"
                                                    + " (?,?,'minecraft:bread',150,'shop:sample',CURRENT_TIMESTAMP(6))")) {
                                    q.setBytes(1, AccountService.uuidBytes(deliveryId));
                                    q.setBytes(2, AccountService.uuidBytes(id));
                                    q.executeUpdate();
                                }
                                return null;
                            })
                    .join();
            var a = new DeliveryService(db);
            var b = new DeliveryService(db);
            var full = a.reserve(id).join();
            check(
                    full.count() == 150 && a.complete(full, null, 0).join(),
                    "no room or disconnect before handoff: all 150 retained");
            var cancelled = b.reserve(id).join();
            var marker = UUID.randomUUID();
            check(
                    cancelled.count() == 150
                            && b.beginHandoff(cancelled, marker).join()
                            && a.reserve(id).join() == null
                            && b.complete(cancelled, marker, 0).join(),
                    "disconnect after handoff simulated by zero receipt: 150 retained");
            inv.setItem(1, new ItemStack(Items.BREAD, 63));
            var named = new ItemStack(Items.BREAD, 7);
            named.set(DataComponents.CUSTOM_NAME, Component.literal("distinct"));
            inv.setItem(2, named);
            inv.setItem(35, ItemStack.EMPTY);
            var pending = a.reserve(id).join();
            marker = UUID.randomUUID();
            check(
                    pending.count() == 150 && a.beginHandoff(pending, marker).join(),
                    "first handoff");
            int inserted = DeliveryInventory.insert(slots, proto, pending.count());
            inv.setChanged();
            check(
                    inserted == 65
                            && inv.getItem(1).getCount() == 64
                            && inv.getItem(35).getCount() == 64
                            && inv.getItem(2).getCount() == 7
                            && inv.getTimesChanged() == 1,
                    "accepted exactly 65: top up 1, new stack 64, named stack unchanged");
            check(
                    a.complete(pending, marker, inserted).join()
                            && !b.complete(pending, marker, inserted).join(),
                    "partial acknowledgement exactly once");
            inv.save(out.list("Inventory", ItemStackWithSlot.CODEC));
        }
        var restored = backpack();
        restored.load(
                TagValueInput.create(ProblemReporter.DISCARDING, lookup, out.buildResult())
                        .listOrEmpty("Inventory", ItemStackWithSlot.CODEC));
        check(
                restored.getItem(1).getCount() == 64
                        && restored.getItem(35).getCount() == 64
                        && restored.getItem(2).getHoverName().getString().equals("distinct"),
                "vanilla Inventory.save/load: item counts and custom name survived");
        try (var db = new DatabaseService(tc, path)) {
            check(db.start().join() == DatabaseState.AVAILABLE, "H2 reopened");
            var a = new DeliveryService(db);
            var b = new DeliveryService(db);
            var left = b.reserve(id).join();
            var token = UUID.randomUUID();
            check(
                    left.id().equals(deliveryId)
                            && left.count() == 85
                            && a.reserve(id).join() == null
                            && b.beginHandoff(left, token).join(),
                    "reload: exactly 85 queued, concurrent reservation blocked");
            restored.setItem(3, ItemStack.EMPTY);
            restored.setItem(4, ItemStack.EMPTY);
            int inserted =
                    DeliveryInventory.insert(restored.getNonEquipmentItems(), proto, left.count());
            check(
                    inserted == 85
                            && restored.getItem(3).getCount() == 64
                            && restored.getItem(4).getCount() == 21
                            && b.complete(left, token, inserted).join()
                            && a.reserve(id).join() == null,
                    "post-reopen: 64+21 and queue empty");
            check(
                    restored.getNonEquipmentItems().stream()
                                    .filter(s -> s.is(Items.BREAD))
                                    .mapToInt(ItemStack::getCount)
                                    .sum()
                            == 220,
                    "total bread = original 70 + paid 150");
        }
    }
}
