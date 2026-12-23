package cn.contribution.client;

import cn.contribution.ui.ContributionActionLayout;
import cn.contribution.ui.ContributionUiNetwork;
import cn.contribution.ui.HomeLayout;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Optional pixel-aligned account tables; commands and data remain server-authoritative. */
final class ContributionScreen extends Screen {
    private static final int PANEL = UiKit.PANEL, PANEL_ALT = UiKit.ALT;
    private static final int TEXT = UiKit.TEXT, MUTED = UiKit.MUTED, ACCENT = UiKit.JADE;
    private HomeLayout homeLayout;
    private int bodyBottom;
    private int mouseX, mouseY;
    private ContributionUiNetwork.Snapshot snapshot;
    private long searchDue;
    private long lastNavigation;
    private String submittedSearch = "";
    private final Map<String, EditBox> fields = new HashMap<>();
    private int scroll;
    private String error = "";

    private ContributionScreen(ContributionUiNetwork.Snapshot snapshot) {
        super(Component.literal(snapshot.title()));
        this.snapshot = snapshot;
    }

    static void receive(ContributionUiNetwork.Snapshot snapshot) {
        Minecraft client = Minecraft.getInstance();
        if (client.gui.screen() instanceof ContributionScreen current
                && current.snapshot.view().equals(snapshot.view())) {
            current.retainedFields.clear();
            for (var entry : current.fields.entrySet())
                current.retainedFields.put(entry.getKey(), entry.getValue().getValue());
            current.snapshot = snapshot;
            current.rebuildWidgets();
            if (snapshot.view().equals("admin") && current.fields.containsKey("target"))
                current.setFocused(current.fields.get("target"));
            return;
        }
        client.gui.setScreen(new ContributionScreen(snapshot));
    }

    private final Map<String, String> retainedFields = new HashMap<>();

    private boolean home() {
        return "home".equals(snapshot.view());
    }

    private int top() {
        return snapshot.fields().isEmpty() ? 62 : 104;
    }

    private int bottom() {
        return bodyBottom;
    }

    private int rowHeight() {
        return switch (snapshot.view()) {
            case "history", "ranking" -> 18;
            case "industries" -> 16;
            default -> 23;
        };
    }

    private int capacity() {
        return Math.max(1, (bottom() - top()) / rowHeight());
    }

    private boolean profile() {
        return "profile".equals(snapshot.view());
    }

    private int maxScroll() {
        return profile()
                ? Math.max(0, (172 - (bottom() - top()) + rowHeight() - 1) / rowHeight())
                : Math.max(0, snapshot.rows().size() - capacity());
    }

    private final java.util.List<ContributionRowWidget> rowWidgets = new java.util.ArrayList<>();

    private void syncRows() {
        scroll = Math.max(0, Math.min(scroll, maxScroll()));
        for (int slot = 0; slot < rowWidgets.size(); slot++) {
            int index = scroll + slot;
            var widget = rowWidgets.get(slot);
            widget.visible =
                    widget.active =
                            index < snapshot.rowCommands().size()
                                    && !snapshot.rowCommands().get(index).isBlank();
        }
    }

