package cn.contribution.client;

import cn.contribution.ui.ShopSection;

import com.mojang.blaze3d.platform.cursor.CursorTypes;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.function.BooleanSupplier;

/** Quiet navigation sections, intentionally separate from transaction buttons. */
final class ShopTab extends Button {
    private final BooleanSupplier selected;
    private final ItemStack icon;
    private final boolean centered;

    ShopTab(
            int x,
            int y,
            int w,
            int h,
            String label,
            Item item,
            boolean centered,
            BooleanSupplier selected,
            OnPress press) {
        super(x, y, w, h, Component.literal(label), press, DEFAULT_NARRATION);
        this.selected = selected;
        this.icon = item == null ? ItemStack.EMPTY : new ItemStack(item);
        this.centered = centered;
    }

    static Item categoryIcon(ShopSection section, boolean management) {
        return switch (section) {
            case ALL -> Items.CHEST;
            case ANIMATED -> Items.BLAZE_POWDER;
            case ARMOR -> Items.DIAMOND_CHESTPLATE;
            case SKINS -> Items.DIAMOND_SWORD;
            case DISPLAY -> Items.PAINTING;
            case FUN -> Items.SPYGLASS;
            case ORDINARY -> Items.BUNDLE;
            case PERSONAL -> management ? Items.BARRIER : Items.ENDER_CHEST;
        };
    }

    @Override
    protected void extractContents(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        var font = Minecraft.getInstance().font;
        int x = getX(), y = getY(), w = getWidth(), h = getHeight();
        boolean current = selected.getAsBoolean(), hot = isHoveredOrFocused();
        if (hot) g.requestCursor(CursorTypes.POINTING_HAND);
        if (hot || current) g.fill(x, y, x + w, y + h, hot ? UiKit.RAISED : UiKit.SELECTED);
        if (current) g.fill(x, y + 2, x + 2, y + h - 2, UiKit.GOLD);
        if (isFocused()) g.outline(x, y, w, h, UiKit.GOLD);
        String name = getMessage().getString();
        int gutter = icon.isEmpty() ? 0 : 20;
        int start = centered ? x + Math.max(2, (w - font.width(name) - gutter) / 2) : x + 7;
        if (gutter > 0) g.item(icon, start, y + (h - 16) / 2);
        UiKit.label(
                g,
                font,
                name,
                start + gutter,
                y + (h - 8) / 2,
                x + w - start - gutter - 2,
                current || hot ? UiKit.GOLD : UiKit.TEXT);
    }
}
