package cn.contribution.client;

import cn.contribution.shop.ShopOffer;
import cn.contribution.shop.ShopUiNetwork;
import cn.contribution.ui.ShopSection;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * A snapshot-backed shop: real card widgets, cached filtering, and no database work while drawing.
 */
final class ShopScreen extends Screen {
    private final ShopUiNetwork.Snapshot snapshot;
    private final boolean management;
    private EditBox search, quantity;
    private List<ShopOffer> rows = List.of();
    private final List<ShopCardWidget> cards = new ArrayList<>();
    private long selectedId;
    private int scroll, sort;
    private int grabOffset = -1;
    private StockScrollbar gridBar;
    private String range = "";
    private String term = "", amount = "1";
    private Button purchase;
    private ShopOffer chosenOffer;
    private String message = "";

    private ShopScreen(ShopUiNetwork.Snapshot snapshot) {
        super(Component.literal(snapshot.view().equals("admin") ? "商品管理" : "服务器商店"));
        this.snapshot = snapshot;
        this.management = snapshot.view().equals("admin");
        this.message = snapshot.message();
    }

    static void receive(ShopUiNetwork.Snapshot snapshot) {
        var minecraft = Minecraft.getInstance();
        if (snapshot.view().equals("notice")) {
            if (minecraft.gui.screen() instanceof ShopAdminScreen editor)
                editor.feedback(snapshot.message());
            else if (minecraft.gui.screen() instanceof ShopScreen shop)
                shop.message = snapshot.message();
            return;
        }
        if (snapshot.view().equals("edit") || snapshot.view().equals("create")) {
            minecraft.gui.setScreen(new ShopAdminScreen(snapshot));
            return;
        }
        if (snapshot.view().equals("catalog_refresh")
                && !(minecraft.gui.screen() instanceof ShopScreen)) return;
        ShopScreen next = new ShopScreen(snapshot);
        if ((snapshot.view().equals("catalog_refresh") || snapshot.view().equals("admin"))
                && minecraft.gui.screen() instanceof ShopScreen old
                && old.management == next.management) {
            next.term = old.search.getValue();
            next.amount = old.quantity == null ? "1" : old.quantity.getValue();
            next.selectedId = old.selectedId;
            next.sort = old.sort;
            next.category = old.category;
            next.scroll = old.scroll;
        }
        minecraft.gui.setScreen(next);
    }

    private ShopLayout layout;
    private ShopSection category = ShopSection.ALL;
    private String selectedType = "";
    private List<FormattedCharSequence> description = List.of();
    private int descriptionScroll;

