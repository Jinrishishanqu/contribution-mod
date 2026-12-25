package cn.contribution.client;

import static cn.contribution.client.UiKit.*;

import cn.contribution.stock.*;
import cn.contribution.ui.UiPage;

import com.mojang.blaze3d.platform.InputConstants;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Optional client projection. No data is polled while hovering or paging a comparison. */
public final class StockAnalysisScreen extends Screen {
    public static void register() {
        ClientPlayNetworking.registerGlobalReceiver(
                StockAnalysisPayload.TYPE,
                (packet, context) -> {
                    StockAnalysisPayload.View data;
                    try {
                        data = packet.decode();
                    } catch (RuntimeException invalid) {
                        ClientDiagnostics.invalid("stock", invalid);
                        return;
                    }
                    if (data == null) return;
                    context.client()
                            .execute(
                                    () ->
                                            ClientUiMonitor.apply(
                                                    UiPage.stock("analysis"),
                                                    () -> {
                                                        var client = context.client();
                                                        Screen origin = client.gui.screen();
                                                        var old =
                                                                origin
                                                                                instanceof
                                                                                StockAnalysisScreen
                                                                                        s
                                                                        ? s
                                                                        : null;
                                                        if (old != null
                                                                && !(old.comparison != null
                                                                        && data.chart() != null))
                                                            origin = old.parent;
                                                        if (origin instanceof StockReviewScreen)
                                                            origin = null;
                                                        var page =
                                                                new StockAnalysisScreen(
                                                                        data, origin);
                                                        if (old != null
                                                                && old.comparison != null
                                                                && page.comparison != null
                                                                && old.comparison
                                                                        .requested()
                                                                        .equals(
                                                                                page.comparison
                                                                                        .requested()))
                                                            page.offset = old.offset;
                                                        client.gui.setScreen(page);
                                                    }));
                });
    }

    private final StockAnalysis.Chart chart;
    private final StockAnalysis.Comparison comparison;
    private final Screen parent;
    private final int days;
    private final String dates;
    private final ArrayList<ComparisonRow> rows = new ArrayList<>();
    private final ArrayList<Quote> quotes = new ArrayList<>();
    private int offset, capacity, rowHeight, graphLeft, graphRight;
    private StockNavigation.Pages pages;
    private int low, high, chartBottom, volumeHeight;
    private int cursor;
    private long maxVolume;
    private String cost;
    private static final int TOP = 64;

    private record Quote(StockAnalysis.Bar bar, int x, String prices, String activity) {}

    private record ComparisonRow(
            StockAnalysis.Line line,
            StockScrollbar.Plot plot,
            String change,
            String status,
            String tooltip,
            int color) {}

    StockAnalysisScreen(StockAnalysisPayload.View view, Screen parent) {
        super(
                Component.literal(
                        view.chart() != null
                                ? view.chart().name() + " · 日 K"
                                : view.comparison() != null ? "区间比较" : "无可用行情"));
        this.parent = parent;
        chart = view.chart();
        comparison = view.comparison();
        days = chart != null ? chart.days() : comparison != null ? comparison.days() : 30;
        long first = chart != null ? chart.first() : comparison != null ? comparison.first() : 0;
        long last = chart != null ? chart.last() : comparison != null ? comparison.last() : 0;
        dates =
                comparison != null && comparison.lines().isEmpty()
                        ? ""
                        : StockAnalysis.date(first) + " 至 " + StockAnalysis.date(last) + " UTC";
        if (chart != null) cursor = Math.max(0, chart.bars().size() - 1);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        if (parent != null) minecraft.gui.setScreen(parent);
        else StockScreen.command("stock");
    }

    private void action(int x, int w, String label, String hint, Runnable click, boolean selected) {
        var text = Component.literal(label);
        addRenderableWidget(
                (selected ? primary(text, b -> click.run()) : button(text, b -> click.run()))
                        .bounds(x, 32, w, 19)
                        .tooltip(Tooltip.create(Component.literal(hint)))
                        .build());
    }