    @Override
    protected void init() {
        fields.clear();
        rowWidgets.clear();
        int fieldCount = snapshot.fields().size();
        if (fieldCount > 0) {
            int fieldWidth = (width - 36 - (fieldCount - 1) * 8) / fieldCount;
            for (int i = 0; i < fieldCount; i++) {
                var definition = snapshot.fields().get(i);
                EditBox box =
                        addRenderableWidget(
                                new UiKit.Field(
                                        font,
                                        18 + i * (fieldWidth + 8),
                                        66,
                                        fieldWidth,
                                        19,
                                        Component.literal(definition.label())));
                box.setMaxLength(definition.maxLength());
                box.setValue(retainedFields.getOrDefault(definition.key(), definition.value()));
                fields.put(definition.key(), box);
                if (snapshot.view().equals("admin") && definition.key().equals("target")) {
                    submittedSearch = definition.value();
                    box.setResponder(value -> searchDue = System.currentTimeMillis() + 450);
                }
            }
        }
        var localActions =
                snapshot.actions().stream().filter(action -> !navigation(action)).toList();
        int count = localActions.size();
        bodyBottom = height - 36 - ((count + 3) / 4) * 24;
        if (home() && count > 0) {
            homeLayout = HomeLayout.fit(width, height, count);
            for (int i = 0; i < count; i++) {
                var bounds = homeLayout.tile(i);
                var action = localActions.get(i);
                var destination = action.command().split(" ");
                addRenderableWidget(
                        new HomeTile(
                                bounds.x(),
                                bounds.y(),
                                bounds.width(),
                                bounds.height(),
                                action.label(),
                                destination.length > 2 ? destination[2] : "home",
                                () -> run(action.command())));
            }
            addRenderableWidget(
                    UiKit.button(Component.literal("关闭"), b -> closeAll())
                            .bounds(
                                    homeLayout.x() + homeLayout.width() - 70,
                                    homeLayout.footer(),
                                    70,
                                    20)
                            .build());
            return;
        }
        for (int i = 0; i < count; i++) {
            var action = localActions.get(i);
            var bounds = ContributionActionLayout.bounds(snapshot.view(), count, i, width, height);
            Button button =
                    (action.label().equals("刷新")
                                    ? UiKit.primary(
                                            Component.literal(action.label()),
                                            ignored -> run(action.command()))
                                    : UiKit.button(
                                            Component.literal(action.label()),
                                            ignored -> run(action.command())))
                            .bounds(bounds.x(), bounds.y(), bounds.width(), bounds.height())
                            .build();
            button.active = !action.command().isBlank();
            addRenderableWidget(button);
        }
        int navWidth = Math.max(30, (width - 34) / 3);
        var parent =
                UiKit.button(Component.literal("返回上级"), ignored -> run("contribution ui back"))
                        .bounds(12, height - 29, navWidth, 19)
                        .build();
        parent.active = !home();
        addRenderableWidget(parent);
        var root =
                UiKit.button(Component.literal("首页"), ignored -> run("contribution ui home"))
                        .bounds(17 + navWidth, height - 29, navWidth, 19)
                        .build();
        root.active = !home();
        addRenderableWidget(root);
        addRenderableWidget(
                UiKit.button(Component.literal("关闭"), ignored -> closeAll())
                        .bounds(22 + 2 * navWidth, height - 29, navWidth, 19)
                        .build());
        addRowWidgets();
    }

