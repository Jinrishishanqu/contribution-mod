package cn.contribution.client;

import com.mojang.blaze3d.platform.cursor.CursorTypes;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;

import java.util.List;

final class WeaponSkinCard extends AbstractWidget {
    private final Font font;
    final ItemStack item;
    private final Runnable select;
    private final List<FormattedCharSequence> lines;

    WeaponSkinCard(
            Font font, int x, int y, int width, int height, ItemStack item, Runnable select) {
        super(x, y, width, height, item.getHoverName());
        this.font = font;
        this.item = item;
        this.select = select;
        this.lines =
                font.split(
                        net.minecraft.network.chat.Component.literal(getMessage().getString()),
                        Math.max(8, width - 10));
    }

    @Override
    public void onClick(MouseButtonEvent event, boolean doubleClick) {
        select.run();
    }

    @Override
    public boolean keyPressed(KeyEvent key) {
        if (!active || !key.isSelection()) return super.keyPressed(key);
        select.run();
        return true;
    }

    @Override
    protected void extractWidgetRenderState(GuiGraphicsExtractor g, int x, int y, float delta) {
        boolean hover = isHoveredOrFocused();
        if (hover) g.requestCursor(CursorTypes.POINTING_HAND);
        UiKit.panel(
                g,
                getX(),
                getY(),
                width,
                height,
                hover ? UiKit.SELECTED : UiKit.PANEL,
                hover ? UiKit.JADE : UiKit.EDGE);
        int titleY = getBottom() - 25;
        g.fill(getX() + 5, titleY, getRight() - 5, titleY + 1, hover ? UiKit.JADE : UiKit.EDGE);
        int side = Math.max(8, Math.min(width - 12, height - 33));
        WeaponSkinScreen.largeItem(
                g, item, getX() + (width - side) / 2, getY() + (height - 25 - side) / 2, side);
        int count = Math.min(2, lines.size());
        for (int i = 0; i < count; i++) {
            var line = lines.get(i);
            g.text(
                    font,
                    line,
                    getX() + (width - font.width(line)) / 2,
                    titleY + (count == 1 ? 9 : 3) + i * 10,
                    hover ? UiKit.JADE : UiKit.TEXT,
                    false);
        }
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        defaultButtonNarrationText(output);
    }
}
