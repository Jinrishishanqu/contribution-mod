package cn.contribution.client;

import static cn.contribution.client.StockDisplay.gainColor;
import static cn.contribution.client.StockDisplay.signed;

import cn.contribution.client.StockScrollbar.Layout;
import cn.contribution.client.StockScrollbar.Plot;
import cn.contribution.stock.StockOrder;
import cn.contribution.stock.StockPricing;
import cn.contribution.stock.StockTicket;
import cn.contribution.stock.StockTrading;
import cn.contribution.stock.StockUiNetwork;
import cn.contribution.stock.StockView;
import cn.contribution.ui.DialogStyle;
import cn.contribution.ui.StockBriefing;
import cn.contribution.ui.StockOutlook;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.cursor.CursorTypes;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Draws actual GUI pixels for stock curves; data and trades remain server-authoritative. */
final class StockScreen extends Screen {
    /** Keep the integrated server running for this server-backed interface. */
    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static final int TEXT = UiKit.TEXT;
    private static final int MUTED = UiKit.MUTED;
    private static final int GREEN = UiKit.GREEN;
    private static final int RED = UiKit.RED;
    private static final int AMBER = UiKit.GOLD;
    private Layout layout;
    private Layout columns;
    private int contentWidth;
    private Button selectAll;
    private boolean allSelected;
    private long inspecting = -1;

    private record SidebarLine(String label, int color) {}

    private record Inspector(
            List<SidebarLine> lines, List<net.minecraft.util.FormattedCharSequence> description) {}

    private Plot detailPlot;
    private StockViewport<PreparedRow> viewport;
    private StockRowLayout rowLayout;
    private boolean rowsHidden;
    private List<String> options = List.of();
    private Button batchBuy;
    private Button batchSell;

    private record PreparedRow(
            StockRowLayout.Cell[] cells,
            Plot chart,
            int color,
            Tooltip tooltip,
            Inspector inspector) {}

    private static StockScreen lastMarket;
    private static long clockDay = -1;
    private static int clockTime = -1;
    private static final StockClockOrder CLOCK_ORDER = new StockClockOrder();
    private static List<StockView.News> headlines = List.of();
    private Button detailBuy;
    private Button detailSell;
    private String estimate = "";
    private StockDisplay.TradeQuote preview;
    private final List<net.minecraft.util.FormattedCharSequence> detailRules = new ArrayList<>();
    private final List<net.minecraft.util.FormattedCharSequence> detailOutlook = new ArrayList<>();
    private List<net.minecraft.util.FormattedCharSequence> detailBusiness = List.of();
    private String deadline = "";

    private final StockView.Dashboard dashboard;
    private final StockView.Detail detail;
    private final int range;
    private final boolean profile;
    private final Set<Long> selected = new HashSet<>();
    private final Set<String> industries = new HashSet<>();
    private final List<StockChoiceWidget> rowSelectButtons = new ArrayList<>();
    private final List<StockRowButton> rowDetailButtons = new ArrayList<>();
    private final List<StockChoiceWidget> industryOptionButtons = new ArrayList<>();
    private EditBox search;
    private EditBox quantity;
    private Button industryButton;
    private Button sortButton;
    private Button ownedButton;
    private boolean industryMenu;
    private boolean sortMenu;
    private int grabOffset = -1;
    private static final String[] SORTS = {
        "按名称",
        "价格从高到低",
        "价格从低到高",
        "涨幅优先",
        "跌幅优先",
        "24h 业绩从高到低",
        "24h 业绩从低到高",
        "持仓优先",
        "分红预算优先",
        "可买优先"
    };
    private final List<Button> sortOptions = new ArrayList<>();
    private boolean fromPortfolio;
    private boolean fromHome;
    private Screen detailBack;
    private int portfolioScroll;
    private static long nextTag;
    private final long quoteTag = nextTag;
    private long submittedTag;
    private String submittedSymbol;
    private static boolean invalidateMarket;
    private Button fillBuy;
    private Button fillSell;
    private String blocked = "";
    private List<net.minecraft.util.FormattedCharSequence> blockedLines = List.of();
    private int parsedAmount;

    private boolean menuOpen() {
        return industryMenu || sortMenu;
    }

    private int sort;
    private boolean ownedOnly;
    private int scroll;
    private int detailScroll;
    private int detailScrollMax;
    private long focusedRow = -1;

    private String retainedSearch = "";
    private String searchTerm = "";
    private final StockDisplay.Detail detailText;
    private final String portfolioPercent;
    private int hoveredIndex = -1;
    private String hoveredLabel;
    private String retainedQuantity = "1";
    private final StockListCache<StockView.Listing> visibleCache = new StockListCache<>();
    private List<StockView.Listing> cachedOwnedRows;
    private final String companyClock;
    private final long legacyDay;

    private StockScreen(
            StockView.Dashboard dashboard, StockView.Detail detail, int range, boolean profile) {
        super(Component.literal(detail != null ? "股票详情" : profile ? "我的股票" : "股票市场"));
        this.dashboard = dashboard;
        this.detail = detail;
        this.range = range;
        this.profile = profile;
        detailText = detail == null ? null : new StockDisplay.Detail(detail);
        portfolioPercent =
                profile
                        ? StockDisplay.percent(
                                dashboard.portfolio().unrealizedProfit(),
                                dashboard.portfolio().costBasis())
                        : "";
        var row = detail == null ? null : detail.listing();
        long hour =
                row != null
                        ? (row.report() != null ? row.report().hour() : -1)
                        : dashboard == null ? -1 : StockBriefing.companyHour(dashboard.market());
        companyClock = hour < 0 ? null : StockBriefing.hour(hour);
        legacyDay =
                hour >= 0
                        ? -1
                        : detail != null && detail.order() != null
                                ? detail.order().day()
                                : dashboard == null
                                        ? -1
                                        : dashboard.orders().values().stream()
                                                .findFirst()
                                                .map(StockOrder::day)
                                                .orElse(-1L);
    }

    static void receive(StockUiNetwork.Snapshot snapshot) {
        Minecraft client = Minecraft.getInstance();
        if ("receipt".equals(snapshot.view())) {
            var receipt = snapshot.receipt();
            if (receipt == null) return;
            invalidateMarket = true;
            if (receipt.tag() > 0
                    && client.gui.screen() instanceof StockReviewScreen review
                    && review.parent() instanceof StockScreen parent
                    && parent.submittedTag == receipt.tag()) {
                if (lastMarket != null) lastMarket.selected.clear();
                client.gui.setScreen(
                        new StockReceiptScreen(
                                receipt, parent.fromPortfolio, parent.submittedSymbol));
            }
            return;
        }
        if ("clock".equals(snapshot.view())) {
            acceptClock(snapshot);
            return;
        }
        if (("market".equals(snapshot.view()) || "profile".equals(snapshot.view()))
                && snapshot.dashboard() != null) {
            acceptClock(snapshot);
            Screen origin = client.gui.screen();
            StockScreen previous =
                    origin instanceof StockScreen || origin instanceof StockReceiptScreen
                            ? lastMarket
                            : null;
            boolean wasProfile = "profile".equals(snapshot.view());
            StockScreen updated = new StockScreen(snapshot.dashboard(), null, 30, false);
            if (previous != null) updated.copyMarketState(previous);
            else updated.fromHome = origin instanceof ContributionScreen;
            lastMarket = updated;
            invalidateMarket = false;
            if (wasProfile) {
                StockScreen page = new StockScreen(snapshot.dashboard(), null, 30, true);
                if (origin instanceof StockScreen old)
                    page.scroll = old.profile ? old.scroll : old.portfolioScroll;
                client.gui.setScreen(page);
            } else client.gui.setScreen(updated);
        } else if ("detail".equals(snapshot.view()) && snapshot.detail() != null) {
            if (!(client.gui.screen() instanceof StockScreen)
                    && !(client.gui.screen() instanceof StockAnalysisScreen)
                    && !(client.gui.screen() instanceof StockReceiptScreen)
                    && !(client.gui.screen() instanceof StockSectorScreen)) lastMarket = null;
            StockView.Dashboard data = lastMarket == null ? null : lastMarket.dashboard;
            if (data != null) {
                var row = snapshot.detail().listing();
                var cached = data.orders().get(row.id());
                if (!java.util.Objects.equals(cached, snapshot.detail().order())
                        || data.market().listings().stream().noneMatch(row::equals))
                    invalidateMarket = true;
            }
            StockScreen updated =
                    new StockScreen(
                            data, snapshot.detail(), snapshot.detail().requestedDays(), false);
            if (client.gui.screen() instanceof StockAnalysisScreen
                    || client.gui.screen() instanceof StockSectorScreen)
                updated.detailBack = client.gui.screen();
            if (client.gui.screen() instanceof StockScreen origin) {
                updated.fromPortfolio = origin.profile || origin.fromPortfolio;
                updated.portfolioScroll = origin.profile ? origin.scroll : origin.portfolioScroll;
            }
            if (client.gui.screen() instanceof StockScreen previous
                    && previous.detail != null
                    && previous.detail.listing().id() == snapshot.detail().listing().id()) {
                updated.detailScroll = previous.detailScroll;
                updated.detailBack = previous.detailBack;
                updated.retainedQuantity = previous.quantity.getValue();
            }
            client.gui.setScreen(updated);
        }
    }

    private static void acceptClock(StockUiNetwork.Snapshot snapshot) {
        if (!CLOCK_ORDER.accept(snapshot.clockRevision())) return;
        clockDay = snapshot.day();
        clockTime = snapshot.time();
        headlines = snapshot.news() == null ? List.of() : List.copyOf(snapshot.news());
    }

    static void clear() {
        CLOCK_ORDER.reset();
        invalidateMarket = false;
        lastMarket = null;
        clockDay = -1;
        clockTime = -1;
        headlines = List.of();
    }

    private void copyMarketState(StockScreen other) {
        fromHome = other.fromHome;
        selected.addAll(other.selected);
        StockFilters.retainVisible(selected, dashboard.market().listings());
        industries.addAll(other.industries);
        sort = other.sort;
        ownedOnly = other.ownedOnly;
        scroll = other.scroll;
        focusedRow = other.focusedRow;
        retainedSearch = other.search == null ? other.retainedSearch : other.search.getValue();
        retainedQuantity =
                other.quantity == null ? other.retainedQuantity : other.quantity.getValue();
    }

