package cn.contribution.shop;

import cn.contribution.account.AccountService;
import cn.contribution.database.DatabaseService;

import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.sql.SQLException;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletionException;

final class SkinAuditChecks {
    private SkinAuditChecks() {}

    static void verify(DatabaseService db, ItemStack sword) {
        check(SkinAudit.INTERVAL == 6000, "check period in server ticks");
        int skins = 0;
        for (var item : Cosmetic.catalog().values()) {
            if (!item.skin()) continue;
            for (var pair : SkinPreview.gear(item)) {
                var stack = pair.getSecond();
                var layers = Wardrobe.layers(stack);
                check(
                        layers != null && layers.firstLocked(Set.of()) == item,
                        "detect " + item.key());
                check(
                        layers.restoreLocked(stack, Set.of(item.key())).isEmpty(),
                        "keep " + item.key());
                check(
                        ItemStack.matches(
                                layers.restoreLocked(stack, Set.of()),
                                new ItemStack(stack.getItem())),
                        "clean " + item.key() + " " + pair.getFirst());
            }
            skins++;
        }
        var slots = EnumSet.noneOf(EquipmentSlot.class);
        var empty =
                new EquippedSkins(
                        slot -> {
                            check(slots.add(slot), "duplicate scan");
                            return ItemStack.EMPTY;
                        },
                        null,
                        Set.of());
        check(
                !empty.needsConfirmation()
                        && slots.equals(
                                EnumSet.of(
                                        EquipmentSlot.MAINHAND,
                                        EquipmentSlot.OFFHAND,
                                        EquipmentSlot.HEAD,
                                        EquipmentSlot.CHEST,
                                        EquipmentSlot.LEGS,
                                        EquipmentSlot.FEET)),
                "six slots only");
        mixedChestplates();
        swappedHands(sword);
        staleAndForeign(sword);
        ownership(db);
        System.out.println(
                "SKIN_AUDIT_PASS: "
                        + skins
                        + " skins, six slots, partial wings, stale items, shared unlocks,"
                        + " rollback");
    }

    private static void mixedChestplates() {
        var chest = new ItemStack(Items.DIAMOND_CHESTPLATE);
        chest.setDamageValue(27);
        chest.set(DataComponents.GLIDER, net.minecraft.util.Unit.INSTANCE);
        var equip = chest.get(DataComponents.EQUIPPABLE);
        var id = Identifier.parse("contribution:winged/diamond");
        var original = Wardrobe.withVisuals(chest, id, id, equip, equip.equipSound());
        int count = 0;
        for (var suit : Cosmetic.catalog().values()) {
            if (!suit.armor()) continue;
            var suited = Wardrobe.apply(original, suit);
            for (var wings : Cosmetic.catalog().values()) {
                if (!wings.wings()) continue;
                var winged = Wardrobe.apply(original, wings);
                var both = Wardrobe.apply(suited, wings);
                var layers = Wardrobe.layers(both);
                check(
                        layers != null && layers.base() == suit && layers.wings() == wings,
                        "two layers");
                check(
                        layers.restoreLocked(both, Set.of(wings.key(), suit.key())).isEmpty(),
                        "keep both");
                check(
                        ItemStack.matches(winged, layers.restoreLocked(both, Set.of(wings.key()))),
                        "keep wings only");
                check(
                        ItemStack.matches(suited, layers.restoreLocked(both, Set.of(suit.key()))),
                        "keep suit only");
                check(
                        ItemStack.matches(original, layers.restoreLocked(both, Set.of())),
                        "restore ordinary winged chest");
                check(
                        ItemStack.matches(
                                original, Wardrobe.layers(winged).restoreLocked(winged, Set.of())),
                        "single wing layer");
                count++;
            }
        }
        check(count == 140, "every suit and flight skin");
    }

