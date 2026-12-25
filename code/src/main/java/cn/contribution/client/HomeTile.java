package cn.contribution.client;

import cn.contribution.ui.DialogStyle;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;

/** Navigation rows in the personal rail, feature cards elsewhere. */
final class HomeTile extends Button {
    private final String icon;
    private final String caption;
    private final String hint;
    private final boolean personal;
    private final boolean stacked;
    private final boolean large;
    private final boolean description;

    HomeTile(
            AccountLayout.Box box,
            String label,
            String destination,
            boolean personal,
            Runnable open) {
        super(
                box.x(),
                box.y(),
                box.width(),
                box.height(),
                Component.literal(label),
                ignored -> open.run(),
                DEFAULT_NARRATION);
        this.personal = personal;
        caption = label;
        String key = DialogStyle.iconKey(label);
        icon = key == null ? destination : key;
        hint =
                switch (destination) {
                    case "activity" -> "剩余额度与入账进度";
                    case "tasks" -> "接取任务、发布委托";
                    case "honors" -> "解锁和佩戴称号";
                    case "community" -> "邮局、活动与设施";
                    case "shop" -> "试穿、购买与竞拍";
                    case "stock" -> "查看行情与持仓";
                    case "account" -> "余额和个人统计";
                    case "history" -> "收支明细与筛选";
                    case "industries" -> "全服建设进度";
                    case "checkin" -> "在线进度与奖励";
                    case "leaderboards" -> "财富与建设排名";
                    case "admin" -> "账户查询与管理";
                    default -> "";
                };
        var font = Minecraft.getInstance().font;
        stacked = !personal && box.width() < font.width(caption) + 40 && box.height() >= 36;
        large = !personal && box.width() >= 155 && box.height() >= 51;
        description =
                !personal
                        && !stacked
                        && !hint.isBlank()
                        && box.height() >= 38
                        && font.width(hint) <= box.width() - (large ? 54 : 40);
        if (!description && !hint.isBlank())
            setTooltip(Tooltip.create(Component.literal(caption + " · " + hint)));
    }

    @Override
    protected void extractContents(GuiGraphicsExtractor g, int mx, int my, float delta) {
        var font = Minecraft.getInstance().font;
        int x = getX(), y = getY(), w = getWidth(), h = getHeight(), mid = y + h / 2;
        boolean hot = isHoveredOrFocused();
        if (hot || !personal) {
            UiKit.panel(
                    g,
                    x,
                    y,
                    w,
                    h,
                    hot ? UiKit.SELECTED : UiKit.PANEL,
                    hot ? UiKit.GOLD : UiKit.EDGE);
            if (hot) g.fill(x + 1, y + 3, x + 3, y + h - 3, UiKit.GOLD);
        }
        int tint = hot ? UiKit.GOLD : UiKit.TEXT;
        if (stacked) {
            UiKit.icon(g, icon, x + (w - 16) / 2, mid - 14);
            String text = UiKit.fit(font, caption, w - 6);
            g.text(font, text, x + (w - font.width(text)) / 2, mid + 5, tint, false);
            return;
        }
        int inset = personal ? 6 : large ? 12 : 7;
        int tx = x + inset + (large ? 34 : 21);
        if (large) {
            g.pose().pushMatrix();
            g.pose().translate(x + inset, mid - 12);
            g.pose().scale(1.5f, 1.5f);
            UiKit.icon(g, icon, 0, 0);
            g.pose().popMatrix();
        } else UiKit.icon(g, icon, x + inset, mid - 8);
        UiKit.label(g, font, caption, tx, mid - (description ? 11 : 4), x + w - tx - 5, tint);
        if (description) UiKit.label(g, font, hint, tx, mid + 3, x + w - tx - 6, UiKit.MUTED);
    }
}