    @Override
    protected void init() {
        retainInputs();
        layout = new Layout(width, height);
        contentWidth =
                detail != null ? layout.detailWidth() : profile ? width : layout.tableWidth();
        columns = new Layout(contentWidth, height);
        allSelected = false;
        rowSelectButtons.clear();
        rowDetailButtons.clear();
        industryOptionButtons.clear();
        sortOptions.clear();
        sortMenu = false;
        grabOffset = -1;
        industryMenu = false;
        addRenderableWidget(UiKit.closeButton(width - 8, this::closeAll));
        addRenderableWidget(UiKit.homeButton(width - 8));
        if (detail == null || detail.listing().report() != null) {
            String label = detail != null ? "日 K 线" : profile ? "投资报告" : "区间比较";
            addRenderableWidget(
                    UiKit.button(
                                    Component.literal(label),
                                    b -> {
                                        retainInputs();
                                        if (detailBack instanceof StockAnalysisScreen) goBack();
                                        else if (detail != null)
                                            command(
                                                    "stock candles "
                                                            + detail.listing().id()
                                                            + " "
                                                            + (range > 0
                                                                    ? Math.min(360, range)
                                                                    : 360));
                                        else if (profile) command("stock record detail");
                                        else {
                                            String ids =
                                                    selected.size() >= 2 && selected.size() <= 12
                                                            ? " "
                                                                    + selected.stream()
                                                                            .sorted()
                                                                            .map(String::valueOf)
                                                                            .collect(
                                                                                    java.util.stream
                                                                                            .Collectors
                                                                                            .joining(
                                                                                                    ","))
                                                            : "";
                                            command("stock compare 30" + ids);
                                        }
                                    })
                            .bounds(width - 142, 4, 58, 18)
                            .tooltip(
                                    Tooltip.create(
                                            Component.literal(
                                                    detail != null
                                                            ? "查看日 K、成交量、持仓成本与公司事件"
                                                            : profile
                                                                    ? "查看账户核对及交易回放"
                                                                    : "比较所有在市公司，或勾选 2 至 12 家")))
                            .build());
        }
        if (detail == null)
            addRenderableWidget(
                    UiKit.button(
                                    Component.literal(layout.compact() ? "公告" : "市场公告"),
                                    b -> openBriefing(true))
                            .bounds(layout.noticeX(), 4, layout.noticeWidth(), 18)
                            .tooltip(Tooltip.create(Component.literal("按条查看完整公告和交易规则")))
                            .build());
        if (detail != null) initDetail();
        else if (profile) {
            int y = layout.footerY();
            addRenderableWidget(StockNavigation.refresh(height, () -> command("stock portfolio")));
            addRenderableWidget(
                    UiKit.button(Component.literal("返回市场"), b -> returnToMarket())
                            .bounds(layout.orderFieldX(), y, 76, 20)
                            .build());
            addRenderableWidget(
                    UiKit.button(Component.literal("简报与公告"), b -> sectors())
                            .bounds(width - 88, y, 76, 20)
                            .build());
            addRows(true);
        } else initMarket();
    }

    private void initMarket() {
        int y = Layout.FILTER_Y;
        int w = layout.optionW();
        search =
                addRenderableWidget(
                        new UiKit.Field(
                                font,
                                12,
                                y,
                                layout.searchW(),
                                19,
                                Component.literal("搜索名称、编号、行业、主营、项目股或物品 ID")));
        search.setHint(
                Component.literal(
                        UiKit.fit(
                                font,
                                layout.searchW() < 110 ? "名称 / 编号" : "名称、编号或行业",
                                layout.searchW() - 10)));
        search.setTooltip(Tooltip.create(Component.literal("搜索名称、编号、行业、主营、项目股或物品 ID")));
        search.setMaxLength(64);
        search.setValue(retainedSearch);
        searchTerm = search.getValue().strip().toLowerCase(Locale.ROOT);
        search.setResponder(
                value -> {
                    searchTerm = value.strip().toLowerCase(Locale.ROOT);
                    scroll = 0;
                });
        industryButton =
                addRenderableWidget(
                        UiKit.button(
                                        Component.literal(industryLabel()),
                                        b -> {
                                            sortMenu = false;
                                            industryMenu = !industryMenu;
                                            updateIndustryOptionButtons();
                                        })
                                .bounds(layout.optionX(0), y, w, 19)
                                .build());
        sortButton =
                addRenderableWidget(
                        UiKit.button(
                                        Component.literal(sortLabel()),
                                        b -> {
                                            industryMenu = false;
                                            sortMenu = !sortMenu;
                                            updateIndustryOptionButtons();
                                        })
                                .bounds(layout.optionX(1), y, w, 19)
                                .build());
        ownedButton =
                addRenderableWidget(
                        UiKit.button(
                                        Component.literal(ownedLabel()),
                                        b -> {
                                            ownedOnly = !ownedOnly;
                                            ownedButton.setMessage(Component.literal(ownedLabel()));
                                            scroll = 0;
                                        })
                                .bounds(layout.optionX(2), y, w, 19)
                                .build());
        addRenderableWidget(
                UiKit.button(Component.literal(layout.compact() ? "简报公告" : "简报与公告"), b -> sectors())
                        .bounds(layout.optionX(3), y, w, 19)
                        .build());

        int footer = layout.footerY();
        int buttonW = layout.orderW();
        boolean shortLabels = buttonW < 49;
        addRenderableWidget(StockNavigation.refresh(height, () -> command("stock")));
        quantity =
                addRenderableWidget(
                        new UiKit.Field(
                                font,
                                layout.orderFieldX(),
                                footer,
                                Layout.FIELD_W,
                                20,
                                Component.literal("每只交易股数")));
        quantity.setMaxLength(32);
        quantity.setValue(retainedQuantity);
        parsedAmount = StockDisplay.amount(quantity.getValue());
        quantity.setResponder(value -> parsedAmount = StockDisplay.amount(value));
        quantity.setTooltip(Tooltip.create(Component.literal("每只交易股数，勾选后点击买入或卖出核对订单")));
        batchBuy =
                addRenderableWidget(
                        UiKit.primary(
                                        Component.literal(shortLabels ? "买入" : "批量买入"),
                                        b -> batch(true))
                                .bounds(layout.orderX(0), footer, buttonW, 20)
                                .build());
        batchSell =
                addRenderableWidget(
                        UiKit.danger(
                                        Component.literal(shortLabels ? "卖出" : "批量卖出"),
                                        b -> batch(false))
                                .bounds(layout.orderX(1), footer, buttonW, 20)
                                .build());
        selectAll =
                addRenderableWidget(
                        UiKit.button(
                                        Component.literal(shortLabels ? "全选" : "全选结果"),
                                        b -> {
                                            if (!selected.isEmpty()
                                                    && selected.size() == visible().size())
                                                selected.clear();
                                            else for (var row : visible()) selected.add(row.id());
                                        })
                                .bounds(layout.orderX(2), footer, buttonW, 20)
                                .build());
        addRenderableWidget(
                UiKit.button(Component.literal(shortLabels ? "重置" : "重置筛选"), b -> resetFilters())
                        .bounds(layout.orderX(3), footer, buttonW, 20)
                        .build());
        addRenderableWidget(
                UiKit.button(
                                Component.literal(shortLabels ? "持仓" : "我的股票"),
                                b -> {
                                    retainInputs();
                                    if (invalidateMarket) command("stock portfolio");
                                    else
                                        minecraft.gui.setScreen(
                                                new StockScreen(dashboard, null, range, true));
                                })
                        .bounds(layout.orderX(4), footer, buttonW, 20)
                        .build());

        addRows(false);
        // Foreground choices are a short two-column popup even at the minimum GUI scale.
        options =
                dashboard.market().listings().stream()
                        .map(StockView.Listing::industry)
                        .distinct()
                        .sorted()
                        .toList();
        int cellW = (layout.menuW() - 8) / 2;
        for (int i = 0; i <= options.size(); i++) {
            int index = i;
            String label = i == 0 ? "全部行业" : options.get(i - 1);
            industryOptionButtons.add(
                    addRenderableWidget(
                            new StockChoiceWidget(
                                    font,
                                    layout.menuX() + 4 + (i % 2) * cellW,
                                    Layout.MENU_Y + 4 + (i / 2) * Layout.MENU_ITEM,
                                    cellW - 1,
                                    Layout.MENU_ITEM - 1,
                                    Component.literal(label),
                                    () ->
                                            index == 0
                                                    ? industries.isEmpty()
                                                    : industries.contains(label),
                                    () -> toggleIndustry(index))));
        }
        for (int i = 0; i < SORTS.length; i++) {
            int index = i;
            sortOptions.add(
                    addRenderableWidget(
                            UiKit.button(
                                            Component.literal(SORTS[i]),
                                            b -> {
                                                sort = index;
                                                sortMenu = false;
                                                scroll = 0;
                                                sortButton.setMessage(
                                                        Component.literal(sortLabel()));
                                                updateIndustryOptionButtons();
                                            })
                                    .bounds(
                                            layout.menuX() + 4 + (i % 2) * cellW,
                                            Layout.MENU_Y + 4 + (i / 2) * Layout.MENU_ITEM,
                                            cellW - 1,
                                            Layout.MENU_ITEM - 1)
                                    .build()));
        }
        sortButton.setTooltip(Tooltip.create(Component.literal("选择排序方式，或点击列表的价格、涨跌和业绩标题")));
        updateIndustryOptionButtons();
    }

    private void addRows(boolean portfolio) {
        rowLayout = new StockRowLayout(columns, (text, span) -> UiKit.fit(font, text, span));
        viewport = new StockViewport<>(layout.rowCount(portfolio), this::prepare);
        int rowH = layout.rowHeight(portfolio);
        for (int i = 0; i < layout.rowCount(portfolio); i++) {
            int slot = i;
            int top = layout.listTop(portfolio) + i * rowH;
            if (!portfolio)
                rowSelectButtons.add(
                        addRenderableWidget(
                                new StockChoiceWidget(
                                        font,
                                        12,
                                        top + (rowH - 18) / 2,
                                        17,
                                        16,
                                        Component.empty(),
                                        () -> selected.contains(viewport.listing(slot).id()),
                                        () -> selectRow(slot))));
            int x = portfolio ? 10 : 30;
            rowDetailButtons.add(
                    addRenderableWidget(
                            new StockRowButton(
                                    x, top, contentWidth - 12 - x, rowH - 2, () -> openRow(slot))));
        }
        syncRowButtons(portfolio ? ownedRows() : visible(), layout.rowCount(portfolio));
    }

