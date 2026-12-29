package cn.contribution.raid;

import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Unit;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;

import java.util.UUID;

/** The backend owns only temporary marked stacks. Warehouse contents never come from player NBT. */
final class RaidGear {
    static final String MARK = "contribution_raid";

    private RaidGear() {}

    static ItemStack icon(String id) {
        return new ItemStack(
                BuiltInRegistries.ITEM
                        .getOptional(Identifier.withDefaultNamespace(id))
                        .orElseThrow());
    }

    static ItemStack make(UUID run, String key, String icon, String label, String help) {
        // CompassItem replaces ITEM_NAME whenever a lodestone is set in 26.3.
        // A plain carrier can render the same tracking needle and keep the terminal's name.
        boolean terminal = key.equals("guide");
        ItemStack stack = icon(terminal ? "paper" : icon);
        if (terminal) stack.set(DataComponents.ITEM_MODEL, Identifier.withDefaultNamespace(icon));
        RaidArt.issue(stack, key);
        stack.set(
                DataComponents.ITEM_NAME, Component.literal(label).withStyle(ChatFormatting.GOLD));
        stack.set(
                DataComponents.LORE,
                new ItemLore(
                        java.util.List.of(
                                Component.literal(help)
                                        .withStyle(ChatFormatting.AQUA)
                                        .withStyle(s -> s.withItalic(false)))));
        if (stack.isDamageableItem()) stack.set(DataComponents.UNBREAKABLE, Unit.INSTANCE);
        CustomData.update(
                DataComponents.CUSTOM_DATA,
                stack,
                tag -> {
                    tag.putString(MARK, run.toString());
                    tag.putString("raid_slot", key);
                });
        return stack;
    }

    static boolean issued(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data != null && data.copyTag().contains(MARK);
    }

    static String key(ItemStack stack, UUID run) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) return "";
        var tag = data.copyTag();
        return tag.getStringOr(MARK, "").equals(run.toString())
                ? tag.getStringOr("raid_slot", "")
                : "";
    }

    static ItemStack supply(UUID run, Goods g) {
        var stack = make(run, g.key(), g.icon, g.title, g.use);
        RaidEquipment.prepare(stack, g);
        if (g == Goods.REST || g == Goods.PARASOL || g == Goods.SCOUT) {
            int color = g == Goods.REST ? 0x458553 : g == Goods.PARASOL ? 0xB8517A : 0x32898E;
            stack.set(
                    DataComponents.DYED_COLOR,
                    new net.minecraft.world.item.component.DyedItemColor(color));
        }
        return stack;
    }

    static void give(ServerPlayer player, UUID run, RaidAccount.Kit kit) {
        var inventory = player.getInventory();
        var weapon = kit.weapon();
        boolean ranged = weapon != null && weapon.ranged();
        inventory.setItem(
                0,
                weapon != null && !ranged
                        ? supply(run, weapon)
                        : make(run, "knife", "stone_sword", "巡检短剑", "近战 · 注意蓄力"));
        inventory.setItem(
                1, ranged ? supply(run, weapon) : make(run, "bow", "bow", "巡检短弓", "拉满远射"));
        if (weapon == Goods.RAIL) {
            var piercing =
                    player.registryAccess()
                            .lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT)
                            .getOrThrow(net.minecraft.world.item.enchantment.Enchantments.PIERCING);
            inventory.getItem(1).enchant(piercing, 3);
        }
        var arrows = make(run, "arrows", "arrow", "巡检箭", "仅供本次行动");
        arrows.setCount(ranged ? 36 : 18);
        inventory.setItem(9, arrows);
        inventory.setItem(2, make(run, "first_aid", "red_dye", "应急药包", "右键恢复 3 颗心 · 每局一次"));
        int index = 3;
        for (var g : kit.items())
            if (g.type == Goods.Type.TOOL) inventory.setItem(index++, supply(run, g));
        inventory.setItem(7, RaidEquipment.axe(run));
        inventory.setItem(
                8,
                make(
                        run,
                        "guide",
                        "compass",
                        "行动终端",
                        RaidOutfit.manual(kit.armor())
                                ? "右键携行袋 · 潜行右键发动" + kit.armor().title
                                : "右键查看携行袋和撤离路线"));
        player.setItemSlot(
                EquipmentSlot.CHEST,
                kit.armor() == null
                        ? make(run, "jacket", "leather_chestplate", "巡检背心", "基础防护")
                        : supply(run, kit.armor()));
        player.setItemSlot(EquipmentSlot.FEET, make(run, "boots", "leather_boots", "绝缘靴", "基础防护"));
        select(player, 0);
    }

    // Vanilla's full inventory update does not include the selected hotbar index.
    static void select(ServerPlayer player, int index) {
        player.getInventory().setSelectedSlot(index);
        player.connection.send(
                new net.minecraft.network.protocol.game.ClientboundSetHeldSlotPacket(index));
        player.inventoryMenu.broadcastFullState();
    }

    static boolean empty(ServerPlayer p) {
        if (!p.containerMenu.getCarried().isEmpty()) return false;
        // Includes the four crafting slots and equipment, even if a client never closed its
        // inventory.
        for (var slot : p.inventoryMenu.slots) if (slot.hasItem()) return false;
        return p.getInventory().isEmpty();
    }

    static void clean(ServerPlayer player) {
        player.stopUsingItem();
        if (player.containerMenu instanceof RaidLootMenu) player.closeContainer();
        if (issued(player.containerMenu.getCarried()))
            player.containerMenu.setCarried(ItemStack.EMPTY);
        if (player.containerMenu != player.inventoryMenu) player.closeContainer();
        for (var slot : player.inventoryMenu.slots)
            if (issued(slot.getItem())) slot.set(ItemStack.EMPTY);
        var inventory = player.getInventory();
        for (int k = 0; k < inventory.getContainerSize(); k++)
            if (issued(inventory.getItem(k))) inventory.setItem(k, ItemStack.EMPTY);
        player.inventoryMenu.broadcastFullState();
    }

    static void restore(ServerPlayer p) {
        p.stopRiding();
        p.removeAllEffects();
        p.clearFire();
        p.setTicksFrozen(0);
        p.setHealth(p.getMaxHealth());
        p.getFoodData().setFoodLevel(20);
        p.getFoodData().setSaturation(4);
        p.setDeltaMovement(0, 0, 0);
        p.resetFallDistance();
        p.setInvulnerableTime(20);
    }
}
