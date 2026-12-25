package cn.contribution.client;

import com.mojang.blaze3d.platform.cursor.CursorTypes;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.function.BooleanSupplier;

/** One stable checkbox widget for market rows and industry filter options. */
final class StockChoiceWidget extends AbstractWidget {
    private final Font font;
    private final String label;
    private final BooleanSupplier selected;
    private final Runnable toggle;

    StockChoiceWidget(
            Font font,
            int x,
            int y,
            int width,
            int height,
            Component label,
            BooleanSupplier selected,
            Runnable toggle) {
        super(x, y, width, height, label);
        this.font = font;
        this.label = label.getString();
        this.selected = selected;
        this.toggle = toggle;
    }

    @Override
    public boolean keyPressed(net.minecraft.client.input.KeyEvent key) {
        if (!active || !visible || !key.isSelection()) return super.keyPressed(key);
        toggle.run();
        return true;
    }

    @Override
    public void onClick(MouseButtonEvent event, boolean doubleClick) {
        toggle.run();
    }

    @Override
    protected void extractWidgetRenderState(
            GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        boolean checked = selected.getAsBoolean();
        boolean hot = isHoveredOrFocused();
        if (hot) graphics.requestCursor(CursorTypes.POINTING_HAND);
        if (!label.isEmpty() && (hot || checked)) {
            UiKit.panel(
                    graphics,
                    getX(),
                    getY(),
                    width,
                    height,
                    UiKit.SELECTED,
                    hot ? UiKit.JADE : UiKit.EDGE);
        }
        int boxX = getX() + (label.isEmpty() ? (width - 11) / 2 : 4);
        int boxY = getY() + (height - 11) / 2;
        UiKit.panel(
                graphics,
                boxX,
                boxY,
                11,
                11,
                checked ? UiKit.JADE : UiKit.INK,
                hot ? UiKit.TEXT : checked ? UiKit.JADE : UiKit.MUTED);
        if (checked) {
            for (int i = 0; i < 3; i++)
                graphics.fill(boxX + 2 + i, boxY + 5 + i, boxX + 3 + i, boxY + 7 + i, UiKit.INK);
            for (int i = 1; i <= 4; i++)
                graphics.fill(boxX + 4 + i, boxY + 7 - i, boxX + 5 + i, boxY + 9 - i, UiKit.INK);
        }
        if (!label.isEmpty())
            UiKit.label(
                    graphics,
                    font,
                    label,
                    getX() + 19,
                    getY() + (height - font.lineHeight) / 2,
                    width - 22,
                    checked ? UiKit.JADE : UiKit.TEXT);
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        defaultButtonNarrationText(output);
    }
}