    @Override
    protected void init() {
        addRenderableWidget(closeButton(width - 8, StockScreen::exitMarket));
        addRenderableWidget(homeButton(width - 8));
        addRenderableWidget(StockNavigation.control(68, height, "返回", this::onClose));
        if (chart == null && comparison == null) {
            if (parent != null)
                addRenderableWidget(
                        StockNavigation.control(
                                12, height, "市场", () -> StockScreen.command("stock")));
            return;
        }
        if (chart != null) {
            pages = new StockNavigation.Pages(chart.page() - 1, chart.pages());
            prepareCandles();
        } else {
            capacity = Math.clamp((height - 110) / 26, 1, 12);
            rowHeight = Math.min(43, (height - 110) / capacity);
            pages = StockNavigation.Pages.forRow(offset, comparison.lines().size(), capacity);
            offset = pages.page() * capacity;
            prepareComparison();
        }
        addRenderableWidget(StockNavigation.refresh(height, () -> fetch(days, pages.page())));
        pages.buttons(
                this::addRenderableWidget,
                width,
                height,
                chart != null,
                delta -> turn(pages.page() + delta));

        // All seven controls share the same row, down to a 320-pixel GUI.
        int rangeWidth = Math.min(62, (width - 48) / 7);
        int actionWidth = Math.min(80, (width - 48 - 4 * rangeWidth) / 3);
        int x = 12;
        for (int range : new int[] {7, 30, 90, 360}) {
            action(
                    x,
                    rangeWidth,
                    range + "日",
                    "查看最近 " + range + " 日",
                    () -> fetch(range, 0),
                    days == range);
            x += rangeWidth + 4;
        }
        boolean small = actionWidth < 52;
        x = width - 12 - 3 * actionWidth - 8;
        if (chart != null) {
            boolean compareParent =
                    parent instanceof StockAnalysisScreen old && old.comparison != null;
            action(
                    x,
                    actionWidth,
                    small ? "比较" : "区间比较",
                    compareParent ? "返回之前的公司比较" : "比较在市公司",
                    () -> {
                        if (compareParent) onClose();
                        else StockScreen.command("stock compare " + days);
                    },
                    false);
            action(
                    x + actionWidth + 4,
                    actionWidth,
                    small ? "行情" : "行情交易",
                    "查看最新行情并选择交易股数",
                    () -> StockScreen.command("stock check " + chart.id() + " month"),
                    false);
        } else {
            action(
                    x,
                    actionWidth,
                    small ? "快讯" : "市场快讯",
                    "查看市场快讯",
                    () -> StockScreen.command("stock news"),
                    false);
            action(
                    x + actionWidth + 4,
                    actionWidth,
                    small ? "报告" : "投资报告",
                    "查看我的投资报告",
                    () -> StockScreen.command("stock record detail"),
                    false);
        }
        action(
                x + 2 * (actionWidth + 4),
                actionWidth,
                small ? "事件" : "公司事件",
                "查看公司事件",
                () -> StockScreen.command("stock events" + (chart == null ? "" : " " + chart.id())),
                false);
    }

    private void fetch(int range, int page) {
        StockScreen.command(
                chart == null
                        ? "stock compare " + range + comparison.filter()
                        : "stock candles " + chart.id() + " " + range + " " + (page + 1));
    }

    private void prepareCandles() {
        graphLeft = 39;
        graphRight = width - 15;
        low = Integer.MAX_VALUE;
        high = 0;
        maxVolume = 1;
        volumeHeight = Math.clamp((height - 135) / 5, 15, 55);
        chartBottom = height - 77 - volumeHeight;
        quotes.clear();
        cost = chart.cost() > 0 ? String.format(Locale.ROOT, "%.2f", chart.cost()) : "—";
        if (chart.cost() > 0) {
            low = (int) Math.floor(chart.cost());
            high = (int) Math.ceil(chart.cost());
        }
        for (var b : chart.bars()) {
            low = Math.min(low, b.complete() ? b.low() : b.close());
            high = Math.max(high, b.complete() ? b.high() : b.close());
            if (b.fair() > 0) {
                low = Math.min(low, b.fair());
                high = Math.max(high, b.fair());
            }
            maxVolume = Math.max(maxVolume, b.volume());
            String price =
                    StockAnalysis.date(b.day())
                            + "   "
                            + (b.complete()
                                    ? "开 " + b.open() + "   高 " + b.high() + "   低 " + b.low()
                                            + "   收 " + b.close()
                                    : "报价 " + b.close() + " · 无完整日 K");
            String extra =
                    "量 "
                            + b.volume()
                            + " 股  ·  基本 "
                            + (b.fair() > 0 ? b.fair() : "—")
                            + "  ·  成本 "
                            + cost
                            + (b.dividend() > 0 ? "  ·  分红 " + b.dividend() : "")
                            + (b.events() > 0 ? "  ·  事件 " + b.events() : "");
            int x =
                    graphLeft
                            + (int)
                                    ((2 * (b.day() - chart.first()) + 1)
                                            * (graphRight - graphLeft)
                                            / (2 * (chart.last() - chart.first() + 1)));
            quotes.add(new Quote(b, x, price, extra));
        }
        if (low == high) {
            low--;
            high++;
        }
    }

