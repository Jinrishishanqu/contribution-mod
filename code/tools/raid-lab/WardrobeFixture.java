package cn.contribution.raid;

import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Disposable world only. The player receives actual issued stacks, never a hand-built lookalike.
 */
public final class WardrobeFixture {
    private static final Path REQUEST = Path.of("kit.request");
    private static final Path REPLY = Path.of("kit.reply");
    private static String last = "";

    private WardrobeFixture() {}

    public static void poll(ServerPlayer player) {
        if (player.tickCount % 3 != 0 || !Files.isRegularFile(REQUEST)) return;
        try {
            String request = Files.readString(REQUEST).trim();
            if (request.isEmpty() || request.equals(last)) return;
            var args = request.split(" ");
            last = request;
            var terminal = player.getInventory().getItem(8);
            var metadata = terminal.get(DataComponents.CUSTOM_DATA);
            var id = UUID.fromString(metadata.copyTag().getStringOr(RaidGear.MARK, ""));
            if (!RaidGear.key(terminal, id).equals("guide"))
                throw new AssertionError("No terminal");
            String result =
                    switch (args[1]) {
                        case "catalog" -> catalog(player, id, Integer.parseInt(args[2]));
                        case "outfit" -> {
                            var stack = RaidGear.supply(id, Goods.from(args[2]));
                            player.setItemSlot(EquipmentSlot.CHEST, stack);
                            yield args[2];
                        }
                        default -> throw new IllegalArgumentException(request);
                    };
            Files.writeString(REPLY, args[0] + " " + result);
        } catch (Exception | AssertionError ex) {
            try {
                Files.writeString(REPLY, "ERROR " + ex);
            } catch (IOException failure) {
                throw new IllegalStateException(failure);
            }
        }
    }

    private static String catalog(ServerPlayer player, UUID id, int page) {
        var inventory = player.getInventory();
        var all = new ArrayList<ItemStack>();
        for (int slot : new int[] {0, 1, 2, 7, 8, 9}) all.add(inventory.getItem(slot));
        all.add(player.getItemBySlot(EquipmentSlot.CHEST));
        all.add(player.getItemBySlot(EquipmentSlot.FEET));
        for (var goods : Goods.values()) {
            var equipped = RaidGear.supply(id, goods);
            var loot = RaidGear.make(id, "loot/" + goods.key(), goods.icon, goods.title, goods.use);
            for (var stack : List.of(equipped, loot)) {
                var name = stack.get(DataComponents.ITEM_NAME);
                if (name == null
                        || stack.getCustomName() != null
                        || stack.getStyledHoverName().getStyle().isItalic()
                        || !stack.getHoverName().getString().equals(goods.title)
                        || !name.getString().equals(goods.title))
                    throw new AssertionError(
                            "Unexpected item name " + goods.key() + " " + stack.getHoverName());
                var base = RaidGear.icon(goods.icon);
                var actual = stack.get(DataComponents.EQUIPPABLE);
                var source = base.get(DataComponents.EQUIPPABLE);
                if (goods.type == Goods.Type.ARMOR) {
                    if (!actual.assetId()
                                    .orElseThrow()
                                    .identifier()
                                    .toString()
                                    .equals("contribution:raid/" + goods.key())
                            || actual.slot() != source.slot()
                            || !actual.equipSound().equals(source.equipSound())
                            || actual.dispensable() != source.dispensable()
                            || actual.swappable() != source.swappable()
                            || actual.equipOnInteract() != source.equipOnInteract()
                            || actual.damageOnHurt() != source.damageOnHurt())
                        throw new AssertionError("Equipment drift " + goods.key());
                } else if (!java.util.Objects.equals(actual, source))
                    throw new AssertionError(
                            "Cosmetic equipment on a non-armor item " + goods.key());
            }
            all.add(equipped);
        }
        int start = page * 54, end = Math.min(start + 54, all.size());
        var chest = new SimpleContainer(54);
        for (int i = start; i < end; i++) chest.setItem(i - start, all.get(i).copy());
        player.openMenu(
                new SimpleMenuProvider(
                        (n, inv, p) -> ChestMenu.sixRows(n, inv, chest),
                        Component.literal("行动物品  " + (page + 1) + "/3")));
        return (end - start) + " " + all.size();
    }
}
