package cn.contribution.raid;

import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Real vanilla 9×6 protocol. Display stacks are never taken from a player or moved to a player. */
final class RaidChest extends ChestMenu {
    private final RaidConsole console;
    private final ServerPlayer owner;
    private final UUID token;

    private RaidChest(
            int id, Inventory inv, ServerPlayer player, RaidConsole console, RaidFrame frame) {
        super(MenuType.GENERIC_9x6, id, inv, contents(frame), 6);
        this.console = console;
        this.owner = player;
        this.token = frame.token();
    }

    static void show(ServerPlayer player, RaidConsole console, RaidFrame frame) {
        player.openMenu(
                new SimpleMenuProvider(
                        (id, inv, p) -> new RaidChest(id, inv, player, console, frame),
                        header(frame)));
    }

    private static Component header(RaidFrame frame) {
        String badge = frame.balance().split("  ·  ", 2)[0];
        return Component.literal(frame.title())
                .withColor(0x243841)
                .append(Component.literal("  " + badge).withColor(0x175D54));
    }

    static SimpleContainer contents(RaidFrame frame) {
        var inv = new SimpleContainer(54);
        for (var c : frame.cells()) {
            ItemStack item = RaidGear.icon(c.icon());
            RaidArt.style(item, c.name());
            ChatFormatting color =
                    switch (c.tone()) {
                        case GOLD -> ChatFormatting.GOLD;
                        case JADE -> ChatFormatting.AQUA;
                        case WARN -> ChatFormatting.RED;
                        case NORMAL -> ChatFormatting.WHITE;
                        case QUIET -> ChatFormatting.GRAY;
                    };
            item.set(
                    DataComponents.ITEM_NAME,
                    Component.literal((c.selected() ? "◆ " : "") + c.name())
                            .withStyle(color, ChatFormatting.BOLD));
            var info = new ArrayList<Component>();
            line(info, c.caption(), ChatFormatting.YELLOW);
            for (var text : c.lines()) line(info, text, ChatFormatting.GRAY);
            if (c.slot() <= 8 || c.slot() >= 45) {
                line(info, frame.note(), ChatFormatting.WHITE);
                line(info, frame.balance(), ChatFormatting.AQUA);
            }
            item.set(DataComponents.LORE, new ItemLore(info));
            if (c.selected()) item.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
            inv.setItem(c.slot(), item);
        }
        return inv;
    }

    private static void line(List<Component> out, String text, ChatFormatting color) {
        for (int n = 0; n < text.length(); n += 24)
            out.add(
                    Component.literal(text.substring(n, Math.min(n + 24, text.length())))
                            .withStyle(color)
                            .withStyle(s -> s.withItalic(false)));
    }

    @Override
    public void clicked(int slot, int button, ContainerInput input, Player player) {
        if (owner != player || owner.containerMenu != this) return;
        if (input == ContainerInput.PICKUP && button == 0 && slot >= 0 && slot < 54)
            console.click(owner, token, slot, true);
        sendAllDataToRemote();
    }

    @Override
    public ItemStack quickMoveStack(Player player, int slot) {
        return ItemStack.EMPTY;
    }

    @Override
    public boolean stillValid(Player player) {
        return owner == player && console.valid(owner, token);
    }

    @Override
    public void removed(Player player) {
        super.removed(player);
        if (player == owner) console.closed(owner, token);
    }
}