    private void resetFilters() {
        selected.clear();
        focusedRow = -1;
        industries.clear();
        ownedOnly = false;
        sort = 0;
        scroll = 0;
        search.setValue("");
        ownedButton.setMessage(Component.literal(ownedLabel()));
        industryButton.setMessage(Component.literal(industryLabel()));
        sortButton.setMessage(Component.literal(sortLabel()));
        updateIndustryOptionButtons();
    }

    private String ownedLabel() {
        if (layout.compact()) return ownedOnly ? "看全部" : "看持仓";
        return ownedOnly ? "显示全部" : "只看持仓";
    }

    private void initDetail() {
        int width = contentWidth;
        blocked = "";
        blockedLines = List.of();
        detailRules.clear();
        detailOutlook.clear();
        var row = detail.listing();
        for (String line : StockOutlook.current(row, detail.order()))
            detailOutlook.addAll(font.split(Component.literal(line), Math.max(40, width - 36)));
        if (StockBriefing.project(row)) deadline = StockBriefing.deadline(row);
        detailBusiness =
                font.split(
                        Component.literal(
                                row.report() != null ? row.report().description() : row.itemId()),
                        Math.max(40, width - 32));
        for (String rule : StockBriefing.rules(row))
            detailRules.addAll(font.split(Component.literal(rule), Math.max(40, width - 36)));
        var points = detail.prices();
        detailPlot =
                new Plot(
                        points,
                        points.isEmpty() ? 0 : points.getFirst().day(),
                        points.isEmpty() ? 0 : points.getLast().day(),
                        width - 69,
                        layout.plotH() - 16);
        int tabW = layout.tabW();
        int y = layout.footerY();
        addRenderableWidget(StockNavigation.refresh(height, () -> requestRange(range)));
        addRenderableWidget(
                UiKit.button(
                                Component.literal(
                                        tabW < 50 || detailBack != null
                                                ? "返回"
                                                : fromPortfolio ? "返回持仓" : "返回市场"),
                                b -> goBack())
                        .bounds(layout.tabX(0), y, tabW, 20)
                        .build());
        int[] ranges = {7, 30, 360, -1};
        for (int i = 0; i < ranges.length; i++) {
            int span = ranges[i];
            Component label = Component.literal(span < 0 ? "全部" : span + "日");
            addRenderableWidget(
                    (span == range
                                    ? UiKit.primary(label, b -> requestRange(span))
                                    : UiKit.button(label, b -> requestRange(span)))
                            .bounds(layout.tabX(i + 1), y, tabW, 20)
                            .build());
        }
        addRenderableWidget(
                UiKit.button(Component.literal(tabW < 50 ? "简报" : "经营简报"), b -> sectors())
                        .bounds(layout.tabX(5), y, tabW, 20)
                        .build());

        boolean rail = layout.orderRail();
        int x = layout.detailControlsX();
        int orderY = rail ? layout.railInputY() : y - 24;
        int left = contentWidth + 10, right = this.width - 17;
        int actionW = rail ? (right - left - 5) / 2 : 42;
        int actionY = rail ? orderY + 66 : orderY;
        quantity =
                addRenderableWidget(
                        new UiKit.Field(
                                font,
                                rail ? left : x + 28,
                                orderY,
                                rail ? right - left - 84 : 48,
                                19,
                                Component.literal("交易股数")));
        quantity.setMaxLength(32);
        quantity.setResponder(value -> updateEstimate());
        quantity.setValue(retainedQuantity);
        updateEstimate();
        var quote = detail.order();
        fillBuy =
                addRenderableWidget(
                        UiKit.button(
                                        Component.literal("买满"),
                                        b -> quantity.setValue(Integer.toString(quote.maxBuy())))
                                .tooltip(Tooltip.create(Component.literal("填入最多可买股数")))
                                .bounds(rail ? right - 80 : x + 80, orderY, 38, 19)
                                .build());
        fillSell =
                addRenderableWidget(
                        UiKit.button(
                                        Component.literal("全卖"),
                                        b -> quantity.setValue(Integer.toString(quote.maxSell())))
                                .tooltip(Tooltip.create(Component.literal("填入当前可卖股数")))
                                .bounds(rail ? right - 38 : x + 122, orderY, 38, 19)
                                .build());
        detailBuy =
                addRenderableWidget(
                        UiKit.primary(Component.literal(rail ? "核对买入" : "买入"), b -> trade(true))
                                .bounds(rail ? left : x + 164, actionY, actionW, 19)
                                .build());
        detailSell =
                addRenderableWidget(
                        UiKit.danger(Component.literal(rail ? "核对卖出" : "卖出"), b -> trade(false))
                                .bounds(rail ? right - actionW : x + 210, actionY, actionW, 19)
                                .build());
        updateAvailability();
    }

    private void updateEstimate() {
        parsedAmount = StockDisplay.amount(quantity.getValue());
        if (layout.orderRail())
            preview = StockDisplay.tradeQuote(detail.listing(), parsedAmount, detail.order());
        else estimate = StockBriefing.quote(detail.listing(), detail.order(), parsedAmount);
    }

    private void updateAvailability() {
        String previous = blocked;
        var order = detail.order();
        boolean current =
                order != null && (detail.listing().report() != null || !stale(order.day()));
        boolean open =
                quoteTag == nextTag && current && StockReview.open(detail.listing(), clockTime);
        fillBuy.active = open && !StockBriefing.closing(detail.listing()) && order.maxBuy() > 0;
        fillSell.active = open && order.maxSell() > 0;
        detailBuy.active = fillBuy.active && parsedAmount > 0 && parsedAmount <= order.maxBuy();
        detailSell.active = fillSell.active && parsedAmount > 0 && parsedAmount <= order.maxSell();
        if (quoteTag != nextTag) blocked = "订单已提交，请刷新核实成交结果";
        else if (StockBriefing.settled(detail.listing())) blocked = "已清算，未到账余款可用 /stock claim 领取";
        else if (order == null) blocked = "缺少交易数据，请使用新版服务端或文字交易";
        else if (!current) blocked = "核算日已变化，请刷新行情";
        else if (!open) blocked = "待退市股票已过交易时间";
        else if (parsedAmount < 1) blocked = "请输入 1 至 10000 的整数股数";
        else if (!detailBuy.active
                && !detailSell.active
                && (order.maxBuy() > 0 || order.maxSell() > 0)) blocked = "股数超出可交易上限";
        else blocked = "";
        if (layout.orderRail() && !blocked.equals(previous))
            blockedLines =
                    blocked.isEmpty()
                            ? List.of()
                            : font.split(Component.literal(blocked), width - contentWidth - 27);
    }

    private boolean expiredMarket() {
        return quoteTag != nextTag
                || invalidateMarket
                || (companyClock == null && legacyDay >= 0 && stale(legacyDay));
    }

    private static boolean stale(long day) {
        return clockDay >= 0
                && clockTime >= 0
                && day != (clockTime < 2000 ? clockDay - 1 : clockDay);
    }

    private void goBack() {
        if (detailBack != null) minecraft.gui.setScreen(detailBack);
        else if (detail != null && fromPortfolio) {
            if (lastMarket == null || lastMarket.expiredMarket() || dashboard == null)
                command("stock portfolio");
            else {
                var page = new StockScreen(dashboard, null, 30, true);
                page.scroll = portfolioScroll;
                minecraft.gui.setScreen(page);
            }
        } else returnToMarket();
    }

    private void sectors() {
        if (detailBack instanceof StockSectorScreen) {
            goBack();
            return;
        }
        if (lastMarket == null || lastMarket.expiredMarket() || dashboard == null) {
            command("stock sectors");
            return;
        }
        openBriefing(false);
    }

    private void openBriefing(boolean noticesOnly) {
        retainInputs();
        minecraft.gui.setScreen(
                new StockSectorScreen(
                        this,
                        dashboard.market(),
                        headlines.isEmpty() && dashboard.news() != null
                                ? dashboard.news()
                                : headlines,
                        noticesOnly,
                        industry -> {
                            var filtered = new StockScreen(dashboard, null, 30, false);
                            filtered.industries.add(industry);
                            filtered.fromHome = lastMarket != null && lastMarket.fromHome;
                            lastMarket = filtered;
                            minecraft.gui.setScreen(filtered);
                        }));
    }

    private void returnToMarket() {
        if (lastMarket == null || lastMarket.expiredMarket()) {
            command("stock");
            return;
        }
        StockScreen restored = new StockScreen(lastMarket.dashboard, null, 30, false);
        restored.copyMarketState(lastMarket);
        lastMarket = restored;
        minecraft.gui.setScreen(restored);
    }

    @Override
    public void onClose() {
        if (menuOpen()) {
            closeMenu();
            return;
        }
        if (detail != null || profile) goBack();
        else if (fromHome) UiKit.openHome();
        else closeAll();
    }

    private void closeAll() {
        exitMarket();
    }

    static void exitMarket() {
        lastMarket = null;
        Minecraft.getInstance().gui.setScreen(null);
    }

    private String sortLabel() {
        return switch (sort) {
            case 1 -> "价格↓";
            case 2 -> "价格↑";
            case 3 -> "涨跌幅↓";
            case 4 -> "涨跌幅↑";
            case 5 -> "业绩↓";
            case 6 -> "业绩↑";
            case 7 -> "持仓↓";
            case 8 -> layout.compact() ? "分红↓" : "分红预算↓";
            case 9 -> "可买↓";
            default -> layout.compact() ? "排序 ▾" : "按名称 ▾";
        };
    }

    private String industryLabel() {
        if (layout.compact()) return industries.isEmpty() ? "行业 ▾" : "行业 " + industries.size();
        return industries.isEmpty() ? "全部行业 ▾" : "行业 " + industries.size() + " 项 ▾";
    }

    private void closeMenu() {
        industryMenu = sortMenu = false;
        updateIndustryOptionButtons();
    }

    private void updateIndustryOptionButtons() {
        for (int i = 0; i < sortOptions.size(); i++) {
            Button button = sortOptions.get(i);
            button.visible = sortMenu;
            button.active = sort != i;
        }
        for (StockChoiceWidget button : industryOptionButtons) button.visible = industryMenu;
        syncRowButtons(visible(), layout.rowCount(false));
    }

    private void toggleIndustry(int option) {
        if (option == 0) industries.clear();
        else {
            String value = options.get(option - 1);
            if (!industries.add(value)) industries.remove(value);
        }
        industryButton.setMessage(Component.literal(industryLabel()));
        scroll = 0;
        updateIndustryOptionButtons();
    }