    private void addRowWidgets() {
        if (profile() || snapshot.rowCommands().isEmpty()) return;
        for (int slot = 0; slot < capacity(); slot++) {
            final int offset = slot;
            rowWidgets.add(
                    addRenderableWidget(
                            new ContributionRowWidget(
                                    12,
                                    top() + slot * rowHeight(),
                                    width - 24,
                                    rowHeight() - 2,
                                    () -> {
                                        int index = scroll + offset;
                                        if (index < snapshot.rowCommands().size())
                                            run(snapshot.rowCommands().get(index));
                                    })));
        }
        syncRows();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    cn.contribution.ui.UiPage observedPage() {
        return cn.contribution.ui.UiPage.contribution(snapshot.view());
    }

    private static void command(String value) {
        var connection = Minecraft.getInstance().getConnection();
        if (connection != null) {
            if (!value.equals("contribution ui close")) ClientUiMonitor.request();
            connection.sendCommand(value.startsWith("/") ? value.substring(1) : value);
        }
    }

    private void run(String template) {
        long now = System.nanoTime();
        if (now - lastNavigation < 250_000_000L) return;
        lastNavigation = now;
        String command = template;
        for (var field : snapshot.fields()) {
            EditBox box = fields.get(field.key());
            String value = box == null ? "" : box.getValue().strip();
            if (command.contains("$(" + field.key() + ")") && value.isBlank()) {
                error = "请填写" + field.label();
                return;
            }
            command = command.replace("$(" + field.key() + ")", value);
        }
        error = "";
        command(command);
    }

    private static boolean navigation(ContributionUiNetwork.Action action) {
        return action.command().equals("contribution ui back")
                || action.command().equals("contribution ui home")
                || action.command().equals("contribution ui close");
    }

    private void closeAll() {
        command("contribution ui close");
        super.onClose();
    }

    @Override
    public void onClose() {
        if (home()) closeAll();
        else command("contribution ui back");
    }

    @Override
    public void tick() {
        super.tick();
        if (searchDue > 0
                && System.currentTimeMillis() >= searchDue
                && fields.containsKey("target")) {
            searchDue = 0;
            String value = fields.get("target").getValue().strip();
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
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (y >= top() && y <= bottom()) {
            scroll = Math.max(0, Math.min(maxScroll(), scroll - (int) Math.signum(vertical)));
            syncRows();
            return true;
        }
        return super.mouseScrolled(x, y, horizontal, vertical);
    }

    private int[] widths() {
        int available = width - 32;
        return switch (snapshot.view()) {
            case "ranking" -> new int[] {available / 8, available * 3 / 8, available / 2};
            case "history" ->
                    new int[] {
                        available * 18 / 100,
                        available * 13 / 100,
                        available * 11 / 100,
                        available * 15 / 100,
                        available * 17 / 100,
                        available
                                - available * 18 / 100
                                - available * 13 / 100
                                - available * 11 / 100
                                - available * 15 / 100
                                - available * 17 / 100
                    };
            case "industries" ->
                    new int[] {
                        available / 5,
                        available / 5,
                        available / 5,
                        available / 5,
                        available - 4 * (available / 5)
                    };
            case "stats" ->
                    new int[] {available / 3, available / 3, available - 2 * (available / 3)};
            case "account" ->
                    new int[] {
                        available / 6, available / 5, available - available / 6 - available / 5
                    };
            case "admin", "accounts" ->
                    new int[] {
                        available / 4, available / 6, available - available / 4 - available / 6
                    };
            case "checkin" ->
                    new int[] {
                        available / 4,
                        available * 2 / 5,
                        available - available / 4 - available * 2 / 5
                    };
            default -> new int[] {available};
        };
    }

    private void cells(
            GuiGraphicsExtractor graphics, List<String> values, int y, int[] widths, int color) {
        int x = 18;
        for (int column = 0; column < Math.min(values.size(), widths.length); column++) {
            String value = values.get(column);
            int max = Math.max(8, widths[column] - 7);
            int tint = color;
            if (color == TEXT) {
                if (snapshot.view().equals("history") && column == 2)
                    tint = value.startsWith("-") ? UiKit.RED : UiKit.GREEN;
                if (snapshot.view().equals("ranking") && column == 0
                        || profile() && column == 0 && values == snapshot.rows().getFirst())
                    tint = UiKit.GOLD;
            }
            UiKit.label(graphics, font, value, x, y, max, tint);
            if (mouseX >= x
                    && mouseX < x + widths[column]
                    && mouseY >= y - 4
                    && mouseY < y + 11
                    && mouseY >= top() - 13
                    && mouseY < bottom()
                    && font.width(value) > max)
                graphics.setTooltipForNextFrame(font, Component.literal(value), mouseX, mouseY);
            x += widths[column];
        }
    }

    private void renderHome(GuiGraphicsExtractor g) {
        var frame = homeLayout;
        int x = frame.x(), y = frame.y(), w = frame.width(), h = frame.hero();
        int mid = y + h / 2;
        boolean full = w >= 390;
        UiKit.panel(g, x, y, w, h, UiKit.RAISED, UiKit.EDGE);
        g.fill(x + 2, y + 3, x + 4, y + h - 3, UiKit.JADE);
        UiKit.icon(g, "home", x + 12, mid - 8);
        int left = x + 34;
        UiKit.label(g, font, snapshot.title(), left, mid - 11, w / 3, UiKit.GOLD);
        var summary =
                snapshot.rows().isEmpty() ? List.of("", "—", "—") : snapshot.rows().getFirst();
        UiKit.label(g, font, summary.get(0), left, mid + 3, w / 3 - 28, UiKit.MUTED);
        for (int i = 1; i <= 2; i++) {
            int start = x + w * (i == 1 ? 40 : 70) / 100;
            g.fill(start - 7, mid - 12, start - 6, mid + 12, UiKit.EDGE);
            UiKit.label(g, font, i == 1 ? "可用贡献值" : "历史总收入", start, mid - 11, w / 4, UiKit.MUTED);
            UiKit.label(
                    g,
                    font,
                    summary.get(i),
                    start,
                    mid + 3,
                    w / 4,
                    i == 1 ? UiKit.JADE : UiKit.TEXT);
        }
        String message =
                snapshot.note().isBlank()
                        ? (full ? "CSU · YSU    /    贡献值系统" : "CSU · YSU")
                        : snapshot.note();
        UiKit.label(g, font, message, x, frame.footer() + 6, w - 78, UiKit.MUTED);
    }

    private void renderProfile(GuiGraphicsExtractor g) {
        scroll = Math.min(scroll, maxScroll());
        int y = top() - scroll * rowHeight(), available = width - 32;
        int[] accountWidths = {
            available / 6, available / 5, available - available / 6 - available / 5
        };
        int[] thirds = {available / 3, available / 3, available - 2 * (available / 3)};
        g.enableScissor(12, top(), width - 12, bottom());
        cells(g, List.of("余额", "历史总收入", "UUID"), y, accountWidths, ACCENT);
        cells(g, snapshot.rows().get(0), y + 17, accountWidths, TEXT);
        cells(g, List.of("原始放置", "原始挖掘", "个人总建设度"), y + 45, thirds, ACCENT);
        cells(g, snapshot.rows().get(1), y + 62, thirds, TEXT);
        g.text(font, "行业建设度", 18, y + 88, ACCENT, false);
        for (int i = 2; i < snapshot.rows().size(); i++) {
            int rowY = y + 105 + (i - 2) * 22;
            g.fill(12, rowY - 4, width - 12, rowY + 15, i % 2 == 0 ? PANEL : PANEL_ALT);
            cells(g, snapshot.rows().get(i), rowY, thirds, TEXT);
        }
        g.disableScissor();
        if (maxScroll() > 0) {
            g.fill(width - 12, top(), width - 9, bottom(), UiKit.EDGE);
            int thumb = Math.max(10, (bottom() - top()) * (bottom() - top()) / 172);
            int thumbY = top() + (bottom() - top() - thumb) * scroll / maxScroll();
            g.fill(width - 12, thumbY, width - 9, thumbY + thumb, ACCENT);
        }
    }

    @Override
    public void extractRenderState(
            GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        this.mouseX = mouseX;
        this.mouseY = mouseY;
        UiKit.background(graphics, width, height);
        if (home() && homeLayout != null) {
            renderHome(graphics);
            super.extractRenderState(graphics, mouseX, mouseY, delta);
            return;
        }
        String icon =
                switch (snapshot.view()) {
                    case "profile" -> "account";
                    case "leaderboard_industries" -> "ranking";
                    default -> snapshot.view();
                };
        UiKit.icon(graphics, icon, 12, 6);
        UiKit.label(graphics, font, snapshot.title(), 34, 10, width - 48, UiKit.GOLD);
        graphics.fill(8, 27, width - 8, 28, UiKit.EDGE);
        String subtitle = error.isBlank() ? snapshot.note() : error;
        UiKit.label(
                graphics, font, subtitle, 14, 34, width - 28, error.isBlank() ? MUTED : UiKit.RED);
        if (mouseY >= 29 && mouseY <= 45 && font.width(subtitle) > width - 28)
            graphics.setTooltipForNextFrame(font, Component.literal(subtitle), mouseX, mouseY);
        for (int i = 0; i < snapshot.fields().size(); i++) {
            int fieldWidth =
                    (width - 36 - (snapshot.fields().size() - 1) * 8) / snapshot.fields().size();
            graphics.text(
                    font,
                    snapshot.fields().get(i).label(),
                    18 + i * (fieldWidth + 8),
                    52,
                    MUTED,
                    false);
        }
        if (profile()) {
            renderProfile(graphics);
        } else if (!home()) {
            int[] widths = widths();
            if (!snapshot.headers().isEmpty()) {
                graphics.fill(12, top() - 14, width - 12, top() - 1, UiKit.RAISED);
                cells(graphics, snapshot.headers(), top() - 11, widths, ACCENT);
            }
            int size = snapshot.rows().size();
            syncRows();
            if (size == 0 && !snapshot.headers().isEmpty())
                graphics.text(font, "暂无记录", 18, top() + 8, MUTED, false);
            for (int index = scroll; index < Math.min(size, scroll + capacity()); index++) {
                int y = top() + (index - scroll) * rowHeight();
                graphics.fill(
                        12, y, width - 12, y + rowHeight() - 2, index % 2 == 0 ? PANEL : PANEL_ALT);
                cells(graphics, snapshot.rows().get(index), y + 5, widths, TEXT);
            }
            if (size > capacity()) {
                int trackTop = top(), trackBottom = bottom() - 2;
                graphics.fill(width - 12, trackTop, width - 9, trackBottom, UiKit.EDGE);
                int thumb = Math.max(10, (trackBottom - trackTop) * capacity() / size);
                int thumbY =
                        trackTop
                                + (trackBottom - trackTop - thumb)
                                        * scroll
                                        / Math.max(1, size - capacity());
                graphics.fill(width - 12, thumbY, width - 9, thumbY + thumb, ACCENT);
            }
        }
        graphics.fill(12, height - 33, width - 12, height - 32, UiKit.EDGE);
        super.extractRenderState(graphics, mouseX, mouseY, delta);
    }
}
