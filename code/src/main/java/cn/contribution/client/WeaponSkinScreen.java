package cn.contribution.client;

import cn.contribution.items.WeaponSkinPayload;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/** Local paginated gallery and enlarged confirmation; never changes inventory client-side. */
public final class WeaponSkinScreen extends Screen {
    private final String token;
    private final List<ItemStack> items;
    private final List<WeaponSkinCard> cards = new ArrayList<>();
    private int page;
    private int selected = -1;
    private WeaponSkinLayout layout;

    private WeaponSkinScreen(WeaponSkinPayload payload) {
        super(Component.literal(payload.title()));
        token = payload.token();
        items =
                payload.choices().stream()
                        .map(net.minecraft.world.item.ItemStackTemplate::create)
                        .toList();
    }

    cn.contribution.ui.UiPage observedPage() {
        return selected >= 0
                ? cn.contribution.ui.UiPage.SKIN_PREVIEW
                : cn.contribution.ui.UiPage.SKINS;
    }

    public static void receive(WeaponSkinPayload payload) {
        Minecraft client = Minecraft.getInstance();
        if (client.level != null && !payload.choices().isEmpty())
            client.gui.setScreen(new WeaponSkinScreen(payload));
    }

    private int pageCount() {
        return (items.size() + layout.capacity() - 1) / layout.capacity();
    }

    @Override
    protected void init() {
        cards.clear();
        int first = selected >= 0 ? selected : layout == null ? 0 : page * layout.capacity();
        layout = WeaponSkinLayout.of(width, height);
        page = Math.clamp(first / layout.capacity(), 0, pageCount() - 1);
        int buttonWidth = Math.clamp((layout.right() - layout.left() - 52) / 3, 32, 112);
        int y = height - 27;
        addRenderableWidget(
                UiKit.button(Component.literal("关闭"), b -> minecraft.gui.setScreen(null))
                        .bounds(width - 46, 5, 38, 18)
                        .build());
        if (selected >= 0) {
            addRenderableWidget(
                    UiKit.button(Component.literal("返回列表"), b -> back())
                            .bounds(layout.left(), y, buttonWidth, 20)
                            .build());
            addRenderableWidget(
                    UiKit.danger(Component.literal("确认定型"), b -> confirm())
                            .bounds(layout.right() - buttonWidth, y, buttonWidth, 20)
                            .build());
            return;
        }
        for (int n = 0; n < layout.capacity(); n++) {
            int index = page * layout.capacity() + n;
            if (index >= items.size()) break;
            var card =
                    new WeaponSkinCard(
                            font,
                            layout.left() + n % layout.columns() * layout.cardWidth(),
                            layout.top() + n / layout.columns() * layout.cardHeight(),
                            layout.cardWidth() - 5,
                            layout.cardHeight() - 5,
                            items.get(index),
                            () -> {
                                selected = index;
                                rebuildWidgets();
                            });
            cards.add(card);
            addRenderableWidget(card);
        }
        var prev =
                addRenderableWidget(
                        UiKit.button(Component.literal("上一页"), b -> turn(-1))
                                .bounds(layout.left(), y, buttonWidth, 20)
                                .build());
        prev.active = page > 0;
        var next =
                addRenderableWidget(
                        UiKit.button(Component.literal("下一页"), b -> turn(1))
                                .bounds(layout.right() - buttonWidth, y, buttonWidth, 20)
                                .build());
        next.active = page + 1 < pageCount();
    }

    private void back() {
        selected = -1;
        rebuildWidgets();
    }

    private void turn(int direction) {
        page += direction;
        rebuildWidgets();
    }

    private void confirm() {
        if (selected < 0 || selected >= items.size()) return;
        var connection = minecraft.getConnection();
        if (connection != null)
            connection.sendCommand("weapon_skin select " + token + " " + selected);
        minecraft.gui.setScreen(null);
    }

    @Override
    public void onClose() {
        if (selected >= 0) back();
        else super.onClose();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (selected < 0 && vertical != 0) {
            int next = page + (vertical < 0 ? 1 : -1);
            if (next >= 0 && next * layout.capacity() < items.size()) {
                page = next;
                rebuildWidgets();
            }
            return true;
        }
        return super.mouseScrolled(x, y, horizontal, vertical);
    }

    static void largeItem(GuiGraphicsExtractor g, ItemStack item, int x, int y, int side) {
        if (item.isEmpty() || side <= 0) return;
        g.enableScissor(x, y, x + side, y + side);
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale(side / 16.0f);
        g.item(item, 0, 0);
        g.pose().popMatrix();
        g.disableScissor();
    }

    private void centered(GuiGraphicsExtractor g, String text, int y, int maxWidth, int color) {
        UiKit.label(
                g,
                font,
                text,
                (width - Math.min(maxWidth, font.width(text))) / 2,
                y,
                maxWidth,
                color);
    }

    private void confirmation(GuiGraphicsExtractor g, int x, int y) {
        var item = items.get(selected);
        int panel = Math.min(420, width - 20);
        int left = (width - panel) / 2;
        int side = Math.clamp(Math.min(panel - 32, height - 122), 16, 256);
        int top = (height - side - 54) / 2;
        UiKit.panel(g, left, top, panel, side + 52, UiKit.PANEL, UiKit.EDGE);
        UiKit.panel(g, left + 6, top + 6, panel - 12, side + 6, UiKit.ALT, UiKit.EDGE);
        int ix = (width - side) / 2;
        largeItem(g, item, ix, top + 9, side);
        centered(g, item.getHoverName().getString(), top + side + 18, panel - 18, UiKit.GOLD);
        centered(g, "确认后永久定型，不能重选", top + side + 34, panel - 18, UiKit.RED);
        if (x >= ix && x < ix + side && y >= top + 9 && y < top + 9 + side)
            g.setTooltipForNextFrame(font, item, x, y);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int x, int y, float delta) {
        UiKit.background(g, width, height);
        UiKit.icon(g, "skin", 12, 6);
        UiKit.label(g, font, getTitle().getString(), 34, 10, width - 160, UiKit.GOLD);
        String count = selected < 0 ? "共 " + items.size() + " 款" : "定型预览";
        UiKit.label(g, font, count, width - 56 - font.width(count), 10, 72, UiKit.JADE);
        g.fill(8, 27, width - 8, 28, UiKit.EDGE);
        if (selected >= 0) confirmation(g, x, y);
        else {
            String index = (page + 1) + " / " + pageCount();
            centered(g, index, height - 21, 58, UiKit.JADE);
            if (pageCount() > 1) {
                int span = layout.bottom() - layout.top();
                int thumb = Math.max(5, span / pageCount());
                int y0 = layout.top() + (span - thumb) * page / (pageCount() - 1);
                int x0 = layout.right() + 4;
                g.fill(x0, layout.top(), x0 + 2, layout.bottom(), UiKit.EDGE);
                g.fill(x0, y0, x0 + 2, y0 + thumb, UiKit.JADE);
            }
        }
        super.extractRenderState(g, x, y, delta);
        for (var card : cards)
            if (card.isHovered()) {
                g.setTooltipForNextFrame(font, card.item, x, y);
                break;
            }
    }
}
