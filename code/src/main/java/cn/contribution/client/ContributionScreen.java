package cn.contribution.client;

import cn.contribution.ui.ContributionUiNetwork.Action;
import cn.contribution.ui.ContributionUiNetwork.Snapshot;
import cn.contribution.ui.UiPage;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/** Opt-in client view. Data, permissions, pagination and actions come from the server. */
final class ContributionScreen extends Screen {
    private Snapshot snapshot;
    private AccountLayout homeLayout;
    private AccountLayout.CheckIn checkIn;
    private int left, right, top, bottom, rowHeight, tableRight;
    private int[] columns;
    private List<List<String>> displayRows;
    private int scroll, grabOffset = -1;
    private StockScrollbar bar;
    private final List<ContributionRowWidget> buttons = new ArrayList<>();
    private EditBox target;
    private long searchDue, lastNavigation;
    private String error = "", submittedSearch = "", summary = "", range = "";
    private Action query;
    private AccountFooter footer;
    private int sortColumn = -1;
    private boolean descending;
    private List<Integer> order = List.of();
    private long revealed = System.nanoTime();

    private float reveal() {
        if (snapshot.rows().size() < 2 || !snapshot.rows().get(1).contains("animate")) return 1;
        return Math.clamp((System.nanoTime() - revealed) / 180000000f, 0f, 1f);
    }

    private ContributionScreen(Snapshot snapshot) {
        super(Component.literal(snapshot.title()));
        this.snapshot = snapshot;
    }

