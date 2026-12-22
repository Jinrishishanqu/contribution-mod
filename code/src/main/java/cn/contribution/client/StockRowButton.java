package cn.contribution.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;

/** A single accessible target for each row, distinct from its batch checkbox. */
final class StockRowButton extends Button {
    private Tooltip tooltip;

    void quoteTooltip(Tooltip next) {
        if (next == tooltip) return;
        tooltip = next;
        setTooltip(next);
        setTooltipDelay(java.time.Duration.ofMillis(450));
    }

    StockRowButton(int x, int y, int w, int h, Runnable open) {
        super(x, y, w, h, Component.literal("查看行情"), b -> open.run(), DEFAULT_NARRATION);
    }

    @Override
    protected void extractContents(GuiGraphicsExtractor g, int mx, int my, float delta) {
        if (isFocused() && !isHovered())
            g.outline(getX(), getY(), getWidth(), getHeight(), UiKit.JADE);
    }
}