    private void retainInputs() {
        if (search != null) retainedSearch = search.getValue();
        if (quantity != null) retainedQuantity = quantity.getValue();
    }

    private StockView.Listing rowAt(int slot) {
        List<StockView.Listing> rows = profile ? ownedRows() : visible();
        int index = scroll + slot;
        return index >= 0 && index < rows.size() ? rows.get(index) : null;
    }

    private void selectRow(int slot) {
        StockView.Listing row = rowAt(slot);
        if (row == null) return;
        if (!selected.add(row.id())) selected.remove(row.id());
    }

    private void openRow(int slot) {
        StockView.Listing row = rowAt(slot);
        if (row != null) {
            focusedRow = row.id();
            command("stock check " + row.id() + " month");
        }
    }

    private void syncRowButtons(List<StockView.Listing> rows, int capacity) {
        scroll = Math.clamp(scroll, 0, Math.max(0, rows.size() - capacity));
        if (!viewport.update(rows, scroll) && rowsHidden == menuOpen()) return;
        rowsHidden = menuOpen();
        for (int slot = 0; slot < rowDetailButtons.size(); slot++) {
            boolean exists = !rowsHidden && slot < viewport.size();
            if (!profile) rowSelectButtons.get(slot).visible = exists;
            var open = rowDetailButtons.get(slot);
            open.visible = exists;
            if (exists) open.setMessage(Component.literal(rows.get(scroll + slot).name()));
            if (!profile)
                open.quoteTooltip(
                        exists && contentWidth == width ? viewport.get(slot).tooltip() : null);
        }
    }

    private List<StockView.Listing> visible() {
        if (dashboard == null) return List.of();
        String term = searchTerm;
        if (visibleCache.matches(term, sort, ownedOnly, industries)) return visibleCache.rows();
        List<StockView.Listing> rows = new ArrayList<>();
        for (StockView.Listing row : dashboard.market().listings()) {
            if (ownedOnly && row.owned() == 0) continue;
            if (!industries.isEmpty() && !industries.contains(row.industry())) continue;
            if (!StockFilters.matches(row, term)) continue;
            rows.add(row);
        }
        rows.sort(
                switch (sort) {
                    case 1 -> Comparator.comparingInt(StockView.Listing::price).reversed();
                    case 2 -> Comparator.comparingInt(StockView.Listing::price);
                    case 3 -> Comparator.comparingDouble(this::dailyPercent).reversed();
                    case 4 -> Comparator.comparingDouble(this::dailyPercent);
                    case 5 ->
                            Comparator.comparingInt(
                                            (StockView.Listing r) ->
                                                    r.report() == null ? -1 : r.report().points24())
                                    .reversed();
                    case 6 ->
                            Comparator.comparingInt(
                                    (StockView.Listing r) ->
                                            r.report() == null
                                                    ? Integer.MAX_VALUE
                                                    : r.report().points24());
                    case 7 -> Comparator.comparingInt(StockView.Listing::owned).reversed();
                    case 8 -> Comparator.comparingInt(StockBriefing::budgetRank).reversed();
                    case 9 ->
                            Comparator.comparingInt(
                                            (StockView.Listing r) -> {
                                                var order = dashboard.orders().get(r.id());
                                                return order == null ? 0 : order.maxBuy();
                                            })
                                    .reversed();
                    default -> Comparator.comparing(StockView.Listing::name);
                });
        StockFilters.retainVisible(selected, rows);
        return visibleCache.replace(term, sort, ownedOnly, industries, rows);
    }

    private int previousPrice(StockView.Listing row) {
        List<StockView.PricePoint> curve = dashboard.curves().get(row.id());
        return curve == null || curve.size() < 2
                ? row.price()
                : curve.get(curve.size() - 2).price();
    }

    private double dailyPercent(StockView.Listing row) {
        return StockDisplay.dailyPercent(row.price(), previousPrice(row));
    }

    private static int movementColor(int movement) {
        return movement > 0 ? RED : movement < 0 ? GREEN : MUTED;
    }

    private int retirementThreshold(StockView.Listing row) {
        if (row.report() != null) return 0;
        StockView.PriceRange priceRange = dashboard.ranges().get(row.id());
        return StockPricing.retirementThreshold(
                row.initialPrice(), priceRange == null ? row.price() : priceRange.high());
    }

    cn.contribution.ui.UiPage observedPage() {
        return detail != null
                ? cn.contribution.ui.UiPage.DETAIL
                : profile ? cn.contribution.ui.UiPage.PORTFOLIO : cn.contribution.ui.UiPage.MARKET;
    }

    static void command(String command) {
        var listener = Minecraft.getInstance().getConnection();
        if (listener != null) {
            if (!command.equals("stock sectors") && !command.equals("stock news"))
                ClientUiMonitor.request();
            listener.sendCommand(command);
        }
    }

    private void trade(boolean buy) {
        updateAvailability();
        if (!(buy ? detailBuy : detailSell).active) return;
        var order = detail.order();
        if (order == null || parsedAmount <= 0) return;
        review(List.of(detail.listing()), Map.of(detail.listing().id(), order), parsedAmount, buy);
    }

    private void batch(boolean buy) {
        if (submittedTag != 0 || expiredMarket() || selected.size() > 20 || menuOpen()) return;
        int count = parsedAmount;
        var rows = StockFilters.selected(visible(), selected);
        if (count < 1 || rows.isEmpty()) return;
        review(rows, dashboard.orders(), count, buy);
    }

    private boolean quoteCurrent(List<StockView.Listing> rows) {
        if (quoteTag != nextTag || detail == null && expiredMarket()) return false;
        if (companyClock != null) return true;
        if (stale(legacyDay)) return false;
        for (var row : rows) if (!StockReview.open(row, clockTime)) return false;
        return true;
    }

    private void review(
            List<StockView.Listing> rows, Map<Long, StockOrder> orders, int count, boolean buy) {
        retainInputs();
        submittedTag = 0;
        submittedSymbol = rows.size() == 1 ? String.valueOf(rows.getFirst().id()) : null;
        minecraft.gui.setScreen(
                new StockReviewScreen(
                        this,
                        rows,
                        orders,
                        count,
                        buy,
                        () -> quoteCurrent(rows),
                        () -> {
                            submittedTag = ++nextTag;
                            invalidateMarket = true;
                            if (lastMarket != null) lastMarket.selected.clear();
                            var ticket =
                                    new StockTicket(
                                            buy,
                                            count,
                                            orders.get(rows.getFirst().id()).day(),
                                            rows.stream()
                                                    .map(
                                                            row ->
                                                                    new StockTicket.Line(
                                                                            row.id(),
                                                                            StockBriefing
                                                                                    .ticketPrice(
                                                                                            row,
                                                                                            buy,
                                                                                            count)))
                                                    .toList(),
                                            submittedTag);
                            command(ticket.command());
                        }));
    }

