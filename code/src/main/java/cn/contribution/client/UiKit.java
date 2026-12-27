package cn.contribution.client;

import cn.contribution.ui.DialogStyle;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.Map;

/** The optional client paints only its own controls. No global sprite or button replacements. */
final class UiKit {
    static final long CONFIRM_DELAY_NANOS = 350_000_000L;
    static final int NAV_WIDTH = 52, NAV_HEIGHT = 20, NAV_GAP = 4, NAV_BOTTOM = 9;
    static final int BG = 0xFF14161C, INK = 0xFF101117;
    static final int PANEL = 0xFF232731, ALT = 0xFF1B1E26, RAISED = 0xFF303643;
    static final int EDGE = 0xFF404754, SELECTED = 0xFF374454;
    private static final int ALPHA = 0xFF000000;
    static final int TEXT = ALPHA | DialogStyle.TEXT, MUTED = ALPHA | DialogStyle.MUTED;
    static final int JADE = ALPHA | DialogStyle.JADE, GOLD = ALPHA | DialogStyle.GOLD;
    static final int RED = ALPHA | DialogStyle.RED, GREEN = ALPHA | DialogStyle.GREEN;

    private UiKit() {}

    // Only create stacks once the first in-game screen is drawn and components are bound.
    // Leave model resolution, lighting and pack reloads to Minecraft's inventory renderer.
    private static final class Icons {
        static final Map<String, ItemStack> STACKS =
                DialogStyle.iconKeys().stream()
                        .collect(
                                java.util.stream.Collectors.toUnmodifiableMap(
                                        key -> key,
                                        key ->
                                                new ItemStack(
                                                        BuiltInRegistries.ITEM.getValue(
                                                                DialogStyle.inventoryItem(key)))));
    }

    static void largeItem(GuiGraphicsExtractor g, ItemStack item, int x, int y, int side) {
        if (item.isEmpty() || side <= 0) return;
        g.enableScissor(x, y, x + side, y + side);
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale(side / 16.0f);
        g.item(item, 0, 0);
        g.pose().popMatrix();
        g.disableScissor();
    }

    static void icon(GuiGraphicsExtractor g, String key, int x, int y) {
        g.item(Icons.STACKS.getOrDefault(key, Icons.STACKS.get("home")), x, y);
    }

    static void heading(
            GuiGraphicsExtractor g, Font font, int x, int y, int right, String key, String title) {
        icon(g, key, x, y - 4);
        label(g, font, title, x + 22, y, right - x - 22, GOLD);
    }

    /** The rightmost part of the 27 px strip is reserved for the screen's native controls. */
    static void header(
            GuiGraphicsExtractor g,
            Font font,
            int left,
            int top,
            int right,
            String key,
            String title,
            int textRight,
            String status,
            int statusColor) {
        g.fill(left, top, right, top + 26, PANEL);
        g.fill(left, top + 26, right, top + 27, EDGE);
        g.fill(left + 9, top + 26, left + 27, top + 27, GOLD);
        int statusWidth = Math.min(font.width(status), Math.max(0, textRight - left - 88));
        int statusX = textRight - statusWidth;
        heading(
                g,
                font,
                left + 10,
                top + 9,
                statusWidth == 0 ? textRight : statusX - 7,
                key,
                title);
        if (statusWidth > 0) label(g, font, status, statusX, top + 9, statusWidth, statusColor);
    }

    static void openHome() {
        var connection = Minecraft.getInstance().getConnection();
        if (connection == null) return;
        ClientUiMonitor.request();
        connection.sendCommand("contribution");
    }

    static Button homeButton(int right) {
        return button(Component.literal("首页"), b -> openHome())
                .tooltip(Tooltip.create(Component.literal("返回贡献值首页")))
                .bounds(right - 72, 4, 34, 18)
                .build();
    }

    static Button closeButton(int right, Runnable close) {
        return button(Component.literal("关闭"), b -> close.run())
                .tooltip(Tooltip.create(Component.literal("关闭所有页面")))
                .bounds(right - 34, 4, 34, 18)
                .build();
    }

    static void background(GuiGraphicsExtractor g, int w, int h) {
        g.fillGradient(0, 0, w, h, 0xF720242D, 0xFC101217);
    }