    @Override
    protected void init() {
        int first = layout == null ? -1 : scroll * layout.columns();
        layout = ShopLayout.of(width, height);
        grabOffset = -1;
        if (first >= 0) scroll = first / layout.columns();
        ShopLayout l = layout;
        cards.clear();
        int right = width - 8;
        addRenderableWidget(
                UiKit.button(Component.literal("关闭"), b -> onClose())
                        .bounds(right - 34, 5, 34, 18)
                        .build());
        addRenderableWidget(
                UiKit.button(
                                Component.literal("刷新"),
                                b -> command(management ? "shop admin" : "shop refresh"))
                        .bounds(right - 72, 5, 34, 18)
                        .build());
        if (snapshot.admin() && !management)
            addRenderableWidget(
                    UiKit.button(Component.literal("管理"), b -> command("shop admin"))
                            .bounds(right - 110, 5, 34, 18)
                            .build());

        int controlWidth = Math.min(110, (l.right() - l.left()) / 4);
        int categoryX = l.right() - 2 * controlWidth - 4;
        search =
                addRenderableWidget(
                        new UiKit.Field(
                                font,
                                l.left(),
                                33,
                                categoryX - l.left() - 5,
                                19,
                                Component.literal("搜索商品")));
        search.setMaxLength(64);
        search.setHint(Component.literal("名称、类别、物品或 #编号"));
        search.setValue(term);
        search.setResponder(
                value -> {
                    term = value;
                    scroll = 0;
                    filter();
                });
        addRenderableWidget(
                UiKit.button(
                                Component.literal(category.label(management)),
                                b -> {
                                    category = category.next();
                                    b.setMessage(Component.literal(category.label(management)));
                                    scroll = 0;
                                    filter();
                                })
                        .bounds(categoryX, 33, controlWidth, 19)
                        .build());
        addRenderableWidget(
                UiKit.button(
                                Component.literal(sortLabel()),
                                b -> {
                                    sort = (sort + 1) % 4;
                                    b.setMessage(Component.literal(sortLabel()));
                                    scroll = 0;
                                    filter();
                                })
                        .bounds(l.right() - controlWidth, 33, controlWidth, 19)
                        .build());

        for (int slot = 0; slot < Math.min(l.capacity(), snapshot.offers().size()); slot++) {
            cards.add(
                    addRenderableWidget(
                            new ShopCardWidget(
                                    font,
                                    l.columnX(slot),
                                    l.rowY(slot),
                                    l.cardWidth(),
                                    l.cardHeight(),
                                    offer -> {
                                        selectedId = offer.id();
                                        selectOffer(offer);
                                        syncCards();
                                    })));
        }

        if (!management) {
            quantity =
                    addRenderableWidget(
                            new UiKit.Field(
                                    font,
                                    l.detailLeft() + 29,
                                    l.actionY(),
                                    26,
                                    19,
                                    Component.literal("份数")));
            quantity.setMaxLength(2);
            quantity.setValue(amount);
        }
        purchase =
                addRenderableWidget(
                        UiKit.primary(Component.literal(management ? "编辑商品" : "购买"), b -> act())
                                .bounds(l.detailLeft() + 6, l.actionY(), l.detailWidth() - 12, 19)
                                .build());

        int y = l.bottom() + 6;
        if (management) {
            int side = Math.min(132, (l.right() - l.left() - 6) / 2);
            addRenderableWidget(
                    UiKit.button(Component.literal("返回商店"), b -> command("shop back"))
                            .bounds(l.left(), y, side, 20)
                            .build());
            addRenderableWidget(
                    UiKit.button(Component.literal("新建商品"), b -> command("shop admin create"))
                            .bounds(l.right() - side, y, side, 20)
                            .build());
        } else {
            int half = (l.detailLeft() - l.left() - 10) / 2;
            addRenderableWidget(
                    UiKit.button(Component.literal("还原主手"), b -> command("shop restore"))
                            .bounds(l.left(), y, half, 20)
                            .build());
            addRenderableWidget(
                    UiKit.button(Component.literal("我的展柜"), b -> command("shop showcase"))
                            .bounds(l.left() + half + 4, y, half, 20)
                            .build());
            addRenderableWidget(
                    UiKit.button(Component.literal("领取待发物品"), b -> command("shop claim"))
                            .bounds(l.detailLeft(), y, l.detailWidth(), 20)
                            .build());
        }
        filter();
    }

    private static final java.util.Map<String, ItemStack> STACKS = new java.util.HashMap<>();

    static void clearPreviews() {
        STACKS.clear();
    }

    static ItemStack preview(ShopOffer offer) {
        String spec = offer.itemSpec();
        if (STACKS.size() >= 512 && !STACKS.containsKey(spec)) STACKS.clear();
        return STACKS.computeIfAbsent(spec, ShopScreen::parsePreview);
    }

    static ItemStack parsePreview(String text) {
        var level = Minecraft.getInstance().level;
        if (level == null || text.isBlank()) return ItemStack.EMPTY;
        try {
            return cn.contribution.shop.ItemStackSpec.parse(level.registryAccess(), text);
        } catch (Exception invalid) {
            return ItemStack.EMPTY;
        }
    }

    private String sortLabel() {
        return switch (sort) {
            case 1 -> "名称排序";
            case 2 -> "价格升序";
            case 3 -> "价格降序";
            default -> "默认排序";
        };
    }

    private void filter() {
        String query = term.strip().toLowerCase(Locale.ROOT);
        Comparator<ShopOffer> order =
                switch (sort) {
                    case 1 -> Comparator.comparing(ShopOffer::name);
                    case 2 -> Comparator.comparingInt(ShopOffer::price);
                    case 3 -> Comparator.comparingInt(ShopOffer::price).reversed();
                    default -> Comparator.comparingInt(ShopOffer::sortOrder);
                };
        rows =
                snapshot.offers().stream()
                        .filter(
                                offer ->
                                        category.includes(offer, management)
                                                && ShopSection.matches(offer, query))
                        .sorted(order.thenComparingLong(ShopOffer::id))
                        .toList();
        if (rows.stream().noneMatch(offer -> offer.id() == selectedId))
            selectedId = rows.isEmpty() ? 0 : rows.getFirst().id();
        selectOffer(
                rows.stream().filter(offer -> offer.id() == selectedId).findFirst().orElse(null));
        syncCards();
    }

