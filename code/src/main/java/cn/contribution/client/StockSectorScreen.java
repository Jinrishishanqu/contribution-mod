package cn.contribution.client;

import cn.contribution.industry.BuiltInIndustry;
import cn.contribution.stock.StockView;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.function.Consumer;

/** Compare the nine sectors using the market that is already on screen. */
final class StockSectorScreen extends Screen {
    private static final BuiltInIndustry[] INDUSTRIES = BuiltInIndustry.values();
    private static final int[] COLUMNS = {0, 23, 44, 61, 81};
    private final Screen parent;
    private final StockView.Market market;
    private final Consumer<String> select;
    private int left, span, rowHeight, top;
    private int samples;
    private long reference;

    StockSectorScreen(Screen parent, StockView.Market market, Consumer<String> select) {
        super(Component.literal("九行业简报"));
        this.parent = parent;
        this.market = market;
        this.select = select;
    }

    static int rowHeight(int height) {
        return Math.min(34, (height - 103) / INDUSTRIES.length);
    }

    @Override
    protected void init() {
        span = Math.min(width - 20, 610);
        left = (width - span) / 2;
        rowHeight = rowHeight(height);
        top = (height - rowHeight * INDUSTRIES.length - 103) / 2 + 53;
        for (int i = 0; i < INDUSTRIES.length; i++) {
            String name = INDUSTRIES[i].displayName();
            var data = market.sectors().get(name);
            if (data != null && data.samples() > 0) {
                reference = Math.max(reference, data.day());
                samples = Math.max(samples, data.samples());
            }
            var open =
                    addRenderableWidget(
                            new StockRowButton(
                                    left,
                                    top + i * rowHeight,
                                    span,
                                    rowHeight - 1,
                                    () -> select.accept(name)));
            open.setMessage(Component.literal("查看" + name + "股票"));
        }
        int bottom = top + rowHeight * INDUSTRIES.length;
        addRenderableWidget(
                UiKit.button(Component.literal("返回"), b -> onClose())
                        .bounds(left + span - 57, bottom + 21, 57, 19)
                        .build());
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        UiKit.background(g, width, height);
        UiKit.icon(g, "industries", left, top - 46);
        g.text(font, title, left + 22, top - 42, UiKit.GOLD, false);
        String date =
                samples == 0 ? "尚无活跃日样本" : "最近活跃日 " + reference + " · 已采样 " + samples + "/6 日";
        UiKit.label(g, font, date, left + 100, top - 42, span - 100, UiKit.MUTED);
        drawLine(g, top - 19, UiKit.JADE, "行业", "有效分", "人数", "日均分", "扶持");
        int y = top;
        for (int i = 0; i < INDUSTRIES.length; i++, y += rowHeight) {
            String name = INDUSTRIES[i].displayName();
            var sector = market.sectors().get(name);
            boolean hot = mx >= left && mx < left + span && my >= y && my < y + rowHeight - 1;
            g.fill(
                    left,
                    y,
                    left + span,
                    y + rowHeight - 1,
                    hot ? UiKit.SELECTED : i % 2 == 0 ? UiKit.PANEL : UiKit.ALT);
            boolean present = sector != null && sector.samples() > 0;
            boolean cold = present && sector.cold();
            drawLine(
                    g,
                    y + (rowHeight - font.lineHeight) / 2,
                    hot ? UiKit.JADE : cold ? UiKit.GOLD : UiKit.TEXT,
                    name,
                    present ? Integer.toString(sector.points()) : "—",
                    present ? Integer.toString(sector.builders()) : "—",
                    present ? Integer.toString(sector.average()) : "—",
                    cold ? "有 +25%" : present && sector.samples() >= 6 ? "无" : "采样中");
        }
        UiKit.label(g, font, "近 6 个活跃日合计不足 100 分的行业可获扶持", left, y + 5, span, UiKit.MUTED);
        UiKit.label(g, font, "单击行业查看股票 · 扶持奖励无需持股", left, y + 26, span - 60, UiKit.JADE);
        super.extractRenderState(g, mx, my, delta);
    }

    private void drawLine(GuiGraphicsExtractor g, int y, int color, String... values) {
        for (int i = 0; i < values.length; i++) {
            int x = span * COLUMNS[i] / 100;
            int end = i + 1 < values.length ? span * COLUMNS[i + 1] / 100 : span;
            UiKit.label(g, font, values[i], left + x + 5, y, end - x - 7, color);
        }
    }
}
