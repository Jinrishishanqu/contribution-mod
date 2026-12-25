package cn.contribution.client;

import cn.contribution.ui.DialogStyle;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractScrollArea;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.MultiLineTextWidget;
import net.minecraft.client.gui.components.ScrollableLayout;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.layouts.GridLayout;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.dialog.DialogConnectionAccess;
import net.minecraft.client.gui.screens.dialog.DialogScreen;
import net.minecraft.client.gui.screens.dialog.body.DialogBodyHandlers;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.dialog.ActionButton;
import net.minecraft.server.dialog.DialogAction;
import net.minecraft.server.dialog.MultiActionDialog;
import net.minecraft.server.dialog.body.DialogBody;
import net.minecraft.server.dialog.body.PlainMessage;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

/** Use the native connection, events and field bindings, but lay out a separate client screen. */
public final class ServerPageScreen extends DialogScreen<MultiActionDialog> {
    private static final Component SEPARATOR = Component.literal("\n");
    private final MultiActionDialog page;
    private final DialogConnectionAccess access;
    private final String key;
    private final List<ActionButton> records = new ArrayList<>(), actions = new ArrayList<>();
    private final boolean directory;
    private ActionButton previous, next, primary, refresh;
    private final long openedAt = System.nanoTime();
    private Button confirm;
    private boolean submitted;
    private PageForm form;
    private PageLayout layout;
    private ScrollableLayout reader, rail;
    private Pager pager;

    private static String key(MultiActionDialog page) {
        String prefix = DialogStyle.DIALOG_MARKER + ".";
        if (page.common().title().getContents() instanceof TranslatableContents title
                && title.getKey().startsWith(prefix))
            return title.getKey().substring(prefix.length());
        return "";
    }

    public static boolean supports(MultiActionDialog page) {
        return DialogStyle.iconKeys().contains(key(page));
    }

    public ServerPageScreen(
            Screen previousScreen, MultiActionDialog page, DialogConnectionAccess access) {
        super(previousScreen, page, access);
        this.page = page;
        this.access = access;
        this.key = key(page);
        this.directory = DialogStyle.layout(page) == DialogStyle.Layout.DIRECTORY;
        for (var item : page.actions()) {
            if (item.equals(page.exitAction().orElse(null))) continue;
            var role = DialogStyle.role(item);
            if (role == DialogStyle.Role.PREVIOUS && previous == null) previous = item;
            else if (role == DialogStyle.Role.NEXT && next == null) next = item;
            else if (role == DialogStyle.Role.REFRESH && refresh == null) refresh = item;
            else if (role == DialogStyle.Role.PRIMARY && primary == null) primary = item;
            else if (role == DialogStyle.Role.RECORD) records.add(item);
            else actions.add(item);
        }
    }

    private static String caption(ActionButton action) {
        return action.button().label().getString().strip();
    }

    cn.contribution.ui.UiPage observedPage() {
        return cn.contribution.ui.UiPage.dialog(key);
    }

    public void initPage() {
        if (form == null) form = new PageForm(this, font, page.common().inputs());
        repositionElements();
    }

    @Override
    public void onClose() {
        runAction(form.resolve(page.onCancel()), DialogAction.CLOSE);
    }

    private void activate(ActionButton item) {
        if (item == primary && confirm != null) {
            if (!confirm.active || submitted || minecraft.gui.screen() != this) return;
            submitted = true;
            confirm.active = false;
        }
        var resolved = form.resolve(item.action());
        if (resolved.orElse(null) instanceof net.minecraft.network.chat.ClickEvent.RunCommand)
            ClientUiMonitor.dialogRequest();
        runAction(resolved);
    }

    private UiKit.Builder control(ActionButton item, boolean main) {
        var name = Component.literal(caption(item));
        Button.OnPress press = b -> activate(item);
        var builder = main ? UiKit.primary(name, press) : UiKit.button(name, press);
        item.button().tooltip().ifPresent(t -> builder.tooltip(Tooltip.create(t)));
        return builder;
    }

    private void header() {
        var info =
                UiKit.button(
                                Component.literal("服务器内容"),
                                button ->
                                        minecraft.gui.setScreen(
                                                WarningScreen.create(minecraft, access, this)))
                        .tooltip(
                                Tooltip.create(
                                        Component.translatable("menu.custom_screen_info.tooltip")))
                        .bounds(layout.infoX(), 4, PageLayout.INFO_WIDTH, 18)
                        .build();
        info.setTabOrderGroup(-10);
        addRenderableWidget(info);
        page.exitAction()
                .filter(back -> back.action().isPresent())
                .ifPresent(
                        back ->
                                addRenderableWidget(
                                        control(back, false)
                                                .bounds(layout.backX(), 4, layout.backWidth(), 18)
                                                .build()));
        addRenderableWidget(
                UiKit.closeButton(
                        layout.headerRight(),
                        () -> runAction(Optional.empty(), DialogAction.CLOSE)));
    }

