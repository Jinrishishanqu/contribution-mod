package cn.contribution.client;

import cn.contribution.ui.ContributionUiNetwork.Snapshot;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.network.chat.Component;

import java.util.List;

final class AccountOverview {
    private final GuiGraphicsExtractor g;
    private final Font font;
    private final int mx, my;

    AccountOverview(GuiGraphicsExtractor g, Font font, int mx, int my) {
        this.g = g;
        this.font = font;
        this.mx = mx;
        this.my = my;
    }

    private void label(String text, int x, int y, int w, int color) {
        UiKit.label(g, font, text, x, y, w, color);
        if (mx >= x && mx < x + w && my >= y - 3 && my <= y + 11 && font.width(text) > w)
            g.setTooltipForNextFrame(Component.literal(text), mx, my);
    }

    private void amount(String text, int x, int y, int w, int color, float preferred) {
        int size = font.width(text);
        float scale = Math.max(1, Math.min(preferred, w / (float) Math.max(1, size)));
        if (scale == 1) {
            label(text, x, y, w, color);
            return;
        }
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale(scale, scale);
        g.text(font, text, 0, 0, color, false);
        g.pose().popMatrix();
    }

    void home(AccountLayout f, Snapshot page, float progress) {
        int x = f.x(), y = f.y(), w = f.rail(), h = f.height(), pad = f.pad();
        int inner = x + pad, available = w - 2 * pad;
        int divider = f.tile(0, 0).y() - 4;
        boolean tight = divider - y < 116;
        var values = page.rows().isEmpty() ? List.of("", "—", "—") : page.rows().getFirst();
        UiKit.panel(g, x, y, w, h, UiKit.ALT, UiKit.EDGE);
        g.fill(x + 1, y + 1, x + w - 1, divider, UiKit.PANEL);
        int avatar = tight ? 18 : 24;
        var player = Minecraft.getInstance().player;
        if (player != null)
            PlayerFaceExtractor.extractRenderState(g, player.getSkin(), inner, y + pad, avatar);
        int nameX = inner + avatar + 6;
        label(
                values.getFirst(),
                nameX,
                y + pad + (avatar - 8) / 2,
                x + w - pad - nameX,
                UiKit.TEXT);

        int ay = y + pad + avatar + (tight ? 7 : 13);
        label("可用贡献值", inner, ay, available, UiKit.MUTED);
        int accent =
                page.rows().size() > 1 && page.rows().get(1).size() > 1
                        ? switch (page.rows().get(1).get(1)) {
                            case "copper" -> 0xffffa470;
                            case "amethyst" -> 0xffc59df6;
                            default -> UiKit.JADE;
                        }
                        : UiKit.GOLD;
        amount(
                AccountLayout.grouped(values.get(1)),
                inner,
                ay + 13,
                available,
                accent,
                (tight ? 1.5f : 2f) * (0.94f + 0.06f * progress));
        if (progress < 1) g.fill(inner, divider, x + w - pad, divider + 1, UiKit.EDGE);
        if (page.note().isBlank() && divider - y < 96) {
            label(
                    "累计 " + AccountLayout.grouped(values.get(2)),
                    inner,
                    divider - 14,
                    available,
                    UiKit.TEXT);
        } else if (page.note().isBlank()) {
            int last = divider - (tight ? 26 : 31);
            label("历史总收入", inner, last, available, UiKit.MUTED);
            label(AccountLayout.grouped(values.get(2)), inner, last + 12, available, UiKit.TEXT);
        } else label(page.note(), inner, divider - 17, available, UiKit.RED);
        g.fill(inner, divider, inner + (int) (available * progress), divider + 1, accent);
        String[] headings = {"每日活动", "交易市场", "服务器"};
        for (int i = 0; i < headings.length; i++) {
            int top = f.sectionTop(i) + (h < 235 ? 1 : 3);
            g.text(font, headings[i], f.mainX(), top, UiKit.MUTED, false);
            g.fill(
                    f.mainX() + font.width(headings[i]) + 8,
                    top + 4,
                    f.right(),
                    top + 5,
                    UiKit.EDGE);
        }
    }

    void profile(List<List<String>> rows, int x, int y, int width, int height) {
        if (rows.size() < 2) return;
        var money = rows.getFirst();
        var stats = rows.get(1);
        int gap = width < 360 ? 5 : 9;
        int half = (width - gap) / 2;
        int third = (width + gap) / 3;
        int card = Math.clamp(height / 4, 36, 56);
        for (int i = 0; i < 2; i++) {
            int left = x + i * (half + gap);
            UiKit.panel(g, left, y, half, card, UiKit.PANEL, UiKit.EDGE);
            label(i == 0 ? "可用贡献值" : "历史总收入", left + 9, y + card / 2 - 13, half - 16, UiKit.MUTED);
            amount(
                    money.get(i),
                    left + 9,
                    y + card / 2 - 1,
                    half - 16,
                    i == 0 ? UiKit.GOLD : UiKit.TEXT,
                    card < 42 ? 1.25f : 1.75f);
        }
        String[] metrics = {"放置方块", "挖掘方块", "个人总建设度"};
        int line = y + card + (height < 190 ? 6 : 10);
        for (int i = 0; i < 3; i++) {
            int left = x + i * third;
            label(metrics[i], left + 5, line, third - 9, UiKit.MUTED);
            label(stats.get(i), left + 5, line + 12, third - 9, UiKit.TEXT);
        }
        int head = line + (height < 190 ? 27 : 34);
        g.fill(x, head, x + width, head + 1, UiKit.EDGE);
        g.text(font, "行业建设度", x + 5, head + 6, UiKit.GOLD, false);
        int start = head + 21;
        int size = Math.max(1, rows.size() - 2);
        int rowH = (y + height - 17 - start) / size;
        for (int i = 2; i < rows.size(); i++) {
            int top = start + (i - 2) * rowH;
            for (int k = 0; k < Math.min(3, rows.get(i).size()); k++) {
                int left = x + third * k;
                int right = left + third - gap;
                g.fill(left, top, right, top + rowH - 2, UiKit.PANEL);
                String cell = rows.get(i).get(k);
                int space = cell.lastIndexOf(' ');
                int yy = top + (rowH - 10) / 2;
                if (space > 0 && font.width(cell) < third - gap - 10) {
                    String n = cell.substring(space + 1);
                    g.text(font, cell.substring(0, space), left + 5, yy, UiKit.MUTED, false);
                    g.text(font, n, right - 5 - font.width(n), yy, UiKit.TEXT, false);
                } else label(cell, left + 5, yy, third - gap - 10, UiKit.TEXT);
            }
        }
        label("UUID  " + money.get(2), x + 5, y + height - 11, width - 10, UiKit.MUTED);
    }
}
