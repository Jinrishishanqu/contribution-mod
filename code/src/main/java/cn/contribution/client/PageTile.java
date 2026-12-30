package cn.contribution.client;

import cn.contribution.ui.DialogStyle;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import net.minecraft.server.dialog.CommonButtonData;
import net.minecraft.util.FormattedCharSequence;

import java.util.List;

/** Directory cards have a second line. Records keep the server's colored status and numbers. */
final class PageTile extends Button {
    private final Font font;
    private final String icon;
    private final FormattedCharSequence badge;
    private final int badgeWidth;
    private final boolean badgeOnTitle;
    private final List<FormattedCharSequence> lines;

    PageTile(Font font, CommonButtonData data, int width, boolean directory, OnPress press) {
        super(0, 0, width, 20, data.label(), press, DEFAULT_NARRATION);
        this.font = font;
        String name = data.label().getString().strip();
        icon = directory ? DialogStyle.iconKey(name) : null;
        int available = width - (icon == null ? 16 : 38);
        // A short final status or payout is more useful aligned across rows. Keep the
        // original styled label (and its narration) for anything that does not fit.
        var label = DialogStyle.original(data.label()).copy();
        var detail = DialogStyle.recordDetail(data);
        badgeOnTitle = detail.isPresent();
        var parts = label.getSiblings();
        Component tail = parts.isEmpty() ? null : parts.getLast();
        if (!directory
                && tail != null
                && tail.getStyle().getColor() != null
                && tail.getStyle().getColor().getValue() != DialogStyle.TEXT
                && font.width(tail) <= 94
                && font.width(label) + 20 <= available
                && !name.contains("\n")
                && !tail.getString().strip().equals(name)
                && !tail.getString().isBlank()) {
            badge = parts.removeLast().getVisualOrderText();
            badgeWidth = font.width(badge);
        } else {
            badge = null;
            badgeWidth = 0;
        }
        if (directory) {
            String hint = data.tooltip().map(Component::getString).orElse("");
            lines =
                    List.of(
                            Component.literal(UiKit.fit(font, name, available))
                                    .getVisualOrderText(),
                            Component.literal(UiKit.fit(font, hint, available))
                                    .withColor(DialogStyle.MUTED)
                                    .getVisualOrderText());
            setHeight(36);
        } else {
            if (detail.isPresent()) {
                var rows = new java.util.ArrayList<>(font.split(label, available - badgeWidth));
                rows.addAll(font.split(detail.get(), available));
                lines = List.copyOf(rows);
            } else lines = font.split(label, available - badgeWidth);
            setHeight(Math.max(23, 12 * lines.size() + 10));
        }
        setTooltipDelay(java.time.Duration.ofMillis(350));
        data.tooltip()
                .filter(t -> detail.isEmpty() && (!directory || font.width(t) > available))
                .ifPresent(t -> setTooltip(Tooltip.create(t)));
    }

    @Override
    protected void extractContents(GuiGraphicsExtractor g, int mx, int my, float delta) {
        boolean hot = isHoveredOrFocused();
        int x = getX(), y = getY(), w = getWidth(), h = getHeight();
        UiKit.panel(
                g, x, y, w, h, hot ? UiKit.SELECTED : UiKit.RAISED, hot ? UiKit.GOLD : UiKit.EDGE);
        int baseline = y + (h - 12 * lines.size()) / 2 + 2;
        if (badge != null)
            g.text(
                    font,
                    badge,
                    x + w - 8 - badgeWidth,
                    badgeOnTitle ? baseline : y + (h - 8) / 2,
                    UiKit.TEXT,
                    false);
        if (icon != null) {
            UiKit.icon(g, icon, x + 8, y + (h - 16) / 2);
            x += 22;
        }
        for (var line : lines) {
            g.text(font, line, x + 8, baseline, UiKit.TEXT, false);
            baseline += 12;
        }
    }
}