    private void footer() {
        if (refresh != null) {
            addRenderableWidget(
                    control(refresh, false)
                            .bounds(
                                    layout.left(),
                                    layout.footerY(),
                                    PageLayout.PAGE_WIDTH,
                                    PageLayout.FOOTER_HEIGHT)
                            .build());
        }
        confirm = null;
        if (primary != null) {
            Button submit =
                    addRenderableWidget(
                            control(primary, true)
                                    .bounds(
                                            layout.submitX(),
                                            layout.footerY(),
                                            layout.submitWidth(),
                                            PageLayout.FOOTER_HEIGHT)
                                    .build());
            if (caption(primary).startsWith("确认")
                    || DialogStyle.tone(caption(primary)) == DialogStyle.RED) {
                confirm = submit;
                confirm.active =
                        !submitted && System.nanoTime() - openedAt >= UiKit.CONFIRM_DELAY_NANOS;
            }
        }
        pager = Pager.create(layout, previous, next, this::activate);
        if (pager != null) {
            addRenderableWidget(pager.previous());
            addRenderableWidget(pager.next());
        }
    }

    @Override
    public void tick() {
        super.tick();
        if (!submitted
                && confirm != null
                && !confirm.active
                && System.nanoTime() - openedAt >= UiKit.CONFIRM_DELAY_NANOS) confirm.active = true;
    }

    record Pager(Button previous, Button next) {
        static Pager create(
                PageLayout layout,
                ActionButton previous,
                ActionButton next,
                Consumer<ActionButton> activate) {
            if (previous == null && next == null) return null;
            return new Pager(
                    button(previous, "上一页", layout.previousX(), layout.footerY(), activate),
                    button(next, "下一页", layout.nextX(), layout.footerY(), activate));
        }

        private static Button button(
                ActionButton item, String fallback, int x, int y, Consumer<ActionButton> activate) {
            // Dispatching an empty native action closes the dialog. Never bind it at a boundary.
            boolean enabled = item != null && item.action().isPresent();
            var label = Component.literal(item == null ? fallback : caption(item));
            var builder =
                    UiKit.button(
                                    label,
                                    b -> {
                                        if (enabled) activate.accept(item);
                                    })
                            .bounds(x, y, PageLayout.PAGE_WIDTH, PageLayout.FOOTER_HEIGHT);
            if (item != null)
                item.button().tooltip().ifPresent(t -> builder.tooltip(Tooltip.create(t)));
            var button = builder.build();
            button.active = enabled;
            return button;
        }

        boolean keyPressed(KeyEvent event) {
            if (event.modifiers() != 0) return false;
            var target =
                    switch (event.key()) {
                        case InputConstants.KEY_PAGEUP -> previous;
                        case InputConstants.KEY_PAGEDOWN -> next;
                        default -> null;
                    };
            if (target == null) return false;
            if (target.active) target.onPress(event);
            return true;
        }
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        // Leave editing and selection keys with the native fields. Never submit via a page key.
        if (pager != null && page.common().inputs().isEmpty() && pager.keyPressed(event))
            return true;
        return super.keyPressed(event);
    }

    private void addBody(LinearLayout group, DialogBody body, int width) {
        var widget = DialogBodyHandlers.createBodyElement(this, body);
        if (widget instanceof MultiLineTextWidget text) {
            text.setCentered(false).setMaxWidth(width);
            group.addChild(text);
        } else if (widget != null) group.addChild(widget, s -> s.alignHorizontallyCenter());
    }

    private void addText(LinearLayout column, int width) {
        // Native pages join adjacent lines to avoid the standard ten-pixel paragraph gap.
        // Only unwrap our exact separator, preserving styled segments and inline click targets.
        var group = LinearLayout.vertical().spacing(4);
        for (var body : page.common().body()) {
            if (body instanceof PlainMessage text
                    && text.contents().getContents().equals(Component.empty().getContents())
                    && text.contents().getStyle().isEmpty()
                    && text.contents().getSiblings().contains(SEPARATOR)) {
                var line = Component.empty();
                for (var part : text.contents().getSiblings()) {
                    if (part.equals(SEPARATOR)) {
                        addBody(group, new PlainMessage(line, width), width);
                        line = Component.empty();
                    } else line.append(part);
                }
                addBody(group, new PlainMessage(line, width), width);
            } else addBody(group, body, width);
        }
        if (!page.common().body().isEmpty()) column.addChild(group);
    }

