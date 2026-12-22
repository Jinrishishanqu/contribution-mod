package cn.contribution.client;

import cn.contribution.stock.StockUiNetwork;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.List;

/** The acknowledgement is only shown over the confirmation that initiated this request. */
final class StockReceiptScreen extends Screen {
    private final StockUiNetwork.Receipt receipt;
    private final boolean fromPortfolio;
    private final String symbol;
    private List<FormattedCharSequence> lines;
    private int x, y, w, h;

    StockReceiptScreen(StockUiNetwork.Receipt receipt, boolean fromPortfolio, String symbol) {
        super(Component.literal(receipt.success() ? "交易完成" : "交易结果"));
        this.receipt = receipt;
        this.fromPortfolio = fromPortfolio;
        this.symbol = symbol;
    }

    @Override
    protected void init() {
        w = Math.min(392, width - 26);
        lines = font.split(Component.literal(receipt.message()), w - 28);
        h = Math.min(height - 16, 84 + lines.size() * 13);
        x = (width - w) / 2;
        y = (height - h) / 2;
        addRenderableWidget(
                UiKit.button(Component.literal("关闭"), b -> minecraft.gui.setScreen(null))
                        .bounds(x + w - 50, y + 7, 38, 18)
                        .build());
        int count = symbol == null ? 2 : 3;
        int size = (w - 24 - 4 * (count - 1)) / count;
        int by = y + h - 31;
        addRenderableWidget(
                UiKit.primary(Component.literal("返回市场"), b -> open("stock"))
                        .bounds(x + 12, by, size, 19)
                        .build());
        addRenderableWidget(
                UiKit.button(Component.literal("我的持仓"), b -> open("stock portfolio"))
                        .bounds(x + 16 + size, by, size, 19)
                        .build());
        if (symbol != null)
            addRenderableWidget(
                    UiKit.button(
                                    Component.literal("最新详情"),
                                    b -> open("stock check " + symbol + " month"))
                            .bounds(x + 20 + 2 * size, by, size, 19)
                            .build());
    }

    private void open(String command) {
        var connection = minecraft.getConnection();
        if (connection != null) connection.sendCommand(command);
    }

    @Override
    public void onClose() {
        open(fromPortfolio ? "stock portfolio" : "stock");
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        UiKit.background(g, width, height);
        int accent = receipt.success() ? UiKit.JADE : UiKit.GOLD;
        UiKit.panel(g, x, y, w, h, UiKit.PANEL, UiKit.EDGE);
        UiKit.icon(g, "stock", x + 12, y + 9);
        g.text(font, title, x + 34, y + 13, accent, false);
        g.fill(x + 12, y + 31, x + w - 12, y + 32, UiKit.EDGE);
        int top = y + 39;
        for (var line : lines) {
            if (top + 10 > y + h - 36) break;
            g.text(font, line, x + 14, top, UiKit.TEXT, false);
            top += 13;
        }
        super.extractRenderState(g, mx, my, delta);
    }
}