    private static void swappedHands(ItemStack sword) {
        var bow = new ItemStack(Items.BOW);
        bow.setDamageValue(9);
        var blade = Wardrobe.apply(sword, Cosmetic.catalog().get("skin/sword/dragon_sword_ice"));
        var ranged = Wardrobe.apply(bow, Cosmetic.catalog().get("skin/bow/atlas_solar"));
        var slots = new EnumMap<EquipmentSlot, ItemStack>(EquipmentSlot.class);
        var main = EquipmentSlot.MAINHAND;
        var off = EquipmentSlot.OFFHAND;
        slots.put(main, blade);
        slots.put(off, ranged);
        java.util.function.Function<EquipmentSlot, ItemStack> read =
                slot -> slots.getOrDefault(slot, ItemStack.EMPTY);
        var pending = new EquippedSkins(read, null, Set.of());
        slots.put(main, ranged);
        slots.put(off, blade);
        check(
                pending.restore(read, slots::put, null, Set.of()) == null
                        && slots.get(main) == ranged
                        && slots.get(off) == blade,
                "hand swap while checking ownership");
        var current = new EquippedSkins(read, null, Set.of());
        check(
                current.restore(read, slots::put, null, Set.of()) != null
                        && ItemStack.matches(slots.get(main), bow)
                        && ItemStack.matches(slots.get(off), sword),
                "both hands retain their own item, components and position");
    }

    private static void staleAndForeign(ItemStack sword) {
        var base = sword.copy();
        base.set(DataComponents.ITEM_MODEL, Identifier.parse("example:weapon"));
        var skin = Cosmetic.catalog().get("skin/sword/dragon_sword_ice");
        var dressed = Wardrobe.apply(base, skin);
        var slots = new EnumMap<EquipmentSlot, ItemStack>(EquipmentSlot.class);
        for (var slot : EquipmentSlot.values()) slots.put(slot, ItemStack.EMPTY);
        var main = EquipmentSlot.MAINHAND;
        var off = EquipmentSlot.OFFHAND;
        slots.put(main, dressed);
        slots.put(off, dressed.copy());
        check(
                !new EquippedSkins(slots::get, null, Set.of(skin.key())).needsConfirmation(),
                "cached positive");
        var pending = new EquippedSkins(slots::get, null, Set.of());
        slots.put(main, dressed.copy());
        slots.get(off).setDamageValue(1);
        check(
                pending.restore(slots::get, slots::put, null, Set.of()) == null,
                "switched identical item or damaged in place");
        var nowOwned = new EquippedSkins(slots::get, null, Set.of());
        check(
                nowOwned.needsConfirmation()
                        && nowOwned.restore(slots::get, slots::put, null, Set.of(skin.key()))
                                == null,
                "unlock while awaiting DB");
        var using = new EquippedSkins(slots::get, off, Set.of());
        check(
                using.restore(slots::get, slots::put, main, Set.of()) == null,
                "active hand before or after lookup");
        var review = new EquippedSkins(slots::get, null, Set.of());
        slots.put(off, base.copy());
        check(
                review.restore(slots::get, slots::put, null, Set.of()).contains(skin.name())
                        && ItemStack.matches(slots.get(main), base),
                "independent slots, original model, enchantments and data");
        check(Wardrobe.layers(base) == null, "foreign item model");
        var wrongItem = new ItemStack(Items.STICK);
        wrongItem.set(DataComponents.ITEM_MODEL, dressed.get(DataComponents.ITEM_MODEL));
        check(Wardrobe.layers(wrongItem) == null, "foreign carrier");
        var unknown = sword.copy();
        unknown.set(
                DataComponents.ITEM_MODEL,
                Identifier.parse("contribution:wardrobe/skin/sword/unknown"));
        check(Wardrobe.layers(unknown) == null, "unknown style");
    }

    private static void ownership(DatabaseService db) {
        var id = UUID.randomUUID();
        check(SkinAudit.load(db, id).join() == null, "missing account is not a denial");
        new AccountService(db, "audit").registerPlayer(id, "SkinAuditor").join();
        check(SkinAudit.load(db, id).join().isEmpty(), "empty wardrobe");
        var key = "skin/elytra/luna";
        try {
            CosmeticGrants.transaction(
                            db,
                            (c, grants) -> {
                                grants.insert(c, id, key, UUID.randomUUID());
                                throw new SQLException("test rollback");
                            })
                    .join();
            throw new AssertionError("expected rollback");
        } catch (CompletionException expected) {
            check(
                    expected.getCause().getCause() instanceof SQLException cause
                            && "test rollback".equals(cause.getMessage()),
                    "rollback after insert");
            check(SkinAudit.load(db, id).join().isEmpty(), "rollback");
        }
        CosmeticGrants.transaction(
                        db,
                        (c, grants) -> {
                            grants.insert(c, id, key, UUID.randomUUID());
                            return null;
                        })
                .join();
        check(
                SkinAudit.load(db, id).join().equals(Set.of(key)),
                "confirmed by UUID, independent of equipped flag");
    }

    private static void check(boolean value, String what) {
        if (!value) throw new AssertionError(what);
    }
}