    private void selectOffer(ShopOffer chosen) {
        chosenOffer = chosen;
        String details = "";
        if (chosen != null) {
            var cosmetic = chosen.cosmetic();
            boolean armor = cosmetic != null && cosmetic.armor();
            details = chosen.description().isBlank() ? "暂无商品描述" : chosen.description();
            if (armor) details = ShopSection.ARMOR_GUIDE + "\n" + chosen.description();
            selectedType =
                    cosmetic == null
                            ? (ShopSection.fun(chosen) ? "趣味实物 · " : "") + chosen.itemId()
                            : cosmetic.category()
                                    + (armor
                                            ? " · 四部位"
                                            : ShopSection.animated(chosen)
                                                    ? " · 动态 · 自备装备"
                                                    : cosmetic.skin() ? " · 自备装备" : " · 仅展示");
            if (management) selectedType = (chosen.listed() ? "已上架" : "已下架") + " · " + selectedType;
        }
        descriptionScroll = 0;
        description =
                chosen == null
                        ? List.of()
                        : font.split(Component.literal(details), layout.detailWidth() - 19);
        purchase.active = chosen != null;
        if (management) return;
        boolean cosmetic = chosen != null && chosen.cosmetic() != null;
        quantity.visible = quantity.active = chosen != null && !cosmetic;
        int left = layout.detailLeft() + (quantity.visible ? 59 : 6);
        purchase.setX(left);
        purchase.setWidth(layout.right() - left - 6);
        String action = cosmetic ? ShopSection.cosmeticAction(chosen) : "购买";
        purchase.setMessage(Component.literal(action));
        purchase.visible = chosen != null;
    }

    private void syncCards() {
        int maximum = layout.maxScroll(rows.size());
        scroll = Math.clamp(scroll, 0, maximum);
        gridBar =
                new StockScrollbar(
                        ShopLayout.TOP, layout.gridBottom(), scroll, maximum, layout.rows());
        int start = scroll * layout.columns();
        range =
                maximum > 0
                        ? (start + 1)
                                + "–"
                                + Math.min(start + layout.capacity(), rows.size())
                                + " / "
                                + rows.size()
                        : rows.size() + " 件";
        for (int slot = 0; slot < cards.size(); slot++) {
            int index = start + slot;
            cards.get(slot).bind(index < rows.size() ? rows.get(index) : null, selectedId);
        }
    }

    private void act() {
        ShopOffer chosen = chosenOffer;
        if (chosen == null) return;
        if (management) {
            command("shop admin edit " + chosen.id());
            return;
        }
        if (chosen.cosmetic() != null) {
            command(ShopSection.cosmeticCommand(chosen));
            return;
        }
        try {
            int count = Integer.parseInt(quantity.getValue());
            if (count >= 1 && count <= 64)
                command("shop buy " + chosen.id() + " " + count + " " + chosen.revision());
            else message = "份数需要填写 1—64";
        } catch (NumberFormatException invalid) {
            message = "份数需要填写 1—64";
        }
    }

    cn.contribution.ui.UiPage observedPage() {
        return management
                ? cn.contribution.ui.UiPage.SHOP_ADMIN
                : cn.contribution.ui.UiPage.CATALOG;
    }