    static void receive(Snapshot page) {
        Minecraft client = Minecraft.getInstance();
        if (client.gui.screen() instanceof ContributionScreen current
                && current.snapshot.view().equals(page.view())) {
            boolean refocus = current.target != null && current.target.isFocused();
            String focused =
                    current.getFocused() instanceof Button b
                                    && !(b instanceof ContributionRowWidget)
                            ? b.getMessage().getString()
                            : "";
            boolean samePage = AccountLayout.samePage(current.snapshot.actions(), page.actions());
            if (!current.snapshot.rows().equals(page.rows())) current.revealed = System.nanoTime();
            current.lastNavigation = 0;
            current.snapshot = page;
            if (!samePage) current.scroll = 0;
            current.error = "";
            current.rebuildWidgets();
            if (refocus && current.target != null) current.setFocused(current.target);
            else if (!focused.isBlank()) {
                for (var child : current.children()) {
                    if (child instanceof Button button
                            && button.active
                            && focused.equals(button.getMessage().getString())) {
                        current.setFocused(button);
                        break;
                    }
                }
            }
        } else client.gui.setScreen(new ContributionScreen(page));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    UiPage observedPage() {
        return UiPage.contribution(snapshot.view());
    }

    private boolean home() {
        return snapshot.view().equals("home");
    }

    private boolean profile() {
        return snapshot.view().equals("profile");
    }

    private int capacity() {
        return Math.max(1, (bottom - top) / rowHeight);
    }

    private boolean hasCommands() {
        return !snapshot.rowCommands().isEmpty();
    }

    @Override
    protected void init() {
        grabOffset = -1;
        buttons.clear();
        List<Action> actions = snapshot.actions().stream().filter(a -> !navigation(a)).toList();
        if (home()) {
            initHome(actions);
        } else {
            left = Math.max(12, (width - 608) / 2);
            right = width - left;
            top = 34;
            summary = AccountLayout.summary(snapshot.view(), snapshot.note());
            if (snapshot.view().equals("checkin"))
                checkIn = AccountLayout.CheckIn.from(snapshot.note());
            if (checkIn != null) top += 32;
            else if (!summary.isBlank()) top += 17;
            var tabs = new ArrayList<Action>();
            var tools = new ArrayList<Action>();
            var inline = new ArrayList<Action>();
            String refresh = "";
            for (Action action : actions) {
                if (action.label().equals("刷新")) refresh = action.command();
                if (isTab(action)) tabs.add(action);
                else if (!snapshot.fields().isEmpty()
                        && (action.command().contains("$(target)")
                                || action.command().equals("contribution ui admin")))
                    inline.add(action);
                else tools.add(action);
            }
            if (!tabs.isEmpty()) {
                int w = Math.min(92, (right - left + 4) / tabs.size() - 4);
                for (int i = 0; i < tabs.size(); i++) {
                    Action tab = tabs.get(i);
                    addAction(
                            tab,
                            left + i * (w + 4),
                            top,
                            w,
                            20,
                            AccountLayout.selected(tab.command(), refresh));
                }
                top += 25;
            }
            if (!snapshot.fields().isEmpty()) {
                if (snapshot.view().equals("admin")
                        && inline.stream()
                                .noneMatch(a -> a.command().equals("contribution ui admin")))
                    inline.add(new Action("重置列表", ""));
                initSearch(inline);
            }
            initFooter(tools);
            if (!profile()) initTable();
            addAction(new Action("返回", "contribution ui back"), width - 118, 4, 34, 18, false);
            addAction(new Action("首页", "contribution ui home"), width - 80, 4, 34, 18, false);
        }
        addRenderableWidget(UiKit.closeButton(width - 8, this::closeAll));
    }

    private int homeHeaderRight;

    private void initHome(List<Action> actions) {
        boolean hub = snapshot.rows().size() >= 2;
        int topSpace = hub && snapshot.rows().size() > 2 ? 20 : 0;
        homeLayout = AccountLayout.fit(width, height - topSpace);
        if (topSpace > 0) {
            var f = homeLayout;
            homeLayout =
                    new AccountLayout(
                            f.x(), f.y() + topSpace, f.width(), f.height(), f.rail(), f.gap());
            int n = snapshot.rows().size() - 2;
            int step = (f.width() + 4) / n;
            for (int i = 0; i < n; i++) {
                var item = snapshot.rows().get(i + 2);
                if (item.size() < 2) continue;
                String text = item.getFirst();
                var button =
                        UiKit.button(
                                        Component.literal(UiKit.fit(font, text, step - 14)),
                                        b -> run(item.get(1)))
                                .bounds(f.x() + step * i, homeLayout.y() - 22, step - 4, 18)
                                .tooltip(
                                        net.minecraft.client.gui.components.Tooltip.create(
                                                Component.literal(text)))
                                .build();
                addRenderableWidget(button);
            }
        }
        boolean admin = actions.stream().anyMatch(a -> a.command().equals("contribution ui admin"));
        int edge = admin ? width - 116 : width - 46;
        if (hub) {
            int size = Math.min(116, Math.max(69, edge - 104));
            addAction(
                    new Action(size < 96 ? "待办与搜索" : "待办 · 搜索 · 收藏", "contribution hub"),
                    edge - size,
                    4,
                    size,
                    18,
                    true);
            edge -= size + 4;
        }
        homeHeaderRight = edge;
        int[] count = new int[4];
        for (Action a : actions) {
            String[] parts = a.command().split(" ", 4);
            String key = parts.length > 2 ? parts[2] : "";
            int section = AccountLayout.section(key);
            if (section >= 0 && section < 4) {
                var box = homeLayout.tile(section, count[section]++);
                addRenderableWidget(
                        new HomeTile(box, a.label(), key, section == 0, () -> run(a.command())));
            } else addAction(a, width - 112, 4, 66, 18, false);
        }
    }

    private boolean isTab(Action a) {
        return switch (snapshot.view()) {
            case "ranking" ->
                    switch (a.label()) {
                        case "富豪榜", "历史贡献", "总建设度", "各行业榜" -> true;
                        default -> false;
                    };
            case "history" ->
                    switch (a.label()) {
                        case "全部", "股票买入", "股票卖出" -> true;
                        default -> false;
                    };
            default -> false;
        };
    }

    private void addAction(Action a, int x, int y, int w, int h, boolean highlighted) {
        Component label = Component.literal(a.label());
        Button.OnPress press = b -> run(a.command());
        var button =
                (highlighted ? UiKit.primary(label, press) : UiKit.button(label, press))
                        .bounds(x, y, w, h)
                        .build();
        button.active = !a.command().isBlank();
        addRenderableWidget(button);
    }

    private void initSearch(List<Action> inline) {
        var field = snapshot.fields().getFirst();
        int end = right - 68 * inline.size();
        if (target == null) {
            target =
                    new UiKit.Field(
                            font, left, top, end - left, 20, Component.literal(field.label()));
            target.setMaxLength(field.maxLength());
            target.setHint(Component.literal(field.label()));
            submittedSearch = field.value();
            target.setValue(submittedSearch);
            target.setResponder(
                    value -> {
                        error = "";
                        searchDue = System.currentTimeMillis() + 450;
                    });
        } else {
            // Reuse the actual editor while an asynchronous prefix search is pending.
            target.setPosition(left, top);
            target.setWidth(end - left);
        }
        addRenderableWidget(target);
        query = null;
        for (int i = 0; i < inline.size(); i++) {
            Action a = inline.get(i);
            boolean submit = a.command().contains("$(target)");
            if (submit) query = a;
            addAction(a, end + 4 + 68 * i, top, 64, 20, submit);
        }
        top += 25;
    }

    private void initFooter(List<Action> actions) {
        footer = AccountFooter.layout(snapshot.view(), actions, left, right, height);
        bottom = footer.top();
        for (var slot : footer.slots()) {
            Action a = slot.action();
            addAction(a, slot.x(), slot.y(), slot.width(), 20, a.label().equals("查看流水"));
        }
    }

    private void initTable() {
        displayRows =
                switch (snapshot.view()) {
                    case "activity", "activity_raw" ->
                            snapshot.rows().stream().map(AccountLayout::receiptRow).toList();
                    default -> snapshot.rows();
                };
        if (!snapshot.headers().isEmpty()) top += 19;
        rowHeight = AccountLayout.rowHeight(snapshot.view(), bottom - top);
        tableRight = right - (snapshot.rows().size() > capacity() ? 10 : 0);
        columns =
                AccountLayout.columns(
                        snapshot.view(), tableRight - left - 8 - (hasCommands() ? 33 : 0));
        order = AccountLayout.sorted(snapshot.view(), displayRows, sortColumn, descending);
        if (!snapshot.headers().isEmpty() && displayRows.size() > 1) {
            int headerX = left + 4;
            for (int col = 0; col < Math.min(columns.length, snapshot.headers().size()); col++) {
                final int field = col;
                var sorter =
                        new ContributionRowWidget(
                                headerX,
                                top - 19,
                                columns[col],
                                19,
                                () -> {
                                    descending = sortColumn == field && !descending;
                                    sortColumn = field;
                                    order =
                                            AccountLayout.sorted(
                                                    snapshot.view(),
                                                    displayRows,
                                                    sortColumn,
                                                    descending);
                                    scrollTo(0);
                                });
                sorter.setMessage(Component.literal("按" + snapshot.headers().get(col) + "排序"));
                sorter.setTooltip(
                        net.minecraft.client.gui.components.Tooltip.create(
                                Component.literal("按本页的" + snapshot.headers().get(col) + "排序")));
                addRenderableWidget(sorter);
                headerX += columns[col];
            }
        }
        if (hasCommands() || !displayRows.isEmpty()) {
            for (int slot = 0; slot < capacity(); slot++) {
                final int offset = slot;
                buttons.add(
                        addRenderableWidget(
                                new ContributionRowWidget(
                                        left,
                                        top + slot * rowHeight,
                                        tableRight - left,
                                        rowHeight,
                                        () -> {
                                            if (scroll + offset >= order.size()) return;
                                            int index = order.get(scroll + offset);
                                            if (!hasCommands())
                                                minecraft.gui.setScreen(
                                                        new RowDetails(
                                                                this,
                                                                snapshot.headers(),
                                                                snapshot.rows().get(index)));
                                            else if (index < snapshot.rowCommands().size())
                                                run(snapshot.rowCommands().get(index));
                                        })));
            }
        }
        scrollTo(scroll);
    }

    private String rowAction() {
        return snapshot.view().equals("checkin") ? "领取" : "查看";
    }

    private void scrollTo(int value) {
        int size = snapshot.rows().size();
        int maximum = Math.max(0, size - capacity());
        scroll = Math.clamp(value, 0, maximum);
        bar = new StockScrollbar(top, bottom, scroll, maximum, capacity());
        range = maximum > 0 ? (scroll + 1) + " – " + (scroll + capacity()) + " / " + size : "";
        for (int slot = 0; slot < buttons.size(); slot++) {
            int index = scroll + slot < order.size() ? order.get(scroll + slot) : size;
            var widget = buttons.get(slot);
            widget.visible =
                    widget.active =
                            index < size
                                    && (!hasCommands()
                                            || index < snapshot.rowCommands().size()
                                                    && !snapshot.rowCommands()
                                                            .get(index)
                                                            .isBlank());
            if (widget.visible)
                widget.setMessage(
                        Component.literal(
                                rowAction() + " " + snapshot.rows().get(index).getFirst()));
            else if (widget.isFocused()) setFocused(null);
        }
    }

    private static boolean navigation(Action a) {
        return switch (a.command()) {
            case "contribution ui back", "contribution ui home", "contribution ui close" -> true;
            default -> false;
        };
    }

    private static void command(String value) {
        var connection = Minecraft.getInstance().getConnection();
        if (connection != null) {
            if (!value.equals("contribution ui close")) ClientUiMonitor.request();
            connection.sendCommand(value.startsWith("/") ? value.substring(1) : value);
        }
    }

    private void run(String template) {
        if (template.isBlank()) return;
        if (template.contains("$(target)")) {
            String name = target.getValue().strip();
            if (name.isEmpty()) {
                error = "请输入玩家名称或 UUID";
                setFocused(target);
                return;
            }
            template = template.replace("$(target)", name);
        }
        long now = System.nanoTime();
        if (lastNavigation != 0
                && now - lastNavigation < 250_000_000L
                && !template.equals("contribution ui back")
                && !template.equals("contribution ui home")) return;
        lastNavigation = now;
        searchDue = 0;
        if (template.equals("contribution ui admin") && target != null) {
            target.setValue("");
            submittedSearch = "";
            searchDue = 0;
        }
        error = "";
        command(template);
    }

    void closeAll() {
        command("contribution ui close");
        super.onClose();
    }

    @Override
    public void onClose() {
        if (home()) closeAll();
        else run("contribution ui back");
    }

    @Override
    public void tick() {
        super.tick();
        if (searchDue > 0 && System.currentTimeMillis() >= searchDue && target != null) {
            searchDue = 0;
            String value = target.getValue().strip();
            if (!value.equals(submittedSearch)) {
                submittedSearch = value;
                command(
                        value.isEmpty()
                                ? "contribution ui admin"
                                : "contribution ui admin_search " + value);
            }
        }
    }

    @Override
    public boolean keyPressed(KeyEvent key) {
        if (target != null && target.isFocused()) {
            if (query != null
                    && (key.key() == InputConstants.KEY_RETURN
                            || key.key() == InputConstants.KEY_NUMPADENTER)) {
                run(query.command());
                return true;
            }
        } else if (bar != null && key.modifiers() == 0) {
            if (!bar.scrollable()
                    && (key.key() == InputConstants.KEY_PAGEUP
                            || key.key() == InputConstants.KEY_PAGEDOWN)) {
                String label = key.key() == InputConstants.KEY_PAGEUP ? "上一页" : "下一页";
                for (var slot : footer.slots()) {
                    if (slot.action().label().equals(label)) {
                        run(slot.action().command());
                        return true;
                    }
                }
            }
            if (!bar.scrollable()) return super.keyPressed(key);
            int value =
                    switch (key.key()) {
                        case InputConstants.KEY_HOME -> 0;
                        case InputConstants.KEY_END -> snapshot.rows().size();
                        case InputConstants.KEY_PAGEUP -> scroll - capacity();
                        case InputConstants.KEY_PAGEDOWN -> scroll + capacity();
                        default -> Integer.MIN_VALUE;
                    };
            if (value != Integer.MIN_VALUE) {
                scrollTo(value);
                return true;
            }
        }
        return super.keyPressed(key);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (bar != null
                && bar.scrollable()
                && vertical != 0
                && x >= left
                && x < right
                && y >= top
                && y < bottom) {
            scrollTo(scroll - (int) Math.signum(vertical));
            return true;
        }
        return super.mouseScrolled(x, y, horizontal, vertical);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == 0
                && bar != null
                && bar.scrollable()
                && event.x() >= tableRight
                && event.x() < right
                && event.y() >= top
                && event.y() < bottom) {
            int offset = (int) event.y() - bar.thumbTop();
            grabOffset = offset >= 0 && offset < bar.thumbHeight() ? offset : bar.thumbHeight() / 2;
            scrollTo(bar.valueAt(event.y(), grabOffset));
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (grabOffset < 0) return super.mouseDragged(event, dx, dy);
        int value = bar.valueAt(event.y(), grabOffset);
        if (value != scroll) scrollTo(value);
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (grabOffset < 0) return super.mouseReleased(event);
        grabOffset = -1;
        return true;
    }

    private String icon() {
        return switch (snapshot.view()) {
            case "profile", "stats" -> "account";
            case "accounts" -> "admin";
            case "activity", "activity_raw" -> "receipt";
            case "leaderboards", "leaderboard_industries" -> "ranking";
            default -> snapshot.view();
        };
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        UiKit.background(g, width, height);
        String title =
                switch (snapshot.title()) {
                    case "流水 · self" -> "我的流水";
                    case "流水 · *" -> "全服流水";
                    default -> snapshot.title();
                };
        UiKit.header(
                g,
                font,
                0,
                0,
                width,
                icon(),
                title,
                home() ? homeHeaderRight : width - 125,
                "",
                UiKit.MUTED);
        if (mx >= 32
                && mx < (home() ? homeHeaderRight : width - 125)
                && my >= 0
                && my < 26
                && font.width(title) > (home() ? homeHeaderRight : width - 125) - 32)
            g.setTooltipForNextFrame(font, Component.literal(title), mx, my);
        if (home()) new AccountOverview(g, font, mx, my).home(homeLayout, snapshot, reveal());
        else {
            if (profile()) {
                new AccountOverview(g, font, mx, my)
                        .profile(snapshot.rows(), left, top, right - left, bottom - top);
            } else {
                renderSummary(g, mx, my);
                renderTable(g, mx, my);
                if (!range.isEmpty() && footer.rangeWidth() > 0) {
                    int w = Math.min(font.width(range), footer.rangeWidth());
                    int x = footer.rangeX() + (footer.rangeWidth() - w) / 2;
                    UiKit.label(g, font, range, x, height - 23, w, UiKit.MUTED);
                    if (font.width(range) > w
                            && mx >= x
                            && mx < x + w
                            && my >= height - 29
                            && my < height - 9)
                        g.setTooltipForNextFrame(font, Component.literal(range), mx, my);
                }
            }
            g.fill(left, bottom, right, bottom + 1, UiKit.EDGE);
        }
        super.extractRenderState(g, mx, my, delta);
    }

    private void renderSummary(GuiGraphicsExtractor g, int mx, int my) {
        if (checkIn != null) {
            int max = right - left - 2;
            UiKit.label(g, font, checkIn.label(), left + 1, 35, max, UiKit.TEXT);
            int separator = summary.lastIndexOf(" · ");
            if (separator >= 0) {
                String zone = summary.substring(separator + 3);
                int w = font.width(zone);
                if (w + 10 + font.width(checkIn.label()) <= max)
                    g.text(font, zone, right - w - 1, 35, UiKit.MUTED, false);
            }
            if (mx >= left && mx < right && my >= 32 && my < 57)
                g.setTooltipForNextFrame(font, Component.literal(summary), mx, my);
            g.fill(left, 51, right, 56, UiKit.RAISED);
            int filled = checkIn.filled(right - left);
            if (filled > 0) g.fill(left, 51, left + filled, 56, UiKit.JADE);
            return;
        }
        String notice = error.isBlank() ? summary : error;
        UiKit.label(
                g,
                font,
                notice,
                left + 1,
                34,
                right - left - 2,
                error.isBlank() ? UiKit.MUTED : UiKit.RED);
        if (!notice.isBlank()
                && error.isBlank()
                && mx >= left
                && mx < right
                && my >= 30
                && my < 47
                && (!summary.equals(snapshot.note()) || font.width(summary) > right - left - 2))
            g.setTooltipForNextFrame(font, Component.literal(snapshot.note()), mx, my);
    }

    private void renderTable(GuiGraphicsExtractor g, int mx, int my) {
        if (!snapshot.headers().isEmpty()) {
            g.fill(left, top - 19, tableRight, top, UiKit.RAISED);
            cells(g, snapshot.headers(), top - 19, 19, true, mx, my);
        }
        if (snapshot.rows().isEmpty()) {
            int mid = (top + bottom) / 2;
            String empty =
                    switch (snapshot.view()) {
                        case "checkin" -> "当前没有限时签到活动";
                        case "admin" -> "没有匹配的玩家";
                        case "history" -> "当前筛选下没有流水";
                        default -> "暂无记录";
                    };
            UiKit.icon(g, icon(), (left + right) / 2 - 8, mid - 16);
            g.text(
                    font,
                    empty,
                    (left + right - font.width(empty)) / 2,
                    mid + 7,
                    UiKit.MUTED,
                    false);
        }
        int end = Math.min(snapshot.rows().size(), scroll + capacity());
        for (int i = scroll; i < end; i++) {
            int slot = i - scroll, y = top + slot * rowHeight;
            var row = displayRows.get(order.get(i));
            boolean mine = snapshot.view().equals("ranking") && row.get(1).endsWith("（我）");
            boolean clickable = slot < buttons.size() && buttons.get(slot).active;
            boolean hot =
                    clickable
                            && (buttons.get(slot).isFocused()
                                    || mx >= left
                                            && mx < tableRight
                                            && my >= y
                                            && my < y + rowHeight);
            g.fill(
                    left,
                    y,
                    tableRight,
                    y + rowHeight,
                    (mine || hot) ? UiKit.SELECTED : i % 2 == 0 ? UiKit.PANEL : UiKit.ALT);
            if (mine) g.fill(left, y, left + 2, y + rowHeight, UiKit.GOLD);
            cells(g, row, y, rowHeight, false, mx, my);
            if (clickable && hasCommands())
                g.text(
                        font,
                        rowAction(),
                        tableRight - 27,
                        y + (rowHeight - 8) / 2,
                        hot ? UiKit.GOLD : UiKit.JADE,
                        false);
        }
        if (bar.scrollable()) {
            g.fill(right - 6, top, right - 3, bottom, UiKit.EDGE);
            g.fill(
                    right - 7,
                    bar.thumbTop(),
                    right - 2,
                    bar.thumbTop() + bar.thumbHeight(),
                    grabOffset >= 0 || mx >= tableRight && mx < right ? UiKit.GOLD : UiKit.MUTED);
        }
    }

    private void cells(
            GuiGraphicsExtractor g,
            List<String> cells,
            int y,
            int h,
            boolean header,
            int mx,
            int my) {
        int x = left + 4;
        for (int i = 0; i < Math.min(cells.size(), columns.length); i++) {
            String raw = cells.get(i);
            String value =
                    header
                            ? (i == sortColumn ? (descending ? "↓ " : "↑ ") : "") + raw
                            : AccountLayout.format(snapshot.view(), i, raw);
            int cellWidth =
                    cells.size() == 1 && columns.length > 1 ? tableRight - left - 8 : columns[i];
            int available = cellWidth - 8;
            int xpos = x + 4;
            if (AccountLayout.numeric(snapshot.view(), i))
                xpos += Math.max(0, available - font.width(value));
            int tint = header ? UiKit.MUTED : color(i, raw);
            UiKit.label(g, font, value, xpos, y + (h - 8) / 2, available, tint);
            if (mx >= x
                    && mx < x + cellWidth
                    && my >= y
                    && my < y + h
                    && (!value.equals(raw) || font.width(value) > available))
                g.setTooltipForNextFrame(
                        font,
                        Component.literal(value.equals(raw) ? raw : value + "  (" + raw + ")"),
                        mx,
                        my);
            x += cellWidth;
        }
    }

    private int color(int i, String value) {
        return switch (snapshot.view()) {
            case "ranking" -> i == 0 ? UiKit.GOLD : i == 2 ? UiKit.JADE : UiKit.TEXT;
            case "history" ->
                    i == 2
                            ? (value.startsWith("-") ? UiKit.RED : UiKit.GREEN)
                            : i == 0 ? UiKit.MUTED : UiKit.TEXT;
            case "activity_raw" -> i == 1 ? UiKit.GOLD : UiKit.TEXT;
            case "activity" -> {
                if (value.startsWith("距下") || value.startsWith("本小时")) yield UiKit.GOLD;
                if (value.startsWith("分组") || value.startsWith("勘探")) yield UiKit.JADE;
                yield value.contains("封顶") ? UiKit.RED : UiKit.TEXT;
            }
            case "checkin" -> i == 2 ? UiKit.GOLD : UiKit.TEXT;
            default -> UiKit.TEXT;
        };
    }
}