    /** Quiet cut corners; a single accent is reserved for the focused or primary action. */
    static void panel(GuiGraphicsExtractor g, int x, int y, int w, int h, int fill, int edge) {
        if (w < 4 || h < 4) return;
        g.fill(x + 1, y, x + w - 1, y + h, edge);
        g.fill(x, y + 1, x + w, y + h - 1, edge);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, fill);
    }

    static void label(
            GuiGraphicsExtractor g,
            Font font,
            String value,
            int x,
            int y,
            int maxWidth,
            int color) {
        if (maxWidth <= 0) return;
        g.text(font, fit(font, value, maxWidth), x, y, color, false);
    }

    static String fit(Font font, String text, int maxWidth) {
        if (font.width(text) <= maxWidth) return text;
        int available = maxWidth - font.width("…");
        return available <= 0
                ? font.plainSubstrByWidth(text, Math.max(maxWidth, 0))
                : font.plainSubstrByWidth(text, available) + "…";
    }

    static Builder button(Component text, Button.OnPress press) {
        return new Builder(text, press, 0);
    }

    static Builder primary(Component text, Button.OnPress press) {
        return new Builder(text, press, 1);
    }

    static Builder danger(Component text, Button.OnPress press) {
        return new Builder(text, press, 2);
    }

    static final class Builder {
        private final Component text;
        private final Button.OnPress press;
        private final int tone;
        private int x, y, w = 150, h = 20;
        private Tooltip tooltip;

        Builder(Component text, Button.OnPress press, int tone) {
            this.text = text;
            this.press = press;
            this.tone = tone;
        }

        Builder bounds(int x, int y, int w, int h) {
            return pos(x, y).size(w, h);
        }

        Builder pos(int x, int y) {
            this.x = x;
            this.y = y;
            return this;
        }

        Builder size(int w, int h) {
            this.w = w;
            this.h = h;
            return this;
        }

        Builder width(int w) {
            this.w = w;
            return this;
        }

        Builder tooltip(Tooltip tooltip) {
            this.tooltip = tooltip;
            return this;
        }

        Button build() {
            var result = new KeyButton(x, y, w, h, text, press, tone);
            if (tooltip != null) {
                result.setTooltip(tooltip);
                result.hasTooltip = true;
            }
            return result;
        }
    }

    /** Keep the native press, focus, narration and input semantics. */
    private static final class KeyButton extends Button {
        private final int tone;
        private Component source;
        private String label;
        private int measuredWidth = -1;
        private int textWidth;
        private int intent;
        private boolean clipped, hasTooltip;

        KeyButton(int x, int y, int w, int h, Component caption, OnPress press, int tone) {
            super(x, y, w, h, caption, press, DEFAULT_NARRATION);
            this.tone = tone;
            setTooltipDelay(java.time.Duration.ofMillis(350));
        }

        @Override
        protected void extractContents(
                GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
            boolean hot = active && isHoveredOrFocused();
            int x = getX(), y = getY(), w = getWidth(), h = getHeight();
            Font font = Minecraft.getInstance().font;
            if (source != getMessage() || measuredWidth != w) {
                source = getMessage();
                measuredWidth = w;
                String full = source.getString();
                label = fit(font, full, w - 8);
                clipped = !label.equals(full);
                textWidth = font.width(label);
                intent = ALPHA | DialogStyle.tone(full);
            }
            boolean destructive = tone == 2 || intent == RED;
            boolean solid = tone == 1 && !destructive;
            int tint = destructive ? RED : (solid || intent == GOLD) ? GOLD : JADE;
            int edge =
                    !active ? PANEL : hot ? GOLD : solid ? tint : destructive ? 0xFF995359 : EDGE;
            int fill, text;
            if (!active) {
                fill = ALT;
                text = 0xFF909AAA;
            } else if (destructive) {
                fill = hot ? 0xFF663839 : 0xFF432D32;
                text = RED;
            } else if (solid) {
                fill = hot ? 0xFFFFE2A8 : tint;
                text = INK;
            } else {
                fill = hot ? SELECTED : intent == MUTED ? PANEL : RAISED;
                text = hot ? TEXT : intent == MUTED ? 0xFFD3DAE3 : intent;
            }
            panel(g, x, y, w, h, fill, edge);
            if (solid && active) g.fill(x + 2, y + h - 2, x + w - 2, y + h - 1, 0x33000000);
            g.text(font, label, x + (w - textWidth) / 2, y + (h - 8) / 2, text, false);
            if (clipped && isHoveredOrFocused() && !hasTooltip)
                g.setTooltipForNextFrame(font, source, mouseX, mouseY);
        }
    }

    /** Keep the vanilla editor (IME, caret, selection, shortcuts and narration). */
    static final class Field extends EditBox {
        Field(Font font, int x, int y, int w, int h, Component title) {
            super(font, x, y, w, h, title);
            setTextColor(TEXT);
            setTextColorUneditable(MUTED);
            setTextShadow(false);
        }

        @Override
        public void extractWidgetRenderState(
                GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
            super.extractWidgetRenderState(g, mouseX, mouseY, delta);
            g.outline(
                    getX(),
                    getY(),
                    getWidth(),
                    getHeight(),
                    isFocused() ? JADE : isHovered() ? MUTED : EDGE);
        }
    }
}