    static void command(String value) {
        var connection = Minecraft.getInstance().getConnection();
        if (connection != null) {
            if (!value.equals("shop showcase")) ClientUiMonitor.request();
            connection.sendCommand(value);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        super.onClose();
        if (management) command("shop back");
    }

    @Override
    public void resize(int width, int height) {
        if (search != null) term = search.getValue();
        if (quantity != null) amount = quantity.getValue();
        super.resize(width, height);
    }

    @Override
    public boolean keyPressed(KeyEvent key) {
        if (!search.isFocused() && (quantity == null || !quantity.isFocused())) {
            int target =
                    switch (key.key()) {
                        case InputConstants.KEY_PAGEUP -> scroll - layout.rows();
                        case InputConstants.KEY_PAGEDOWN -> scroll + layout.rows();
                        case InputConstants.KEY_HOME -> 0;
                        case InputConstants.KEY_END -> layout.maxScroll(rows.size());
                        default -> Integer.MIN_VALUE;
                    };
            if (target != Integer.MIN_VALUE) {
                scroll = target;
                syncCards();
                return true;
            }
        }
        return super.keyPressed(key);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == 0
                && gridBar.scrollable()
                && event.x() >= layout.gridRight()
                && event.x() < layout.detailLeft()
                && event.y() >= gridBar.top()
                && event.y() < gridBar.bottom()) {
            int offset = (int) event.y() - gridBar.thumbTop();
            grabOffset =
                    offset >= 0 && offset < gridBar.thumbHeight()
                            ? offset
                            : gridBar.thumbHeight() / 2;
            moveGrid(event.y());
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    private void moveGrid(double y) {
        int target = gridBar.valueAt(y, grabOffset);
        if (target != scroll) {
            scroll = target;
            syncCards();
        }
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (grabOffset < 0) return super.mouseDragged(event, dx, dy);
        moveGrid(event.y());
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (grabOffset < 0) return super.mouseReleased(event);
        grabOffset = -1;
        return true;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        ShopLayout l = layout;
        if (vertical != 0 && y >= ShopLayout.TOP && y < l.bottom()) {
            if (x >= l.left() && x < l.detailLeft()) {
                scroll -= (int) Math.signum(vertical);
                syncCards();
                return true;
            }
            if (x >= l.detailLeft() && x < l.right() && description.size() > l.descriptionRows()) {
                descriptionScroll =
                        Math.clamp(
                                descriptionScroll - (int) Math.signum(vertical),
                                0,
                                description.size() - l.descriptionRows());
                return true;
            }
        }
        return super.mouseScrolled(x, y, horizontal, vertical);
    }

    private static void track(
            GuiGraphicsExtractor g,
            int x,
            int top,
            int height,
            int total,
            int visible,
            int scroll) {
        if (total <= visible || visible <= 0) return;
        int thumb = Math.max(4, height * visible / total);
        int offset = (height - thumb) * scroll / (total - visible);
        g.fill(x, top, x + 2, top + height, UiKit.EDGE);
        g.fill(x, top + offset, x + 2, top + offset + thumb, UiKit.JADE);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int x, int y, float delta) {
        ShopLayout l = layout;
        UiKit.background(g, width, height);
        UiKit.icon(g, management ? "admin" : "shop", 12, 6);
        UiKit.label(g, font, getTitle().getString(), 34, 10, 74, UiKit.GOLD);
        int end = width - (snapshot.admin() && !management ? 126 : 88);
        String summary = management ? "共 " + rows.size() + " 件" : "余额 " + snapshot.balance();
        UiKit.label(
                g,
                font,
                summary,
                Math.max(110, end - font.width(summary)),
                10,
                end - 110,
                UiKit.JADE);
        g.fill(8, 27, width - 8, 28, UiKit.EDGE);
        if (rows.isEmpty()) {
            UiKit.panel(
                    g,
                    l.left(),
                    ShopLayout.TOP,
                    l.gridRight() - l.left(),
                    l.gridBottom() - ShopLayout.TOP,
                    UiKit.PANEL,
                    UiKit.EDGE);
            UiKit.label(
                    g,
                    font,
                    "没有符合条件的商品",
                    l.left() + 9,
                    ShopLayout.TOP + 12,
                    l.gridRight() - l.left() - 18,
                    UiKit.TEXT);
            UiKit.label(
                    g,
                    font,
                    "试试更换分类或清空搜索",
                    l.left() + 9,
                    ShopLayout.TOP + 27,
                    l.gridRight() - l.left() - 18,
                    UiKit.MUTED);
        }
        if (gridBar.scrollable()) {
            int left = l.gridRight() + 3;
            g.fill(left, gridBar.top(), left + 3, gridBar.bottom(), UiKit.EDGE);
            g.fill(
                    left,
                    gridBar.thumbTop(),
                    left + 3,
                    gridBar.thumbTop() + gridBar.thumbHeight(),
                    grabOffset < 0 ? UiKit.JADE : UiKit.GOLD);
        }
        drawDetail(g, x, y);
        String info = message;
        if (info.isBlank()) {
            String note =
                    management
                            ? "选择商品后编辑"
                            : chosenOffer == null
                                    ? ""
                                    : chosenOffer.cosmetic() == null
                                            ? "背包放不下会掉落"
                                            : chosenOffer.cosmetic().skin() ? "需配套资源包" : "展柜不发放实物";
            info = range + "  ·  " + note;
        }
        int noteWidth = l.detailLeft() - l.left() - 8;
        UiKit.label(
                g,
                font,
                info,
                l.left(),
                l.bottom() - 11,
                noteWidth,
                message.isBlank() ? UiKit.MUTED : UiKit.GOLD);
        if (x >= l.left()
                && x < l.gridRight()
                && y >= l.bottom() - 15
                && y < l.bottom()
                && font.width(info) > noteWidth)
            g.setTooltipForNextFrame(font, Component.literal(info), x, y);
        super.extractRenderState(g, x, y, delta);
    }

    private void drawDetail(GuiGraphicsExtractor g, int x, int y) {
        ShopLayout l = layout;
        int top = ShopLayout.TOP, left = l.detailLeft() + 7, space = l.detailWidth() - 14;
        UiKit.panel(
                g, l.detailLeft(), top, l.detailWidth(), l.bottom() - top, UiKit.PANEL, UiKit.EDGE);
        ShopOffer offer = chosenOffer;
        if (offer == null) {
            UiKit.label(g, font, "商品预览", left, top + 10, space, UiKit.MUTED);
            return;
        }
        int side = l.previewHeight() - 6;
        int ix = left + (space - side) / 2;
        UiKit.panel(g, left, top + 5, space, l.previewHeight(), UiKit.ALT, UiKit.EDGE);
        var item = preview(offer);
        if (!item.isEmpty()) {
            WeaponSkinScreen.largeItem(g, item, ix, top + 8, side);
            if (x >= ix && x < ix + side && y >= top + 8 && y < top + 8 + side)
                g.setTooltipForNextFrame(font, item, x, y);
        }
        int title = l.titleY();
        UiKit.label(g, font, offer.name(), left, title, space, UiKit.GOLD);
        String status =
                offer.owned()
                        ? (offer.equipped() ? "展示中" : "已拥有")
                        : offer.price()
                                + " 点"
                                + (offer.cosmetic() == null
                                        ? " / " + offer.itemCount() + " 个"
                                        : "");
        UiKit.label(g, font, status, left, title + 13, space, UiKit.JADE);
        int spare = space - font.width(status) - 4;
        if (spare > 12) {
            String id = "#" + offer.id();
            UiKit.label(
                    g,
                    font,
                    id,
                    left + space - Math.min(spare, font.width(id)),
                    title + 13,
                    spare,
                    UiKit.MUTED);
        }
        String category = selectedType;
        UiKit.label(
                g,
                font,
                category,
                left,
                title + 25,
                space,
                management && !offer.listed() ? UiKit.RED : UiKit.MUTED);
        if (x >= left && x < left + space && y >= title && y < title + 35) {
            g.setTooltipForNextFrame(
                    font,
                    Component.literal(
                            "#"
                                    + offer.id()
                                    + " "
                                    + offer.name()
                                    + "\n"
                                    + status
                                    + " · "
                                    + category),
                    x,
                    y);
        }
        for (int i = 0;
                i < l.descriptionRows() && i + descriptionScroll < description.size();
                i++) {
            g.text(
                    font,
                    description.get(i + descriptionScroll),
                    left,
                    l.descriptionY() + i * 11,
                    UiKit.TEXT,
                    false);
        }
        track(
                g,
                l.right() - 6,
                l.descriptionY(),
                l.descriptionRows() * 11,
                description.size(),
                l.descriptionRows(),
                descriptionScroll);
        if (!management && quantity.visible)
            UiKit.label(g, font, "份数", l.detailLeft() + 6, l.actionY() + 5, 22, UiKit.MUTED);
    }
}