    private void prepareComparison() {
        graphLeft = Math.min(width / 3, 158);
        graphRight = width - Math.min(width / 3, 145);
        rows.clear();
        var points = new ArrayList<List<StockView.PricePoint>>();
        low = high = 0;
        for (var line : comparison.lines()) {
            var prices = line.prices();
            int start = line.firstIndex();
            var normalized = new ArrayList<StockView.PricePoint>();
            if (start >= 0)
                for (int i = start; i < prices.size(); i++) {
                    int value = prices.get(i);
                    if (value == 0) continue;
                    int bps =
                            (int)
                                    Math.round(
                                            (value - prices.get(start))
                                                    * 10000.0
                                                    / prices.get(start));
                    low = Math.min(low, bps);
                    high = Math.max(high, bps);
                    normalized.add(new StockView.PricePoint(comparison.first() + i, bps));
                }
            points.add(normalized);
        }
        for (int i = offset; i < Math.min(comparison.lines().size(), offset + capacity); i++) {
            var line = comparison.lines().get(i);
            var plot =
                    new StockScrollbar.Plot(
                            points.get(i),
                            comparison.first(),
                            comparison.last(),
                            graphRight - graphLeft,
                            rowHeight - 10,
                            low,
                            high,
                            true);
            String change = StockAnalysis.percent(line.change());
            int a = line.firstIndex(), z = line.lastIndex();
            String status =
                    a < 0
                            ? "无报价"
                            : line.listed() > comparison.first()
                                    ? "上市不足整段"
                                    : a > 0 || z < days - 1 ? "首尾有缺口" : "完整起止";
            String tip = line.name() + " · " + change;
            if (a >= 0)
                tip +=
                        "\n"
                                + StockAnalysis.date(comparison.first() + a)
                                + "  "
                                + line.prices().get(a)
                                + " → "
                                + StockAnalysis.date(comparison.first() + z)
                                + "  "
                                + line.prices().get(z);
            int color =
                    line.change() == null || line.change() == 0
                            ? MUTED
                            : line.change() > 0 ? RED : GREEN;
            var row = new ComparisonRow(line, plot, change, status, tip, color);
            var target =
                    addRenderableWidget(
                            new StockRowButton(
                                    11,
                                    TOP + rows.size() * rowHeight,
                                    width - 22,
                                    rowHeight - 1,
                                    () ->
                                            StockScreen.command(
                                                    "stock candles " + line.id() + " " + days)));
            target.setMessage(Component.literal(tip));
            target.quoteTooltip(Tooltip.create(Component.literal(tip + "\n点击查看日 K")));
            rows.add(row);
        }
    }

    private void turn(int index) {
        if (index == pages.page() || index < 0 || index >= pages.count()) return;
        if (chart != null) fetch(days, index);
        else {
            offset = index * capacity;
            rebuildWidgets();
        }
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        if (comparison != null && dy != 0) {
            turn(pages.page() - (int) Math.signum(dy));
            return true;
        }
        return super.mouseScrolled(mx, my, dx, dy);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (pages == null) return super.keyPressed(event);
        switch (event.key()) {
            case InputConstants.KEY_PAGEUP -> turn(pages.page() - 1);
            case InputConstants.KEY_PAGEDOWN -> turn(pages.page() + 1);
            case InputConstants.KEY_HOME -> turn(0);
            case InputConstants.KEY_END -> turn(pages.count() - 1);
            default -> {
                return super.keyPressed(event);
            }
        }
        return true;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        background(g, width, height);
        header(g, font, 0, 0, width, "stock", getTitle().getString(), width - 88, dates, MUTED);
        if (my >= 0
                && my < 27
                && mx < width - 88
                && font.width(getTitle()) + font.width(dates) + 130 > width)
            g.setTooltipForNextFrame(
                    font, Component.literal(getTitle().getString() + "\n" + dates), mx, my);
        if (pages != null)
            g.centeredText(
                    font,
                    pages.label(),
                    (124 + StockNavigation.previousX(width)) / 2,
                    height - 23,
                    MUTED);
        if (chart != null && !quotes.isEmpty()) candles(g, mx, my);
        else if (comparison != null && !rows.isEmpty()) compare(g, mx, my);
        else
            g.centeredText(
                    font,
                    comparison != null && comparison.last() < 0
                            ? "公司行情尚未开市，暂无可比较的日线"
                            : "未找到公司报价，请核对股票编号",
                    width / 2,
                    height / 2,
                    MUTED);
        super.extractRenderState(g, mx, my, delta);
    }

    private int y(double price) {
        return TOP + 7 + (int) Math.round((high - price) * (chartBottom - TOP - 10) / (high - low));
    }