    private void addRecords(LinearLayout column, int width) {
        if (records.isEmpty()) return;
        int cols = directory ? layout.columns() : 1;
        int tile = (width - PageLayout.GAP * (cols - 1)) / cols;
        var grid = new GridLayout().columnSpacing(PageLayout.GAP).rowSpacing(directory ? 5 : 3);
        for (int i = 0; i < records.size(); i++) {
            var record = records.get(i);
            grid.addChild(
                    new PageTile(font, record.button(), tile, directory, b -> activate(record)),
                    i / cols,
                    i % cols);
        }
        column.addChild(grid);
    }

    private void addActions(LinearLayout column, int width, boolean sidebar) {
        if (actions.isEmpty()) return;
        boolean shortLabels =
                actions.stream()
                        .allMatch(item -> font.width(caption(item)) <= (width - 6) / 2 - 12);
        int cols = !sidebar && shortLabels && actions.size() > 1 ? 2 : 1;
        var grid = new GridLayout().columnSpacing(6).rowSpacing(4);
        int w = (width - 6 * (cols - 1)) / cols;
        boolean promoted = primary != null;
        for (int i = 0; i < actions.size(); i++) {
            var item = actions.get(i);
            boolean promote = !promoted && DialogStyle.role(item) == DialogStyle.Role.ACCENT;
            promoted |= promote;
            grid.addChild(control(item, promote).size(w, 21).build(), i / cols, i % cols);
        }
        column.addChild(grid);
    }

    private ScrollableLayout scroll(LinearLayout column, int x, int w, ScrollableLayout old) {
        var view =
                new ScrollableLayout(
                        minecraft,
                        column,
                        layout.viewport(),
                        ScrollableLayout.ReserveStrategy.RIGHT);
        view.setMinWidth(w);
        view.setScrollbarSpacing(2);
        view.arrangeElements();
        view.setMaxHeight(layout.viewport());
        view.setPosition(x + PageLayout.PAD, PageLayout.TOP + PageLayout.PAD);
        view.visitWidgets(
                widget -> {
                    addRenderableWidget(widget);
                    if (old != null && widget instanceof AbstractScrollArea area)
                        area.setScrollAmount(old.getScrollAmount());
                });
        return view;
    }

    @Override
    protected void repositionElements() {
        clearWidgets();
        boolean separate =
                actions.size() > 1
                        && (!records.isEmpty()
                                || !page.common().inputs().isEmpty()
                                || !page.common().body().isEmpty());
        layout = PageLayout.measure(width, height, directory, separate);
        header();
        int w = PageLayout.inner(layout.main());
        var body = LinearLayout.vertical().spacing(8);
        addText(body, w);
        form.arrange(body, w);
        addRecords(body, w);
        if (layout.rail() == 0) addActions(body, w, false);
        reader = scroll(body, layout.left(), w, reader);
        if (layout.rail() > 0) {
            int other = PageLayout.inner(layout.rail());
            var side = LinearLayout.vertical();
            addActions(side, other, true);
            rail = scroll(side, layout.railX(), other, rail);
        } else rail = null;
        footer();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        UiKit.background(g, width, height);
        String title = getTitle().getString().strip();
        int titleEnd = layout.infoX() - PageLayout.GAP;
        UiKit.header(g, font, 0, 0, width, key, title, titleEnd, "", UiKit.MUTED);
        int titleStart = 32;
        if (mx >= titleStart
                && mx < titleEnd
                && my >= 0
                && my < 26
                && font.width(title) > titleEnd - titleStart)
            g.setTooltipForNextFrame(font, Component.literal(title), mx, my);
        UiKit.panel(
                g,
                layout.left(),
                PageLayout.TOP,
                layout.main(),
                layout.viewport() + 2 * PageLayout.PAD,
                UiKit.PANEL,
                UiKit.EDGE);
        if (rail != null)
            UiKit.panel(
                    g,
                    layout.railX(),
                    PageLayout.TOP,
                    layout.rail(),
                    layout.viewport() + 2 * PageLayout.PAD,
                    UiKit.ALT,
                    UiKit.EDGE);
        super.extractRenderState(g, mx, my, delta);
    }
}
