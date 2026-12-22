package cn.contribution.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

/** A native button with a pictogram, title and a short explanation. */
final class HomeTile extends Button {
    private final String icon;
    private final String caption;
    private final String hint;

    HomeTile(int x, int y, int w, int h, String label, String destination, Runnable open) {
        super(x, y, w, h, Component.literal(label), ignored -> open.run(), DEFAULT_NARRATION);
        caption = label;
        icon =
                switch (destination) {
                    case "leaderboards" -> "ranking";
                    default -> destination;
                };
        hint =
                switch (icon) {
                    case "account" -> "余额与个人统计";
                    case "history" -> "收支与交易明细";
                    case "industries" -> "全服九行业概况";
                    case "checkin" -> "在线进度与领取";
                    case "ranking" -> "财富与建设排名";
                    case "admin" -> "账户查询与管理";
                    default -> "";
                };
    }

    @Override
    protected void extractContents(GuiGraphicsExtractor g, int mx, int my, float delta) {
        var font = Minecraft.getInstance().font;
        int x = getX(), y = getY(), w = getWidth(), h = getHeight(), mid = y + h / 2;
        boolean hot = isHoveredOrFocused();
        UiKit.panel(
                g, x, y, w, h, hot ? UiKit.SELECTED : UiKit.PANEL, hot ? UiKit.JADE : UiKit.EDGE);
        boolean large = w >= 141 && h >= 43;
        int pad = large ? 10 : 6;
        int tx = x + pad + (large ? 33 : 23);
        if (large)
            UiKit.panel(g, x + pad - 4, mid - 12, 24, 24, UiKit.ALT, hot ? UiKit.JADE : UiKit.EDGE);
        UiKit.icon(g, icon, x + pad, mid - 8);
        boolean second = h >= 33;
        UiKit.label(
                g,
                font,
                caption,
                tx,
                mid - (second ? 11 : 4),
                w - (tx - x) - 16,
                hot ? UiKit.JADE : UiKit.TEXT);
        if (second) UiKit.label(g, font, hint, tx, mid + 2, w - (tx - x) - 13, UiKit.MUTED);
        int edge = hot ? UiKit.JADE : UiKit.EDGE;
        int a = x + w - 11;
        g.fill(a, mid - 3, a + 2, mid - 1, edge);
        g.fill(a + 2, mid - 1, a + 4, mid + 1, edge);
        g.fill(a, mid + 1, a + 2, mid + 3, edge);
    }
}
