package cn.contribution.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.util.Map;

/** The optional client paints only its own controls. No global sprite or button replacements. */
final class UiKit {
    static final int BG = 0xFF0D1B22, INK = 0xFF08151C;
    static final int PANEL = 0xFF172D35, ALT = 0xFF13262E, RAISED = 0xFF203C43;
    static final int EDGE = 0xFF3A5960, SELECTED = 0xFF204B49;
    static final int TEXT = 0xFFF0F4EC, MUTED = 0xFFA4BFC1;
    static final int JADE = 0xFF67E1BE, GOLD = 0xFFFFD482;
    static final int RED = 0xFFFF8A85, GREEN = 0xFF76E2A1;
    private static final Map<String, Identifier> ICONS =
            java.util.stream.Stream.of(
                            "home",
                            "account",
                            "history",
                            "industries",
                            "checkin",
                            "ranking",
                            "admin",
                            "shop",
                            "stock",
                            "skin")
                    .collect(
                            java.util.stream.Collectors.toUnmodifiableMap(
                                    n -> n,
                                    n ->
                                            Identifier.fromNamespaceAndPath(
                                                    "contribution", "ui/" + n)));

    private UiKit() {}

    static void icon(GuiGraphicsExtractor g, String key, int x, int y) {
        g.blitSprite(
                RenderPipelines.GUI_TEXTURED,
                ICONS.getOrDefault(key, ICONS.get("home")),
                x,
                y,
                16,
                16);
    }

    static void background(GuiGraphicsExtractor g, int w, int h) {
        g.fillGradient(0, 0, w, h, 0xFB10262C, 0xFC0A161F);
        g.fill(0, 0, w, 1, EDGE);
        g.fill(0, 0, Math.min(84, w), 1, JADE);
        g.fill(0, h - 1, w, h, INK);
    }

    /** One-pixel notches and a recessed lower edge. Coordinates are in GUI pixels. */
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
            if (tooltip != null) result.setTooltip(tooltip);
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
        private boolean clipped;

        KeyButton(int x, int y, int w, int h, Component caption, OnPress press, int tone) {
            super(x, y, w, h, caption, press, DEFAULT_NARRATION);
            this.tone = tone;
        }

        @Override
        protected void extractContents(
                GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
            boolean hot = active && isHoveredOrFocused();
            int x = getX(), y = getY(), w = getWidth(), h = getHeight();
            int tint = tone == 2 ? RED : JADE;
            int edge = !active ? 0xFF2D4348 : hot ? TEXT : tone == 0 ? EDGE : tint;
            int fill =
                    !active
                            ? ALT
                            : tone == 1
                                    ? (hot ? 0xFF94F6D4 : JADE)
                                    : tone == 2
                                            ? (hot ? 0xFF663839 : 0xFF432D32)
                                            : hot ? SELECTED : RAISED;
            int text = !active ? 0xFF809799 : tone == 1 ? INK : tone == 2 ? RED : hot ? JADE : TEXT;
            panel(g, x, y, w, h, fill, edge);
            g.fill(
                    x + 2,
                    y + h - 2,
                    x + w - 2,
                    y + h - 1,
                    tone == 1 && active ? 0xFF3AAF94 : 0x55000000);
            if (hot && tone == 0) g.fill(x + 2, y + 3, x + 4, y + h - 3, JADE);
            Font font = Minecraft.getInstance().font;
            if (source != getMessage() || measuredWidth != w) {
                source = getMessage();
                measuredWidth = w;
                String full = source.getString();
                label = fit(font, full, w - 8);
                clipped = !label.equals(full);
                textWidth = font.width(label);
            }
            g.text(font, label, x + (w - textWidth) / 2, y + (h - 8) / 2, text, false);
            if (clipped && isHovered()) g.setTooltipForNextFrame(font, source, mouseX, mouseY);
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