    private void candles(GuiGraphicsExtractor g, int mx, int my) {
        panel(g, 10, 56, width - 20, height - 126, INK, EDGE);
        if (mx >= graphLeft && mx <= graphRight && my >= 56 && my < height - 70) {
            for (int i = 0; i < quotes.size(); i++)
                if (Math.abs(quotes.get(i).x - mx) < Math.abs(quotes.get(cursor).x - mx))
                    cursor = i;
        }
        for (int i = 0; i <= 3; i++) {
            int price = low + (int) Math.round((high - low) * i / 3.0);
            if (i > 0 && price == low
                    || i < 3 && price == high
                    || i > 0 && price == low + (int) Math.round((high - low) * (i - 1) / 3.0))
                continue;
            int y = y(price);
            g.fill(graphLeft, y, graphRight, y + 1, ALT);
            label(g, font, Integer.toString(price), 15, y - 4, graphLeft - 17, MUTED);
        }
        g.fill(graphLeft, chartBottom + 2, graphRight, chartBottom + 3, EDGE);
        label(g, font, "量", 15, chartBottom + 6, 20, MUTED);
        int radius =
                Math.clamp(
                        (graphRight - graphLeft) / (int) (chart.last() - chart.first() + 1) / 3,
                        1,
                        8);
        var focus = quotes.get(cursor);
        g.fill(focus.x - radius - 1, TOP - 5, focus.x + radius + 2, height - 73, RAISED);
        Quote prior = null;
        for (var q : quotes) {
            var b = q.bar;
            int x = q.x,
                    color = b.complete() ? StockDisplay.gainColor(b.close() - b.open()) : MUTED,
                    close = y(b.close());
            if (b.complete()) {
                g.fill(x, y(b.high()), x + 1, y(b.low()) + 1, color);
                g.fill(
                        x - radius,
                        Math.min(y(b.open()), close),
                        x + radius + 1,
                        Math.max(y(b.open()), close) + 1,
                        color);
            } else g.fill(x - 1, close - 1, x + 2, close + 2, color);
            if (b.volume() > 0) {
                int h =
                        Math.max(
                                1,
                                (int) Math.round((double) b.volume() / maxVolume * volumeHeight));
                g.fill(x - radius, height - 73 - h, x + radius + 1, height - 73, color);
            }
            if (b.dividend() > 0) g.fill(x - 3, TOP - 5, x, TOP - 2, GOLD);
            if (b.events() > 0) g.fill(x + 1, TOP - 5, x + 4, TOP - 2, JADE);
            if (b.fair() > 0) {
                if (prior != null && prior.bar.fair() > 0 && prior.bar.day() + 1 == b.day())
                    StockLineRaster.traceConnected(
                            prior.x,
                            y(prior.bar.fair()),
                            x,
                            y(b.fair()),
                            (a, z) -> g.fill(a, z, a + 1, z + 1, JADE));
                else g.fill(x - 1, y(b.fair()) - 1, x + 2, y(b.fair()) + 2, JADE);
            }
            prior = q;
        }
        if (chart.cost() > 0)
            for (int x = graphLeft; x < graphRight; x += 7)
                g.fill(x, y(chart.cost()), Math.min(x + 4, graphRight), y(chart.cost()) + 1, GOLD);
        label(g, font, focus.prices, 12, height - 66, width - 24, TEXT);
        label(g, font, focus.activity, 12, height - 53, width - 24, JADE);
        label(g, font, "金虚线为成本，绿线为基本价值 · 顶部金点分红，绿点事件", 12, height - 40, width - 24, MUTED);
        if (my >= height - 67 && my < height - 54 && font.width(focus.prices) > width - 24)
            g.setTooltipForNextFrame(font, Component.literal(focus.prices), mx, my);
        else if (my >= height - 54 && my < height - 40 && font.width(focus.activity) > width - 24)
            g.setTooltipForNextFrame(font, Component.literal(focus.activity), mx, my);
    }

    private void compare(GuiGraphicsExtractor g, int mx, int my) {
        int top = TOP;
        for (var row : rows) {
            boolean hot = mx >= 11 && mx < width - 11 && my >= top && my < top + rowHeight - 1;
            g.fill(11, top, width - 11, top + rowHeight - 1, hot ? SELECTED : PANEL);
            label(
                    g,
                    font,
                    row.line.name(),
                    17,
                    top + (rowHeight - font.lineHeight) / 2,
                    graphLeft - 23,
                    TEXT);
            int zero = top + 4 + row.plot.y(0);
            g.fill(graphLeft, zero, graphRight, zero + 1, EDGE);
            StockScreen.paintChart(g, row.plot, graphLeft, top + 4, row.color);
            label(
                    g,
                    font,
                    row.change,
                    graphRight + 9,
                    top + rowHeight / 2 - 11,
                    width - graphRight - 24,
                    row.color);
            label(
                    g,
                    font,
                    row.status,
                    graphRight + 9,
                    top + rowHeight / 2 + 1,
                    width - graphRight - 24,
                    MUTED);
            top += rowHeight;
        }
        label(g, font, "共用涨跌尺度 · 按各自首末实价，不含分红和手续费", 12, height - 39, width - 24, MUTED);
    }
}
