package cn.contribution.client;

import cn.contribution.stock.StockUiNetwork;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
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
    private int page, pages, rows;
    private StockNavigation.Controls controls;

    StockReceiptScreen(StockUiNetwork.Receipt receipt, boolean fromPortfolio, String symbol) {
        super(Component.literal(receipt.success() ? "交易完成" : "交易结果"));
        this.receipt = receipt;
        this.fromPortfolio = fromPortfolio;
        this.symbol = symbol;
    }

    @Override
    protected void init() {
        addRenderableWidget(UiKit.closeButton(width - 8, StockScreen::exitMarket));
        addRenderableWidget(UiKit.homeButton(width - 8));
        w = Math.min(460, width - 24);
        lines = font.split(Component.literal(receipt.message()), w - 28);
        int first = page * rows;
        rows = Math.max(1, (height - 96) / 13);
        var paging = StockNavigation.Pages.forRow(first, lines.size(), rows);
        page = paging.page();
        pages = paging.count();
        h = Math.min(rows, Math.max(1, lines.size())) * 13 + 24;
        x = (width - w) / 2;
        y = (height - h - 8) / 2;
        if (pages > 1)
            controls =
                    paging.buttons(
                            this::addRenderableWidget,
                            width,
                            height,
                            false,
                            delta -> go(page + delta));
        int available = (pages > 1 ? StockNavigation.previousX(width) - 4 : width - 12) - 12;
        int count = symbol == null ? 2 : 3;
        int size = Math.min(88, (available - 4 * (count - 1)) / count);
        int by = StockNavigation.bottom(height);
        addRenderableWidget(
                UiKit.primary(Component.literal(fromPortfolio ? "返回持仓" : "返回市场"), b -> onClose())
                        .bounds(12, by, size, 20)
                        .build());
        addRenderableWidget(
                UiKit.button(
                                Component.literal(fromPortfolio ? "股票市场" : "我的持仓"),
                                b -> open(fromPortfolio ? "stock" : "stock portfolio"))
                        .bounds(16 + size, by, size, 20)
                        .build());
        if (symbol != null)
            addRenderableWidget(
                    UiKit.button(
                                    Component.literal("最新详情"),
                                    b -> open("stock check " + symbol + " month"))
                            .bounds(20 + 2 * size, by, size, 20)
                            .build());
    }

    private void go(int index) {
        if (index == page || index < 0 || index >= pages) return;
        page = index;
        controls.update(new StockNavigation.Pages(page, pages));
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        if (pages <= 1 || dy == 0) return super.mouseScrolled(mx, my, dx, dy);
        go(page - (int) Math.signum(dy));
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (pages > 1) {
            switch (event.key()) {
                case InputConstants.KEY_PAGEUP -> go(page - 1);
                case InputConstants.KEY_PAGEDOWN -> go(page + 1);
                case InputConstants.KEY_HOME -> go(0);
                case InputConstants.KEY_END -> go(pages - 1);
                default -> {
                    return super.keyPressed(event);
                }
            }
            return true;
        }
        return super.keyPressed(event);
    }

    private void open(String command) {
        var connection = minecraft.getConnection();
        if (connection != null) StockScreen.command(command);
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
        UiKit.panel(g, x, y, w, h, UiKit.PANEL, UiKit.EDGE);
        UiKit.header(
                g,
                font,
                0,
                0,
                width,
                "stock",
                getTitle().getString(),
                width - 88,
                pages > 1 ? (page + 1) + " / " + pages : "",
                UiKit.MUTED);
        g.fill(x + 1, y + 1, x + w - 1, y + 3, receipt.success() ? UiKit.JADE : UiKit.GOLD);
        int top = y + 12;
        int end = Math.min(lines.size(), (page + 1) * rows);
        for (int i = page * rows; i < end; i++, top += 13)
            g.text(font, lines.get(i), x + 14, top, UiKit.TEXT, false);
        super.extractRenderState(g, mx, my, delta);
    }
}
