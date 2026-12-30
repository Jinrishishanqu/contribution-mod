package cn.contribution.client;

import cn.contribution.industry.BuiltInIndustry;
import cn.contribution.stock.StockView;
import cn.contribution.ui.StockBriefing;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Compare company performance and industry support from the current snapshot. */
final class StockSectorScreen extends Screen {
    private static final BuiltInIndustry[] INDUSTRIES = BuiltInIndustry.values();
    private static final int[] COLUMNS = {0, 23, 44, 61, 81};
    private final Screen parent;
    private final StockView.Market market;
    private final Consumer<String> select;
    private int left, span, rowHeight, top;
    private int samples;
    private long reference;
    private final List<StockView.Listing> companies;
    private final String stamp;
    private boolean report;
    private final List<StockView.News> news;
    private final List<FormattedCharSequence> noticeLines = new ArrayList<>();
    private int page, noticeRows, pages;
    private StockNavigation.Controls controls;
    private final boolean noticesOnly;
    private boolean notices;

    StockSectorScreen(
            Screen parent,
            StockView.Market market,
            List<StockView.News> news,
            boolean noticesOnly,
            Consumer<String> select) {
        super(Component.literal(noticesOnly ? "市场公告与交易规则" : "经营简报"));
        this.noticesOnly = noticesOnly;
        this.notices = noticesOnly;
        companies = market.listings().stream().filter(row -> row.report() != null).toList();
        report = !companies.isEmpty();
        stamp = report ? StockBriefing.hour(companies.getFirst().report().hour()) : "";
        this.parent = parent;
        this.market = market;
        this.news = news;
        this.select = select;
    }

    record Layout(int height) {
        int rowHeight(int count) {
            return Math.min(34, (height - 103) / count);
        }

        int tableTop(int count) {
            return (height - rowHeight(count) * count - 103) / 2 + 53;
        }

        int noticeRows(int lineHeight) {
            return Math.max(1, (height - 81) / (lineHeight + 5));
        }
    }