    private void requestRange(int days) {
        if (detail != null)
            command(
                    "stock check "
                            + detail.listing().id()
                            + " "
                            + (days == 7
                                    ? "week"
                                    : days == 30 ? "month" : days == 360 ? "year" : "all"));
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == 0) {
            if (menuOpen()) {
                int count = industryMenu ? industryOptionButtons.size() : sortOptions.size();
                boolean inside =
                        event.x() >= layout.menuX()
                                && event.x() < layout.menuX() + layout.menuW()
                                && event.y() >= Layout.MENU_Y
                                && event.y() < Layout.MENU_Y + layout.menuH(count);
                if (inside || (event.y() >= Layout.FILTER_Y && event.y() < Layout.MENU_Y))
                    return super.mouseClicked(event, doubleClick);
                closeMenu();
                return true;
            }
            StockScrollbar bar = scrollbar();
            if (event.x() >= contentWidth - 12
                    && event.x() < contentWidth - 2
                    && bar.scrollable()
                    && event.y() >= bar.top()
                    && event.y() < bar.bottom()) {
                grabOffset =
                        event.y() >= bar.thumbTop()
                                        && event.y() < bar.thumbTop() + bar.thumbHeight()
                                ? (int) event.y() - bar.thumbTop()
                                : bar.thumbHeight() / 2;
                moveThumb(event.y());
                return true;
            }
            if (detail == null
                    && !profile
                    && event.y() >= 54
                    && event.y() < 70
                    && event.x() >= 12
                    && event.x() < columns.chartX()) {
                if (event.x() < 30) {
                    boolean all = !visible().isEmpty() && selected.size() == visible().size();
                    if (all) selected.clear();
                    else for (var row : visible()) selected.add(row.id());
                } else {
                    int first =
                            event.x() < columns.priceX()
                                    ? 0
                                    : event.x() < columns.changeX()
                                            ? 1
                                            : event.x() < columns.riskX()
                                                    ? 3
                                                    : event.x() < columns.ownedX() ? 5 : 7;
                    sort =
                            first == sort && (first == 1 || first == 3 || first == 5)
                                    ? first + 1
                                    : first;
                    scroll = 0;
                    sortButton.setMessage(Component.literal(sortLabel()));
                }
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    private void moveThumb(double y) {
        int next = scrollbar().valueAt(y, grabOffset);
        if (detail == null) scroll = next;
        else detailScroll = next;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (grabOffset < 0) return super.mouseDragged(event, dx, dy);
        moveThumb(event.y());
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (grabOffset < 0) return super.mouseReleased(event);
        grabOffset = -1;
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent key) {
        if (menuOpen() && key.key() == InputConstants.KEY_ESCAPE) {
            closeMenu();
            return true;
        }
        if (!menuOpen()
                && (search == null || !search.isFocused())
                && (quantity == null || !quantity.isFocused())) {
            int jump =
                    detail != null
                            ? layout.chartBottom() - Layout.DETAIL_TOP
                            : layout.rowCount(profile);
            int offset = detail == null ? scroll : detailScroll;
            int target =
                    switch (key.key()) {
                        case InputConstants.KEY_PAGEUP -> offset - jump;
                        case InputConstants.KEY_PAGEDOWN -> offset + jump;
                        case InputConstants.KEY_HOME -> 0;
                        case InputConstants.KEY_END -> Integer.MAX_VALUE;
                        default -> Integer.MIN_VALUE;
                    };
            if (target != Integer.MIN_VALUE) {
                if (detail != null) detailScroll = Math.clamp(target, 0, detailScrollMax);
                else
                    scroll =
                            Math.clamp(
                                    target,
                                    0,
                                    Math.max(0, (profile ? ownedRows() : visible()).size() - jump));
                return true;
            }
        }
        return super.keyPressed(key);
    }

    private StockScrollbar scrollbar() {
        StockScrollbar bar;
        if (detail != null) {
            bar =
                    new StockScrollbar(
                            Layout.DETAIL_TOP,
                            layout.chartBottom(),
                            detailScroll,
                            detailScrollMax,
                            layout.chartBottom() - Layout.DETAIL_TOP);
        } else {
            int capacity = layout.rowCount(profile);
            int count = profile ? ownedRows().size() : visible().size();
            bar =
                    new StockScrollbar(
                            layout.listTop(profile),
                            layout.rowsEnd(profile) - 2,
                            scroll,
                            Math.max(0, count - capacity),
                            capacity);
        }
        return bar;
    }

    private void drawScrollbar(GuiGraphicsExtractor g) {
        StockScrollbar bar = scrollbar();
        if (!bar.scrollable()) return;
        int x = contentWidth - 8;
        g.fill(x, bar.top(), x + 3, bar.bottom(), UiKit.EDGE);
        int thumb = bar.thumbTop();
        g.fill(x - 1, thumb, x + 3, thumb + bar.thumbHeight(), UiKit.JADE);
        g.fill(x - 1, thumb, x + 3, thumb + 1, TEXT);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        if (menuOpen()) return true;
        int direction = (int) Math.signum(vertical);
        if (detail != null
                && mouseY >= Layout.DETAIL_TOP
                && mouseY < layout.chartBottom()
                && mouseX < contentWidth) {
            detailScroll = Math.clamp(detailScroll - direction * 23, 0, detailScrollMax);
            return true;
        }
        if (detail == null && mouseY >= layout.listTop(profile) && mouseY < layout.listBottom()) {
            int size = profile ? ownedRows().size() : visible().size();
            scroll =
                    Math.clamp(scroll - direction, 0, Math.max(0, size - layout.rowCount(profile)));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontal, vertical);
    }

    @Override
    public void extractRenderState(
            GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        UiKit.background(graphics, width, height);
        String title =
                detail != null ? detail.listing().name() + " · 行情" : profile ? "我的股票" : "股票市场";
        boolean trading;
        String clockLabel;
        if (companyClock != null) {
            trading =
                    detail != null
                            ? detail.order() != null
                                    && (detail.order().maxBuy() > 0 || detail.order().maxSell() > 0)
                            : !invalidateMarket;
            clockLabel = "报价 " + companyClock;
        } else {
            boolean clockAvailable = clockDay >= 0 && clockTime >= 0;
            trading = clockAvailable && legacyDay >= 2 && !stale(legacyDay);
            String state =
                    legacyDay < 0
                            ? "报价不可用"
                            : StockBriefing.marketState(legacyDay, clockDay, clockTime);
            clockLabel =
                    clockAvailable
                            ? "第 " + clockDay + " 日  " + timeText(clockTime) + " · " + state
                            : "主服务器时钟暂不可用";
        }
        int end =
                detail == null
                        ? layout.clockEnd()
                        : width - (detail.listing().report() != null ? 150 : 88);
        String fullClock = clockLabel;
        if (detail == null && font.width(fullClock) > end - 88) {
            if (companyClock != null) {
                String time = companyClock.substring(companyClock.indexOf(' ') + 1);
                clockLabel = font.width(time) <= end - 88 ? time : time.substring(0, 5);
            } else if (clockDay >= 0 && clockTime >= 0) clockLabel = timeText(clockTime);
            else clockLabel = "无报价";
        }
        int clockX = Math.max(88, end - font.width(clockLabel));
        UiKit.header(
                graphics,
                font,
                0,
                0,
                width,
                "stock",
                title,
                end,
                clockLabel,
                trading ? UiKit.JADE : MUTED);
        if (mouseY >= 0 && mouseY < 27 && mouseX < end) {
            if (mouseX >= clockX && font.width(fullClock) > end - clockX)
                graphics.setTooltipForNextFrame(font, Component.literal(fullClock), mouseX, mouseY);
            else if (mouseX < clockX && font.width(title) > clockX - 39)
                graphics.setTooltipForNextFrame(font, Component.literal(title), mouseX, mouseY);
        }
        if (detail != null) updateAvailability();
        else if (!profile) {
            var rows = visible();
            boolean all = !rows.isEmpty() && selected.size() == rows.size();
            if (all != allSelected) {
                allSelected = all;
                boolean shortLabels = layout.orderW() < 49;
                selectAll.setMessage(
                        Component.literal(
                                all
                                        ? (shortLabels ? "取消" : "取消全选")
                                        : (shortLabels ? "全选" : "全选结果")));
            }
            selectAll.active = !rows.isEmpty();
            quantity.visible = batchBuy.visible = batchSell.visible = !selected.isEmpty();
            batchBuy.active =
                    batchSell.active =
                            !selected.isEmpty()
                                    && parsedAmount > 0
                                    && selected.size() <= 20
                                    && !expiredMarket();
        }
        if (detail != null) drawDetail(graphics, mouseX, mouseY);
        else {
            UiKit.panel(graphics, 8, height - 48, width - 16, 46, UiKit.PANEL, UiKit.EDGE);
            if (profile) drawProfile(graphics, mouseX, mouseY);
            else drawMarket(graphics, mouseX, mouseY);
        }
        drawScrollbar(graphics);
        super.extractRenderState(graphics, mouseX, mouseY, delta);
    }

    private void columnText(
            GuiGraphicsExtractor graphics, String value, int x, int y, int right, int color) {
        if (right > x) UiKit.label(graphics, font, value, x, y, right - x, color);
    }

    private PreparedRow prepare(StockView.Listing row) {
        var order = dashboard.orders().get(row.id());
        if (profile) {
            var position = dashboard.portfolio().positions().get(row.id());
            return new PreparedRow(rowLayout.portfolio(row, order, position), null, 0, null, null);
        }
        var points = dashboard.curves().getOrDefault(row.id(), List.of());
        long endDay =
                row.report() == null
                        ? (points.isEmpty() ? 0 : points.getLast().day())
                        : dashboard.market().day();
        var chart =
                new Plot(
                        points,
                        endDay - 29,
                        endDay,
                        columns.chartW() - 8,
                        layout.rowHeight(false) - 14);
        int previous = previousPrice(row);
        int color =
                movementColor(
                        StockDisplay.movement(
                                row.price(),
                                previous,
                                points,
                                dashboard.lastDirections() == null
                                        ? 0
                                        : dashboard.lastDirections().getOrDefault(row.id(), 0)));
        int threshold = retirementThreshold(row);
        var sector = dashboard.market().sectors().get(row.industry());
        var cells =
                rowLayout.market(
                        row, order, previous, color, threshold, sector != null && sector.cold());
        if (contentWidth == width)
            return new PreparedRow(
                    cells, chart, color, rowTooltip(row, order, previous, threshold), null);
        return new PreparedRow(
                cells, chart, color, null, inspector(row, order, previous, threshold, color));
    }

    private Inspector inspector(
            StockView.Listing row, StockOrder order, int previous, int threshold, int color) {
        var lines = new ArrayList<SidebarLine>();
        lines.add(new SidebarLine(row.name(), AMBER));
        lines.add(
                new SidebarLine(
                        "#"
                                + row.id()
                                + "  ·  "
                                + StockBriefing.type(row)
                                + "  ·  "
                                + row.industry(),
                        MUTED));
        String change = StockDisplay.changeText(StockDisplay.dailyPercent(row.price(), previous));
        lines.add(
                new SidebarLine(
                        "现价  " + row.price() + " 点    " + change,
                        previous == row.price() ? TEXT : color));
        var range = dashboard.ranges().get(row.id());
        lines.add(
                new SidebarLine(
                        "昨收 "
                                + previous
                                + (range == null
                                        ? ""
                                        : "    高 " + range.high() + "    低 " + range.low()),
                        MUTED));
        if (order == null) lines.add(new SidebarLine("暂无可用报价", MUTED));
        else {
            lines.add(
                    new SidebarLine(
                            "买入    " + available(order.maxBuy(), order.buyReason()),
                            order.maxBuy() > 0 ? UiKit.JADE : MUTED));
            lines.add(
                    new SidebarLine(
                            "卖出    " + available(order.maxSell(), order.sellReason()),
                            order.maxSell() > 0 ? TEXT : MUTED));
        }
        var report = row.report();
        if (report == null) lines.add(new SidebarLine("退市线  " + threshold, AMBER));
        else {
            lines.add(
                    new SidebarLine(
                            "基本价值 " + report.fair() + "    7日业绩 " + report.points168(), TEXT));
            if (StockBriefing.project(row))
                lines.add(new SidebarLine(StockBriefing.deadline(row), AMBER));
        }
        int space = width - contentWidth - 26;
        return new Inspector(
                lines,
                report == null
                        ? List.of()
                        : font.split(Component.literal(report.description()), space));
    }

    private void drawInspector(GuiGraphicsExtractor g, int mx, int my) {
        int x = contentWidth + 10, right = width - 16, bottom = layout.listBottom() - 2;
        UiKit.panel(
                g,
                contentWidth + 1,
                54,
                width - contentWidth - 9,
                bottom - 54,
                UiKit.PANEL,
                UiKit.EDGE);
        if (viewport.size() == 0) {
            columnText(g, "暂无可预览的股票", x, 65, right, MUTED);
            return;
        }
        int slot = 0;
        int rowH = layout.rowHeight(false);
        if (!menuOpen()
                && !minecraft.getLastInputType().isKeyboard()
                && mx >= 10
                && mx < contentWidth - 12
                && my >= Layout.MARKET_TOP) {
            int hover = (my - Layout.MARKET_TOP) / rowH;
            if (hover < viewport.size()) inspecting = viewport.listing(hover).id();
        } else if (!menuOpen() && minecraft.getLastInputType().isKeyboard()) {
            for (int i = 0; i < viewport.size(); i++) {
                if (rowDetailButtons.get(i).isFocused() || rowSelectButtons.get(i).isFocused())
                    inspecting = viewport.listing(i).id();
            }
        }
        for (int i = 0; i < viewport.size(); i++) {
            if (viewport.listing(i).id() == (inspecting < 0 ? focusedRow : inspecting)) slot = i;
        }
        int source = Layout.MARKET_TOP + slot * rowH;
        if (!menuOpen())
            g.fill(contentWidth - 14, source + 4, contentWidth - 12, source + rowH - 5, AMBER);
        var info = viewport.get(slot).inspector();
        int y = 64;
        int spacing = Math.clamp((bottom - y - 30) / 8, 14, 18);
        for (int i = 0; i < info.lines().size(); i++) {
            if (i > 0 && i % 2 == 0) {
                g.fill(x, y, right, y + 1, UiKit.EDGE);
                y += 7;
            }
            var line = info.lines().get(i);
            if (i == 4 && expiredMarket()) columnText(g, "报价已过期，请刷新", x, y, right, AMBER);
            else if (i != 5 || !expiredMarket()) {
                columnText(g, line.label(), x, y, right, line.color());
                if (mx >= x
                        && mx < right
                        && my >= y
                        && my < y + font.lineHeight
                        && font.width(line.label()) > right - x)
                    g.setTooltipForNextFrame(font, Component.literal(line.label()), mx, my);
            }
            y += spacing;
        }
        for (var line : info.description()) {
            if (y + font.lineHeight + 4 > bottom) break;
            g.text(font, line, x, y, MUTED, false);
            y += font.lineHeight + 4;
        }
    }

    private void drawLabels(GuiGraphicsExtractor g, PreparedRow row, int y) {
        for (var cell : row.cells())
            g.text(font, cell.value(), cell.x(), y + cell.y(), cell.color(), false);
    }

    private Tooltip rowTooltip(
            StockView.Listing row, StockOrder order, int previous, int threshold) {
        var extremes = dashboard.ranges().get(row.id());
        // Keep this anchored tooltip short enough to fit above or below a quote at 320x240.
        // The full report and price history remain on the detail screen.
        int max = Math.min(185, width / 2 - 10);
        var text =
                Component.literal(
                                UiKit.fit(
                                        font,
                                        row.name()
                                                + "  #"
                                                + row.id()
                                                + " · "
                                                + StockBriefing.type(row),
                                        max))
                        .withColor(DialogStyle.GOLD);
        var report = row.report();
        var lines = new ArrayList<String>();
        String price = "现价 " + row.price() + " · 昨收 " + previous;
        if (extremes != null) {
            String range = price + " · 高 " + extremes.high() + " / 低 " + extremes.low();
            if (font.width(range) > max) {
                range =
                        "现 "
                                + row.price()
                                + "  昨 "
                                + previous
                                + "  高 "
                                + extremes.high()
                                + "  低 "
                                + extremes.low();
            }
            if (font.width(range) <= max) price = range;
        }
        lines.add(price);
        if (report != null) {
            if (StockBriefing.project(row)) lines.add(StockBriefing.deadline(row));
            else if (!layout.compact()) lines.add(report.description());
            lines.add("基本价值 " + report.fair() + " · 近七天 " + report.points168() + " 分");
        } else
            lines.add(
                    "退市线 "
                            + threshold
                            + " · 现价为其 "
                            + String.format(
                                    Locale.ROOT,
                                    "%.2f",
                                    row.price() / (double) Math.max(1, threshold))
                            + " 倍");
        if (order != null) {
            String buy = available(order.maxBuy(), order.buyReason());
            String sell = available(order.maxSell(), order.sellReason());
            String both = "买 " + buy + " · 卖 " + sell;
            if (layout.compact() && font.width(both) <= max) lines.add(both);
            else {
                lines.add("买入  " + buy);
                lines.add("卖出  " + sell);
            }
        }
        for (String line : lines)
            text.append("\n")
                    .append(
                            Component.literal(UiKit.fit(font, line, max))
                                    .withColor(DialogStyle.TEXT));
        text.append("\n").append(Component.literal("点开详情 · 勾选可批量交易").withColor(DialogStyle.JADE));
        return Tooltip.create(text);
    }

    private static String available(int limit, String reason) {
        return limit > 0 ? "最多 " + limit + " 股" : reason;
    }

    private void rowBackground(
            GuiGraphicsExtractor g,
            StockView.Listing row,
            int y,
            int rowH,
            int index,
            int mx,
            int my) {
        boolean hot =
                !menuOpen() && mx >= 10 && mx < contentWidth - 12 && my >= y && my < y + rowH - 2;
        boolean picked = !profile && selected.contains(row.id());
        boolean focused = focusedRow == row.id();
        int fill =
                picked
                        ? UiKit.SELECTED
                        : hot || focused ? UiKit.RAISED : index % 2 == 0 ? UiKit.PANEL : UiKit.ALT;
        g.fill(10, y, contentWidth - 12, y + rowH - 1, fill);
        if (hot || focused) g.fill(9, y + 1, 11, y + rowH - 2, AMBER);
        if (hot) g.requestCursor(CursorTypes.POINTING_HAND);
        if (picked) g.fill(11, y + 4, 13, y + rowH - 6, UiKit.JADE);
    }

    private void drawMarket(GuiGraphicsExtractor g, int mx, int my) {
        var rows = visible();
        int capacity = layout.rowCount(false);
        int rowH = layout.rowHeight(false);
        syncRowButtons(rows, capacity);
        int price = columns.priceX(),
                change = columns.changeX(),
                risk = columns.riskX(),
                owned = columns.ownedX(),
                chart = columns.chartX();
        boolean small = columns.compact();
        g.fill(10, 54, contentWidth - 12, 70, UiKit.ALT);
        boolean headerHot = !menuOpen() && my >= 54 && my < 70 && mx >= 12 && mx < chart;
        if (headerHot) g.requestCursor(CursorTypes.POINTING_HAND);
        columnText(g, "选", 16, 58, 29, selected.isEmpty() ? MUTED : UiKit.JADE);
        columnText(g, "股票 / 行业", 32, 58, price - 4, sort == 0 ? UiKit.JADE : MUTED);
        heading(g, "现价", price, change, 1, headerHot, mx);
        heading(g, small ? "涨跌" : "当日涨跌", change, risk, 3, headerHot, mx);
        heading(g, small ? "业绩" : "24h 业绩", risk, owned, 5, headerHot, mx);
        if (!small) heading(g, "持仓", owned, chart, 7, headerHot, mx);
        columnText(g, small ? "30 日" : "近 30 日", chart + 3, 58, contentWidth - 14, MUTED);
        if (rows.isEmpty())
            centerNotice(
                    g,
                    dashboard.market().listings().isEmpty()
                            ? "暂无上市股票"
                            : ownedOnly ? "暂无匹配的持仓，点击重置查看全部" : "无匹配结果，点击重置清除筛选",
                    false);
        for (int i = scroll; i < Math.min(rows.size(), scroll + capacity); i++) {
            var row = rows.get(i);
            var quote = viewport.get(i - scroll);
            int y = Layout.MARKET_TOP + (i - scroll) * rowH;
            rowBackground(g, row, y, rowH, i, mx, my);
            drawLabels(g, quote, y);
            if (quote.chart().xs.length < 2)
                columnText(
                        g,
                        quote.chart().xs.length == 0 ? "暂无" : "首笔",
                        chart + 3,
                        y + rowH / 2 - 5,
                        contentWidth - 14,
                        MUTED);
            else paintChart(g, quote.chart(), chart + 4, y + 6, quote.color());
        }
        if (contentWidth < width) drawInspector(g, mx, my);
        if (selected.isEmpty())
            columnText(
                    g,
                    layout.compact() ? "点行看详情 · 勾选交易" : "点击股票查看详情，勾选可批量交易",
                    layout.orderFieldX() + 1,
                    layout.footerY() + 6,
                    layout.orderX(2) - 4,
                    MUTED);
        int info = height - 41;
        var market = dashboard.market();
        if (quoteTag != nextTag) columnText(g, "订单已提交，请刷新核实成交结果", 14, info, width - 12, AMBER);
        else if (expiredMarket() || companyClock == null && !market.clockFresh())
            columnText(g, "快照已过期或时钟不可用，请点击刷新", 14, info, width - 12, AMBER);
        else if (!selected.isEmpty()) {
            int count = parsedAmount;
            String note =
                    selected.size() > 20
                            ? "最多一次交易 20 只，请取消部分选择"
                            : count < 1
                                    ? "请输入 1 至 10000 的股数"
                                    : selected.size() + " 只 × " + count + " 股 · 点击买卖核对金额";
            columnText(g, note, 14, info, width - 77, count < 1 ? RED : UiKit.JADE);
            columnText(g, "已选 " + selected.size(), width - 70, info, width - 12, AMBER);
        } else {
            columnText(
                    g, "余额 " + dashboard.portfolio().balance(), 14, info, width * 28 / 100, AMBER);
            columnText(
                    g,
                    "24h 余 " + market.remainingBuy() + "/" + StockTrading.MAX_24H_BUY,
                    width * 28 / 100 + 1,
                    info,
                    width * 58 / 100,
                    UiKit.JADE);
            columnText(
                    g,
                    "市值 " + dashboard.portfolio().marketValue() + "/" + StockTrading.MAX_PORTFOLIO,
                    width * 58 / 100 + 2,
                    info,
                    width - 45,
                    TEXT);
            columnText(g, rows.size() + " 只", width - 42, info, width - 10, MUTED);
        }
        if (menuOpen())
            UiKit.panel(
                    g,
                    layout.menuX(),
                    Layout.MENU_Y,
                    layout.menuW(),
                    layout.menuH(industryMenu ? industryOptionButtons.size() : sortOptions.size()),
                    UiKit.PANEL,
                    UiKit.JADE);
    }

    private void heading(
            GuiGraphicsExtractor g,
            String title,
            int start,
            int end,
            int mode,
            boolean hot,
            int mx) {
        boolean chosen = sort == mode || (mode != 7 && sort == mode + 1);
        if (chosen) title += sort == mode ? "↓" : "↑";
        columnText(
                g,
                title,
                start,
                58,
                end - 2,
                chosen || hot && mx >= start && mx < end ? UiKit.JADE : MUTED);
    }

    private void centerNotice(GuiGraphicsExtractor g, String message, boolean portfolio) {
        int y = (layout.listTop(portfolio) + layout.rowsEnd(portfolio) - font.lineHeight) / 2;
        int x = (contentWidth - font.width(message)) / 2;
        columnText(g, message, Math.max(12, x), y, contentWidth - 12, MUTED);
    }

    private List<StockView.Listing> ownedRows() {
        if (cachedOwnedRows != null) return cachedOwnedRows;
        cachedOwnedRows =
                dashboard.market().listings().stream()
                        .filter(row -> row.owned() > 0)
                        .sorted(
                                Comparator.comparingLong(
                                                (StockView.Listing row) ->
                                                        (long) row.price() * row.owned())
                                        .reversed())
                        .toList();
        return cachedOwnedRows;
    }

    private void drawProfile(GuiGraphicsExtractor g, int mx, int my) {
        var portfolio = dashboard.portfolio();
        long gain = portfolio.unrealizedProfit();
        UiKit.panel(g, 10, 30, width - 20, 64, UiKit.PANEL, UiKit.EDGE);
        g.fill(16, 62, width - 16, 63, UiKit.EDGE);
        metric(g, 0, "账户余额", Long.toString(portfolio.balance()), UiKit.GOLD);
        metric(g, 1, "持仓市值", Long.toString(portfolio.marketValue()), UiKit.JADE);
        metric(g, 2, "持仓成本", Long.toString(portfolio.costBasis()), TEXT);
        metric(g, 3, "未实现盈亏", signed(gain), gainColor(gain));
        metric(g, 4, "收益率", portfolioPercent, gainColor(gain));
        metric(
                g,
                5,
                "已实现盈亏",
                signed(portfolio.realizedProfit()),
                gainColor(portfolio.realizedProfit()));
        columnText(
                g,
                StockBriefing.quota(dashboard.market())
                        + "  ·  总上限 "
                        + StockTrading.MAX_PORTFOLIO
                        + "  ·  单行业 "
                        + StockTrading.MAX_INDUSTRY
                        + (layout.compact() ? "" : "  ·  卖出不返额度"),
                12,
                97,
                width - 12,
                MUTED);
        columnText(
                g,
                companyClock == null
                        ? "单击看详情 · 当日新买次日可卖 · 卖出收 2% 至少 1 点"
                        : "本小时买入下小时可卖 · 项目股无分红 · 退市期只可卖出",
                14,
                height - 41,
                width - 14,
                MUTED);
        var rows = ownedRows();
        syncRowButtons(rows, layout.rowCount(true));
        if (rows.isEmpty()) centerNotice(g, "暂无持仓，可返回市场查看上市公司", true);
        int rowH = layout.rowHeight(true);
        for (int slot = 0; slot < viewport.size(); slot++) {
            int index = scroll + slot;
            int y = Layout.PROFILE_TOP + slot * rowH;
            rowBackground(g, rows.get(index), y, rowH, index, mx, my);
            drawLabels(g, viewport.get(slot), y);
        }
    }

    private void metric(GuiGraphicsExtractor g, int index, String label, String value, int color) {
        int column = index % 3;
        int x = 10 + column * (width - 20) / 3;
        int end = 10 + (column + 1) * (width - 20) / 3;
        int y = 30 + (index / 3) * 33;
        if (column != 0) g.fill(x - 1, y + 4, x, y + 27, UiKit.EDGE);
        columnText(g, label, x + 6, y + 4, end - 6, MUTED);
        columnText(g, value, x + 6, y + 17, end - 6, color);
    }

    private void drawDetail(GuiGraphicsExtractor graphics, int mx, int my) {
        int width = contentWidth;
        StockView.Listing row = detail.listing();
        int previous = detail.previousPrice();
        int direction = movementColor(detailText.direction);
        var report = row.report();
        int threshold = detailText.threshold;
        int bottom = layout.chartBottom();
        graphics.enableScissor(8, Layout.DETAIL_TOP, width - 10, bottom);
        int y = 32 - detailScroll;
        String status =
                StockBriefing.settled(row)
                        ? "已清算"
                        : StockBriefing.project(row)
                                ? (StockBriefing.closing(row) ? "只可卖出" : "无分红")
                                : report != null
                                        ? "每小时交易"
                                        : switch (row.status()) {
                                            case "RETIRING" -> "14:00 前仅卖";
                                            case "ACTIVE" -> "在市";
                                            default -> "已退市";
                                        };
        columnText(
                graphics,
                row.industry() + "  ·  " + StockBriefing.type(row) + "  ·  #" + row.id(),
                12,
                y + 1,
                width - 100,
                MUTED);
        columnText(
                graphics,
                status,
                width - 19 - font.width(status),
                y + 1,
                width - 12,
                row.status().equals("ACTIVE") ? UiKit.JADE : RED);
        String span = range < 0 ? "上市以来" : "近 " + range + " 日";
        columnText(
                graphics,
                "现价 "
                        + row.price()
                        + "  ·  当日 "
                        + detailText.change
                        + "  "
                        + signed(row.price() - previous),
                12,
                y + 17,
                width - 96,
                direction);
        columnText(graphics, span, width - 19 - font.width(span), y + 17, width - 12, AMBER);
        y += 32;
        if (report != null) {
            detailPair(
                    graphics,
                    y,
                    "基本价值 " + report.fair() + " · 溢价 " + signed(row.price() - report.fair()),
                    UiKit.JADE,
                    report.project() ? "项目股无分红" : "合格持股 " + report.eligible() + " 股",
                    AMBER);
            y += 15;
            detailPair(
                    graphics,
                    y,
                    "24h 业绩 " + report.points24() + " 分",
                    TEXT,
                    report.project()
                            ? "7 天业绩 " + report.points168() + " 分"
                            : "分红预算 " + report.budget() + "/12 点",
                    TEXT);
            y += 16;
            if (report.project()) {
                columnText(
                        graphics,
                        deadline,
                        12,
                        y,
                        width - 15,
                        StockBriefing.closing(row) ? RED : AMBER);
                y += 16;
            }
        }
        drawPriceChart(graphics, y, direction, threshold, mx, my);
        y += priceChartHeight() + 21;
        if (!detail.prices().isEmpty()) {
            detailPair(
                    graphics, y, "区间最高 " + detailPlot.high, TEXT, "区间最低 " + detailPlot.low, TEXT);
            y += 15;
        }
        detailPair(graphics, y, "昨收 " + previous, MUTED, "上市价 " + row.initialPrice(), MUTED);
        y += 15;
        for (var line : detailBusiness) {
            graphics.text(font, line, 12, y, MUTED, false);
            y += font.lineHeight + 4;
        }
        y += 7;
        var order = detail.order();
        if (order != null) {
            detailPair(
                    graphics,
                    y,
                    "余额 " + order.balance(),
                    UiKit.GOLD,
                    "24h 余 " + order.remainingBuy() + "/" + StockTrading.MAX_24H_BUY,
                    UiKit.JADE);
            y += 15;
            detailPair(
                    graphics,
                    y,
                    "行业市值 " + order.industryValue() + "/" + StockTrading.MAX_INDUSTRY,
                    TEXT,
                    "总市值 " + order.totalValue() + "/" + StockTrading.MAX_PORTFOLIO,
                    TEXT);
            y += 15;
            detailPair(
                    graphics,
                    y,
                    "持有 " + row.owned() + " 股",
                    TEXT,
                    (report != null ? "本小时锁定 " : "今日锁定 ") + order.boughtToday() + " 股",
                    MUTED);
            y += 15;
        }
        for (var line : detailOutlook) {
            graphics.text(font, line, 12, y, UiKit.GOLD, false);
            y += font.lineHeight + 4;
        }
        if (dashboard != null && !invalidateMarket) {
            var sector = dashboard.market().sectors().get(row.industry());
            columnText(
                    graphics,
                    "行业 · " + StockBriefing.summary(sector),
                    12,
                    y,
                    width - 12,
                    sector != null && sector.cold() ? AMBER : MUTED);
            y += 15;
        }
        y += 5;
        y =
                detailHeading(
                        graphics,
                        StockBriefing.project(row)
                                ? "项目经营与清算"
                                : report != null ? "公司经营与分红" : "行情与风险",
                        y);
        var rangeValue = detail.range();
        detailPair(
                graphics, y, "历史最高 " + rangeValue.high(), TEXT, "历史最低 " + rangeValue.low(), TEXT);
        y += 15;
        if (report != null) {
            detailPair(
                    graphics,
                    y,
                    report.project()
                            ? "主行业 " + row.industry()
                            : "7 天业绩 " + report.points168() + " 分",
                    UiKit.JADE,
                    "全服持有 " + report.supply() + " 股",
                    TEXT);
            y += 15;
            detailPair(
                    graphics,
                    y,
                    "上市 " + detailText.listed,
                    TEXT,
                    report.project() ? "项目基价 32 · 无分红" : "周一 00:00 UTC 分红",
                    AMBER);
            y += 21;
        } else {
            detailPair(
                    graphics,
                    y,
                    "上市日 " + row.listedDay(),
                    TEXT,
                    "已上市 " + Math.max(1, clockDay - row.listedDay() + 1) + " 日",
                    TEXT);
            y += 15;
            detailPair(
                    graphics,
                    y,
                    "退市阈值 " + threshold,
                    detailText.nearThreshold ? RED : TEXT,
                    "股价上限 " + StockPricing.priceCap(row.initialPrice()),
                    TEXT);
            y += 15;
            detailPair(
                    graphics,
                    y,
                    detailText.thresholdText,
                    detailText.nearThreshold ? RED : TEXT,
                    "卖出 2%，至少 1 点",
                    MUTED);
            y += 21;
            if (detailText.nearThreshold) {
                columnText(graphics, "接近退市线，持有者请留意交易时间", 12, y, width - 12, RED);
                y += 18;
            }
        }
        y = detailHeading(graphics, "交易规则", y);
        for (var line : detailRules) {
            graphics.text(font, line, 16, y, MUTED, false);
            y += font.lineHeight + 4;
        }
        y += 8;
        y = detailHeading(graphics, "我的持仓", y);
        var position = detail.position();
        if (row.owned() > 0 && position != null) {
            long gain = (long) row.price() * row.owned() - position.costBasis();
            detailPair(
                    graphics,
                    y,
                    "持仓 " + row.owned() + " 股",
                    TEXT,
                    "成本 " + position.costBasis(),
                    TEXT);
            y += 15;
            detailPair(
                    graphics,
                    y,
                    "均价 " + detailText.holding.average(),
                    TEXT,
                    "市值 " + ((long) row.price() * row.owned()),
                    TEXT);
            y += 15;
            detailPair(
                    graphics,
                    y,
                    "未实现 " + signed(gain) + " (" + detailText.holding.percent() + ")",
                    gain >= 0 ? RED : GREEN,
                    "已实现 " + signed(position.realizedProfit()),
                    MUTED);
            y += 15;
            detailPair(
                    graphics,
                    y,
                    "首次买入 " + detailText.firstBuy,
                    MUTED,
                    "最近买入 " + detailText.lastBuy,
                    MUTED);
            y += 15;
            detailPair(graphics, y, "最近买入价 " + position.lastBuyPrice(), MUTED, "", MUTED);
            y += 21;
        } else {
            columnText(graphics, "尚未持有", 12, y, width - 12, MUTED);
            y += 21;
        }
        y = detailHeading(graphics, "区间涨跌", y);
        columnText(graphics, "较前 7 日  " + detailText.week, 12, y, width - 12, MUTED);
        y += 15;
        columnText(graphics, "较前 30 日  " + detailText.month, 12, y, width - 12, MUTED);
        y += 15;
        columnText(graphics, "较前 360 日  " + detailText.year, 12, y, width - 12, MUTED);
        y += 24;
        detailScrollMax = Math.max(0, y + detailScroll - bottom + 8);
        graphics.disableScissor();
        detailScroll = Math.min(detailScroll, detailScrollMax);
        if (layout.orderRail()) {
            drawOrderRail(graphics);
            return;
        }
        UiKit.panel(
                graphics, 8, bottom + 1, width - 16, height - bottom - 4, UiKit.PANEL, UiKit.EDGE);
        int x = layout.detailControlsX();
        if (order != null && !StockBriefing.settled(row)) {
            int mid = width / 2;
            columnText(
                    graphics,
                    StockBriefing.closing(row)
                            ? "买 · 退市期已停买"
                            : "买 · " + available(order.maxBuy(), order.buyReason()),
                    14,
                    bottom + 6,
                    mid - 3,
                    fillBuy.active ? UiKit.JADE : MUTED);
            columnText(
                    graphics,
                    "卖 · " + available(order.maxSell(), order.sellReason()),
                    mid + 3,
                    bottom + 6,
                    width - 12,
                    fillSell.active ? UiKit.GOLD : MUTED);
        }
        String line = blocked.isEmpty() ? "余额 " + order.balance() + " · " + estimate : blocked;
        columnText(
                graphics, line, 14, bottom + 19, width - 12, blocked.isEmpty() ? TEXT : UiKit.RED);
        if (mx >= 14
                && mx < width - 12
                && my >= bottom + 18
                && my < bottom + 31
                && font.width(line) > width - 26)
            graphics.setTooltipForNextFrame(font, Component.literal(line), mx, my);
        columnText(graphics, "股数", x, layout.footerY() - 19, x + 24, MUTED);
    }

    private void drawOrderRail(GuiGraphicsExtractor g) {
        int left = contentWidth + 10, right = width - 17;
        int y = layout.railInputY();
        int bottom = Math.min(layout.chartBottom(), y + 117);
        UiKit.panel(
                g,
                contentWidth + 1,
                30,
                width - contentWidth - 9,
                bottom - 30,
                UiKit.PANEL,
                UiKit.EDGE);
        columnText(g, "交易预估", left, 41, right, AMBER);
        var order = detail.order();
        if (order != null) {
            columnText(
                    g,
                    "余额 " + order.balance() + "    持有 " + detail.listing().owned() + " 股",
                    left,
                    63,
                    right,
                    TEXT);
            columnText(
                    g,
                    "买入    " + available(order.maxBuy(), order.buyReason()),
                    left,
                    81,
                    right,
                    fillBuy.active ? UiKit.JADE : MUTED);
            columnText(
                    g,
                    "卖出    " + available(order.maxSell(), order.sellReason()),
                    left,
                    97,
                    right,
                    fillSell.active ? TEXT : MUTED);
        }
        g.fill(left, y - 23, right, y - 22, UiKit.EDGE);
        columnText(g, "交易股数", left, y - 15, right, MUTED);
        if (blocked.isEmpty()) {
            columnText(g, preview.buy(), left, y + 29, right, detailBuy.active ? AMBER : MUTED);
            columnText(
                    g, preview.sell(), left, y + 45, right, detailSell.active ? UiKit.JADE : MUTED);
        } else {
            int lineY = y + 29;
            for (var line : blockedLines) {
                g.text(font, line, left, lineY, RED, false);
                lineY += font.lineHeight + 4;
            }
        }
        if (bottom >= y + 107) columnText(g, "核对后再确认下单", left, y + 95, right, MUTED);
    }

    private int detailHeading(GuiGraphicsExtractor g, String label, int y) {
        g.fill(12, y, contentWidth - 15, y + 1, UiKit.EDGE);
        g.fill(12, y + 5, 14, y + 15, UiKit.JADE);
        g.text(font, label, 19, y + 5, AMBER, false);
        return y + 22;
    }

    private void detailPair(
            GuiGraphicsExtractor graphics,
            int y,
            String left,
            int leftColor,
            String right,
            int rightColor) {
        int middle = contentWidth / 2;
        columnText(graphics, left, 12, y, middle - 8, leftColor);
        columnText(graphics, right, middle + 4, y, contentWidth - 12, rightColor);
    }

    static void paintChart(GuiGraphicsExtractor g, Plot plot, int x, int y, int color) {
        for (var stroke : plot.strokes) {
            g.fill(
                    x + stroke.left(),
                    y + stroke.top(),
                    x + stroke.right(),
                    y + stroke.bottom(),
                    color);
        }
        int last = plot.xs.length - 1;
        if (last >= 0) {
            int u = x + plot.xs[last], v = y + plot.ys[last];
            g.fill(u - 1, v - 1, u + 2, v + 2, color);
        }
    }

    private int priceChartHeight() {
        return detail.prices().size() < 2 ? 40 : layout.plotH();
    }

    private void drawPriceChart(
            GuiGraphicsExtractor g, int y, int color, int threshold, int mx, int my) {
        int width = contentWidth;
        int h = priceChartHeight();
        if (y + h + 16 <= Layout.DETAIL_TOP || y >= layout.chartBottom()) return;
        UiKit.panel(g, 10, y, width - 24, h, UiKit.INK, UiKit.EDGE);
        var points = detail.prices();
        if (points.isEmpty()) {
            columnText(g, "暂无股价记录", width / 2 - 28, y + h / 2 - 4, width - 16, MUTED);
            return;
        }
        if (points.size() == 1) {
            var first = points.getFirst();
            String date = StockBriefing.date(detail.listing(), first.day());
            columnText(g, date + "    " + first.price() + " 点", 20, y + 8, width - 22, TEXT);
            columnText(g, "仅有一个报价，下一次记录后显示走势", 20, y + 23, width - 22, MUTED);
            return;
        }
        var chart = detailPlot;
        int x = 48, top = y + 8;
        int right = x + chart.width;
        int lastY = top + chart.height - 1;
        for (int i = 0; i <= 4; i++) {
            int lineY = top + (chart.height - 1) * i / 4;
            g.fill(x, lineY, right, lineY + 1, UiKit.ALT);
            int lineX = x + (chart.width - 1) * i / 4;
            g.fill(lineX, top, lineX + 1, lastY + 1, UiKit.ALT);
        }
        if (chart.low == chart.high) {
            columnText(
                    g, Integer.toString(chart.low), 16, top + chart.height / 2 - 4, x - 4, MUTED);
        } else {
            columnText(g, Integer.toString(chart.high), 16, top - 4, x - 4, MUTED);
            columnText(g, Integer.toString(chart.low), 16, lastY - 4, x - 4, MUTED);
            int middle = chart.low + (chart.high - chart.low) / 2;
            if (middle > chart.low)
                columnText(
                        g, Integer.toString(middle), 16, top + chart.y(middle) - 4, x - 4, MUTED);
        }
        boolean company = detail.listing().report() != null;
        if (threshold >= chart.low && threshold <= chart.high && chart.low != chart.high) {
            int lineY = top + chart.y(threshold);
            for (int u = x; u < right; u += 7)
                g.fill(u, lineY, Math.min(u + 4, right), lineY + 1, company ? AMBER : RED);
            columnText(
                    g,
                    (company ? "基本价值 " : "退市线 ") + threshold,
                    x + 5,
                    lineY < top + 13 ? lineY + 3 : lineY - 11,
                    right - 5,
                    company ? AMBER : RED);
        }
        paintChart(g, chart, x, top, color);
        var axis = detailText.axis;
        int axisY = y + h + 4;
        columnText(g, company ? "UTC" : "日", 16, axisY, x - 4, MUTED);
        if (!axis.first().isEmpty()) {
            columnText(g, axis.first(), x, axisY, x + chart.width / 3, MUTED);
            String end = axis.last();
            columnText(
                    g,
                    end,
                    Math.max(x + 2 * chart.width / 3, right - font.width(end)),
                    axisY,
                    right,
                    MUTED);
        }
        if (!axis.middle().isEmpty()) {
            String mid = axis.middle();
            columnText(
                    g,
                    mid,
                    Math.max(x + chart.width / 3, x + (chart.width - font.width(mid)) / 2),
                    axisY,
                    x + 2 * chart.width / 3,
                    MUTED);
        }
        if (mx < x
                || mx >= right
                || my < top
                || my > lastY
                || my < Layout.DETAIL_TOP
                || my >= layout.chartBottom()) return;
        int nearest = chart.nearest(mx - x);
        var point = points.get(nearest);
        int u = x + chart.xs[nearest], v = top + chart.ys[nearest];
        g.fill(u, top, u + 1, lastY + 1, UiKit.GOLD);
        g.fill(u - 2, v - 2, u + 3, v + 3, UiKit.INK);
        g.fill(u - 1, v - 1, u + 2, v + 2, UiKit.GOLD);
        if (hoveredIndex != nearest) {
            hoveredLabel =
                    StockBriefing.date(detail.listing(), point.day())
                            + " · "
                            + point.price()
                            + " 点";
            hoveredIndex = nearest;
        }
        String label = hoveredLabel;
        int w = Math.min(font.width(label) + 12, chart.width / 2 - 8);
        int badgeX = u < x + chart.width / 2 ? right - w - 2 : x + 2;
        int badgeY = Math.max(Layout.DETAIL_TOP + 1, top + 2);
        UiKit.panel(g, badgeX, badgeY, w, 18, UiKit.PANEL, UiKit.GOLD);
        columnText(g, label, badgeX + 6, badgeY + 5, badgeX + w - 5, UiKit.GOLD);
    }

    private static String timeText(int ticks) {
        if (ticks < 0) return "--:--";
        int minute = Math.floorMod(ticks + 6000, 24000) * 1440 / 24000;
        return "%02d:%02d".formatted(minute / 60, minute % 60);
    }
}