    @Override
    protected void init() {
        span = Math.min(width - 20, 610);
        left = (width - span) / 2;
        addRenderableWidget(UiKit.closeButton(width - 8, StockScreen::exitMarket));
        addRenderableWidget(UiKit.homeButton(width - 8));
        addRenderableWidget(StockNavigation.control(12, height, "返回", this::onClose));
        if (notices) {
            initNotices();
            return;
        }
        int count = report ? companies.size() : INDUSTRIES.length;
        var layout = new Layout(height);
        rowHeight = layout.rowHeight(count);
        top = layout.tableTop(count);
        for (int i = 0; i < count; i++) {
            if (report) {
                var row = companies.get(i);
                var button =
                        addRenderableWidget(
                                new StockRowButton(
                                        left,
                                        top + i * rowHeight,
                                        span,
                                        rowHeight - 1,
                                        () -> {
                                            StockScreen.command(
                                                    "stock check " + row.id() + " month");
                                        }));
                button.setMessage(Component.literal("查看" + row.name() + "详情"));
                continue;
            }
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
        int y = StockNavigation.bottom(height);
        addRenderableWidget(
                UiKit.primary(
                                Component.literal(
                                        news.isEmpty() ? "公告与规则" : "公告 " + news.size() + " 条"),
                                b -> {
                                    notices = true;
                                    page = 0;
                                    rebuildWidgets();
                                })
                        .bounds(68, y, 78, 20)
                        .build());
        addRenderableWidget(
                UiKit.button(Component.literal("快讯与自选"), b -> StockScreen.command("stock news"))
                        .bounds(150, y, Math.min(90, width - 240), 20)
                        .build());
        if (!companies.isEmpty())
            addRenderableWidget(
                    UiKit.button(
                                    Component.literal(report ? "行业扶持" : "公司业绩"),
                                    b -> {
                                        report = !report;
                                        rebuildWidgets();
                                    })
                            .bounds(width - 84, y, 72, 20)
                            .build());
    }

    /** Pages stay still while the player reads. Long notices wrap instead of clipping a ticker. */
    private void initNotices() {
        noticeLines.clear();
        for (String item : StockBriefing.announcements(news))
            noticeLines.addAll(
                    font.split(Component.literal(item).withColor(UiKit.GOLD), span - 16));
        noticeLines.addAll(font.split(Component.literal("交易规则").withColor(UiKit.JADE), span - 16));
        for (String rule : StockBriefing.rules(!companies.isEmpty()))
            noticeLines.addAll(font.split(Component.literal(rule), span - 16));
        int first = page * noticeRows;
        noticeRows = new Layout(height).noticeRows(font.lineHeight);
        var paging = StockNavigation.Pages.forRow(first, noticeLines.size(), noticeRows);
        page = paging.page();
        pages = paging.count();
        controls = paging.buttons(this::addRenderableWidget, width, height, false, this::move);
    }

    private void move(int change) {
        if (change == 0 || page + change < 0 || page + change >= pages) return;
        page += change;
        controls.update(new StockNavigation.Pages(page, pages));
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (notices) {
            switch (event.key()) {
                case InputConstants.KEY_PAGEUP -> move(-1);
                case InputConstants.KEY_PAGEDOWN -> move(1);
                case InputConstants.KEY_HOME -> move(-page);
                case InputConstants.KEY_END -> move(pages - 1 - page);
                default -> {
                    return super.keyPressed(event);
                }
            }
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (!notices || vertical == 0) return super.mouseScrolled(x, y, horizontal, vertical);
        move(vertical > 0 ? -1 : 1);
        return true;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        if (notices && !noticesOnly) {
            notices = false;
            rebuildWidgets();
            return;
        }
        minecraft.gui.setScreen(parent);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        UiKit.background(g, width, height);
        if (notices) {
            String index = (page + 1) + " / " + pages;
            UiKit.header(
                    g, font, 0, 0, width, "stock", "市场公告与交易规则", width - 88, index, UiKit.MUTED);
            UiKit.panel(g, left, 33, span, height - 69, UiKit.PANEL, UiKit.EDGE);
            int end = Math.min(noticeLines.size(), (page + 1) * noticeRows);
            for (int i = page * noticeRows, y = 40; i < end; i++, y += font.lineHeight + 5)
                g.text(font, noticeLines.get(i), left + 8, y, UiKit.TEXT, false);
            super.extractRenderState(g, mx, my, delta);
            return;
        }
        String date =
                samples == 0 ? "尚无活跃日样本" : "最近活跃日 " + reference + " · 已采样 " + samples + "/6 日";
        UiKit.header(
                g,
                font,
                0,
                0,
                width,
                "industries",
                report ? "经营简报" : "行业扶持",
                width - 88,
                report ? stamp : date,
                UiKit.MUTED);
        g.fill(left, top - 22, left + span, top - 2, UiKit.RAISED);
        if (report) {
            drawLine(g, top - 16, UiKit.MUTED, "公司", "24h业绩", "7天业绩", "预算/类型", "合格/期限");
            int y = top;
            for (int i = 0; i < companies.size(); i++, y += rowHeight) {
                var row = companies.get(i);
                var r = row.report();
                boolean hot = mx >= left && mx < left + span && my >= y && my < y + rowHeight - 1;
                g.fill(
                        left,
                        y,
                        left + span,
                        y + rowHeight - 1,
                        hot ? UiKit.SELECTED : i % 2 == 0 ? UiKit.PANEL : UiKit.ALT);
                drawLine(
                        g,
                        y + (rowHeight - font.lineHeight) / 2,
                        hot
                                ? UiKit.JADE
                                : StockBriefing.closing(row)
                                        ? UiKit.RED
                                        : r.project() || r.eligible() > 0 ? UiKit.GOLD : UiKit.TEXT,
                        row.name(),
                        Integer.toString(r.points24()),
                        Integer.toString(r.points168()),
                        r.project()
                                ? (StockBriefing.closing(row) ? "只可卖" : "项目股")
                                : r.budget() + "/12",
                        r.project()
                                ? (StockBriefing.closing(row) ? "剩" : "≤") + r.hoursLeft() + "h"
                                : Integer.toString(r.eligible()));
            }
            UiKit.label(g, font, "点公司看详情  ·  常驻股持满整周可分红，项目股无分红", left, y + 5, span, UiKit.MUTED);
            super.extractRenderState(g, mx, my, delta);
            return;
        }
        drawLine(g, top - 16, UiKit.MUTED, "行业", "有效分", "人数", "日均分", "扶持");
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
        UiKit.label(g, font, "点行业筛选  ·  近 6 个活跃日不足 100 分可获扶持", left, y + 5, span, UiKit.MUTED);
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
