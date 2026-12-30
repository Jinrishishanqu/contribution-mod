package cn.contribution.client;

import cn.contribution.shop.ShopOffer;
import cn.contribution.shop.ShopReview;
import cn.contribution.shop.ShopUiNetwork;
import cn.contribution.text.DisplayText;
import cn.contribution.ui.ShopSection;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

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
    private boolean fromHome;
    private Browse catalog;

    // Keep navigation only. Re-entering the shop always binds price, ownership and
    // stock to the fresh server snapshot, never to an old offer or editor.
    private record Browse(
            String term, ShopSection category, int sort, int scroll, long selectedId) {}

    private Browse browse() {
        return new Browse(term, category, sort, scroll, selectedId);
    }

    private void restore(Browse state) {
        if (state == null) return;
        term = state.term;
        category = state.category;
        sort = state.sort;
        scroll = state.scroll;
        selectedId = state.selectedId;
    }

    private EditBox search, quantity;
    private List<ShopOffer> rows = List.of();
    private final List<ShopCardWidget> cards = new ArrayList<>();
    private long selectedId;
    private int scroll, sort;
    private int grabOffset = -1;
    private StockScrollbar gridBar;
    private String range = "";
    private String term = "", amount = "1";
    private Button purchase, tryOn, previousPage, nextPage, refresh, confirm;
    private ShopOffer chosenOffer;
    private String message = "";
    private ShopQuote quote;
    private String price = "";

    private enum Mode {
        CATALOG,
        SECTIONS,
        SORT,
        RESTORE,
        REVIEW
    }

    private Mode mode = Mode.CATALOG;
    private static final String[] SORTS = {"推荐顺序", "按名称", "价格从低到高", "价格从高到低"};
    private Button reset;
    private long submittingUntil;
    private long confirmAfter;
    private long refreshUntil;
    private ShopReview reviewed;
    private java.util.UUID pendingOrder;
    private boolean detached;
    private final Object session = new Object();

    private record ReviewRequest(Object session, long id, int quantity, long until) {}

    private static ReviewRequest latestReview;

    private ShopScreen(ShopUiNetwork.Snapshot snapshot) {
        super(Component.literal(snapshot.view().equals("admin") ? "商品管理" : "系统商店"));
        this.snapshot = snapshot;
        this.management = snapshot.view().equals("admin");
        this.message = snapshot.message();
    }

    static void receive(ShopUiNetwork.Snapshot snapshot) {
        var minecraft = Minecraft.getInstance();
        if (snapshot.view().equals("review")) {
            ShopReview review = snapshot.review();
            if (review == null || review.offer() == null) return;
            // A direct /shop review may open its own screen. A late reply to a closed catalog
            // should never take focus back from the player or their next screen.
            var origin = latestReview;
            latestReview = null;
            if (origin != null
                    && origin.id == review.offer().id()
                    && origin.quantity == review.quantity()
                    && System.nanoTime() < origin.until
                    && (!(minecraft.gui.screen() instanceof ShopScreen current)
                            || current.session != origin.session)) return;
            if (minecraft.gui.screen() instanceof ShopScreen shop && !shop.management) {
                if (shop.pendingOrder != null || shop.mode != Mode.CATALOG) return;
                shop.submittingUntil = 0;
                if (shop.selectedId != review.offer().id()
                        || shop.quote == null
                        || shop.quote.quantity() != review.quantity()) {
                    shop.message = "商品或份数已改变，请重新核对";
                    shop.updateQuote();
                    return;
                }
                shop.reviewed = review;
                shop.confirmAfter = System.nanoTime() + UiKit.CONFIRM_DELAY_NANOS;
                shop.message = "";
                shop.mode(Mode.REVIEW);
            } else {
                ShopScreen shop =
                        new ShopScreen(
                                new ShopUiNetwork.Snapshot(
                                        "catalog",
                                        review.balance(),
                                        List.of(review.offer()),
                                        snapshot.admin(),
                                        null,
                                        ""));
                shop.reviewed = review;
                shop.confirmAfter = System.nanoTime() + UiKit.CONFIRM_DELAY_NANOS;
                shop.detached = true;
                shop.mode = Mode.REVIEW;
                shop.amount = Integer.toString(review.quantity());
                minecraft.gui.setScreen(shop);
            }
            return;
        }
        if (snapshot.view().equals("notice") || snapshot.view().equals("rejected")) {
            if (minecraft.gui.screen() instanceof ShopAdminScreen editor)
                editor.feedback(snapshot.message());
            else if (minecraft.gui.screen() instanceof ShopScreen shop) {
                shop.submittingUntil = 0;
                if (snapshot.rejectedOrder() != null
                        && snapshot.rejectedOrder().equals(shop.pendingOrder))
                    shop.pendingOrder = null;
                shop.message = snapshot.message();
                if (shop.mode == Mode.CATALOG) shop.updateQuote();
            }
            return;
        }
        if (snapshot.view().equals("edit") || snapshot.view().equals("create")) {
            minecraft.gui.setScreen(
                    new ShopAdminScreen(
                            snapshot,
                            minecraft.gui.screen() instanceof ShopScreen shop && shop.management
                                    ? shop
                                    : minecraft.gui.screen() instanceof ShopAdminScreen editor
                                            ? editor.parent()
                                            : null));
            return;
        }
        if (snapshot.view().equals("catalog_refresh")
                && !(minecraft.gui.screen() instanceof ShopScreen)) return;
        ShopScreen next = new ShopScreen(snapshot);
        Screen origin = minecraft.gui.screen();
        ShopScreen previous =
                origin instanceof ShopScreen shop
                        ? shop
                        : origin instanceof ShopAdminScreen editor ? editor.parent() : null;
        next.fromHome =
                origin instanceof ContributionScreen || previous != null && previous.fromHome;
        if (previous != null) {
            if (previous.management == next.management) {
                next.restore(previous.browse());
                next.catalog = previous.catalog;
                if (previous.quantity != null) next.amount = previous.quantity.getValue();
            } else if (next.management) next.catalog = previous.browse();
            else next.restore(previous.catalog);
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
        if (quantity != null) amount = quantity.getValue();
        if (mode != Mode.CATALOG) {
            initChoice();
            return;
        }
        int first = layout == null ? -1 : scroll * layout.columns();
        layout = ShopLayout.of(width, height);
        grabOffset = -1;
        if (first >= 0) scroll = first / layout.columns();
        ShopLayout l = layout;
        cards.clear();
        int right = width - 8;
        addRenderableWidget(UiKit.closeButton(right, () -> minecraft.gui.setScreen(null)));
        addRenderableWidget(UiKit.homeButton(right));
        if (management || fromHome)
            addRenderableWidget(
                    UiKit.button(Component.literal("返回"), b -> onClose())
                            .tooltip(
                                    Tooltip.create(
                                            Component.literal(management ? "返回商店" : "回到贡献值首页")))
                            .bounds(right - 110, 4, 34, 18)
                            .build());
        if (!management && snapshot.admin())
            addRenderableWidget(
                    UiKit.button(Component.literal("管理"), b -> command("shop admin"))
                            .bounds(right - 148, 4, 34, 18)
                            .build());

        int sortWidth = Math.clamp((l.right() - l.left()) / 4, 74, 106);
        int categoryWidth = l.sidebar() ? 0 : 72;
        int searchRight = l.right() - sortWidth - categoryWidth - 28;
        search =
                addRenderableWidget(
                        new UiKit.Field(
                                font,
                                l.left(),
                                33,
                                searchRight - l.left() - 4,
                                19,
                                Component.literal("搜索商品")));
        search.setMaxLength(64);
        search.setHint(
                Component.literal(
                        search.getWidth() < 150 ? "搜索商品或 #编号" : "搜索名称、类别或 #编号  ·  Ctrl+F"));
        search.setValue(term);
        reset =
                addRenderableWidget(
                        UiKit.button(Component.literal("×"), b -> resetFilters())
                                .tooltip(Tooltip.create(Component.literal("清空搜索，恢复全部分类与默认排序")))
                                .bounds(searchRight, 33, 20, 19)
                                .build());
        search.setResponder(
                value -> {
                    term = value;
                    scroll = 0;
                    message = "";
                    filter();
                });
        if (l.sidebar()) {
            for (var section : ShopSection.values()) {
                addRenderableWidget(
                        new ShopTab(
                                l.left(),
                                ShopLayout.TOP + section.ordinal() * l.categoryStride(),
                                80,
                                l.categoryStride(),
                                section.label(management),
                                ShopTab.categoryIcon(section, management),
                                false,
                                () -> category == section,
                                b -> selectCategory(section)));
            }
        } else {
            addRenderableWidget(
                    UiKit.button(
                                    Component.literal(category.label(management) + " ▾"),
                                    b -> mode(Mode.SECTIONS))
                            .tooltip(Tooltip.create(Component.literal("选择分类")))
                            .bounds(searchRight + 24, 33, categoryWidth - 4, 19)
                            .build());
        }
        addRenderableWidget(
                UiKit.button(Component.literal(SORTS[sort] + " ▾"), b -> mode(Mode.SORT))
                        .tooltip(Tooltip.create(Component.literal("选择排序方式")))
                        .bounds(l.right() - sortWidth, 33, sortWidth, 19)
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
                                        message = "";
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
                                    23,
                                    19,
                                    Component.literal("份数")));
            quantity.setMaxLength(2);
            quantity.setValue(amount);
            quantity.setResponder(
                    text -> {
                        amount = text;
                        message = "";
                        updateQuote();
                    });
            tryOn =
                    addRenderableWidget(
                            UiKit.button(Component.literal("试穿"), b -> dressingRoom())
                                    .bounds(l.detailLeft() + 6, l.actionY(), 40, 19)
                                    .build());
        }
        purchase =
                addRenderableWidget(
                        UiKit.primary(Component.literal(management ? "编辑商品" : "购买"), b -> act())
                                .bounds(l.actionX(), l.actionY(), l.actionWidth(), 19)
                                .build());

        var footer = l.footer();
        int y = footer.y();
        refresh =
                addRenderableWidget(
                        UiKit.button(Component.literal("刷新"), b -> refreshCatalog())
                                .bounds(footer.left(), y, footer.width(), 20)
                                .build());
        previousPage =
                addRenderableWidget(
                        UiKit.button(Component.literal("上一页"), b -> turn(-1))
                                .bounds(footer.previousX(), y, footer.width(), 20)
                                .build());
        nextPage =
                addRenderableWidget(
                        UiKit.button(Component.literal("下一页"), b -> turn(1))
                                .bounds(footer.nextX(), y, footer.width(), 20)
                                .build());
        if (management) {
            int side = Math.min(132, footer.available());
            addRenderableWidget(
                    UiKit.primary(Component.literal("新建商品"), b -> command("shop admin create"))
                            .bounds(footer.start(), y, side, 20)
                            .build());
        } else {
            // Keep browsing destinations distinct from the actions on your own items.
            int gap = footer.available() >= 480 ? 16 : 6;
            int stride = (footer.available() - gap) / 6;
            String[] labels =
                    stride < 51
                            ? new String[] {"拍卖", "抽奖", "称号", "展柜", "还原", "领取"}
                            : new String[] {"三日拍卖", "商店抽奖", "我的称号", "我的展柜", "还原外观", "领取待发"};
            String[] commands = {
                "shop auction", "shop lottery", "honor", "shop showcase", null, "shop claim"
            };
            String[] tips = {
                "查看竞拍与退款", "查看奖池与概率", "佩戴或解除称号", "查看个人展柜", "选择还原主手、头部、鞘翅或全部穿戴外观", "领取已付款的待发物品"
            };
            var symbols =
                    List.of(
                            Items.ANVIL,
                            Items.ENDER_EYE,
                            Items.NAME_TAG,
                            Items.PAINTING,
                            Items.GRINDSTONE,
                            Items.BUNDLE);
            for (int i = 0; i < labels.length; i++) {
                String target = commands[i];
                int x = footer.start() + stride * i + (i >= 4 ? gap : 0);
                var tab =
                        addRenderableWidget(
                                new ShopTab(
                                        x,
                                        y,
                                        stride - 1,
                                        20,
                                        labels[i],
                                        stride >= 72 ? symbols.get(i) : null,
                                        true,
                                        () -> false,
                                        b -> {
                                            if (target == null) mode(Mode.RESTORE);
                                            else command(target);
                                        }));
                tab.setTooltip(Tooltip.create(Component.literal(tips[i])));
            }
        }
        filter();
    }

    private void refreshCatalog() {
        if (!refresh.active) return;
        refreshUntil = System.nanoTime() + 5_000_000_000L;
        message = "正在刷新商品…";
        updateQuote();
        command(management ? "shop admin" : "shop refresh");
    }

    private void syncRefresh() {
        refresh.active = refreshUntil == 0 && submittingUntil == 0;
    }

    private void turn(int direction) {
        scroll = layout.pageScroll(scroll, rows.size(), direction);
        syncCards();
    }

    private static final PreviewCache<ItemStack> STACKS = new PreviewCache<>(512);

    static void clearPreviews() {
        STACKS.clear();
        latestReview = null;
    }

    static ItemStack preview(ShopOffer offer) {
        String spec = offer.itemSpec();
        return STACKS.get(spec, ShopScreen::parsePreview);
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

    private void resetFilters() {
        term = "";
        category = ShopSection.ALL;
        sort = scroll = 0;
        message = "";
        rebuildWidgets();
    }

    private void mode(Mode next) {
        mode = next;
        rebuildWidgets();
    }

    private void selectCategory(ShopSection section) {
        category = section;
        scroll = 0;
        message = "";
        if (mode == Mode.CATALOG) filter();
        else mode(Mode.CATALOG);
    }

    private void filter() {
        reset.active = !term.isEmpty() || sort != 0 || category != ShopSection.ALL;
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
                                                && (ShopSection.matches(offer, query)
                                                        || DisplayText.label(offer.name())
                                                                .getString()
                                                                .toLowerCase(java.util.Locale.ROOT)
                                                                .contains(query)))
                        .sorted(order.thenComparingLong(ShopOffer::id))
                        .toList();
        ShopOffer current =
                rows.stream().filter(offer -> offer.id() == selectedId).findFirst().orElse(null);
        if (current == null) {
            current = rows.isEmpty() ? null : rows.getFirst();
            selectedId = current == null ? 0 : current.id();
        }
        selectOffer(current);
        syncCards();
    }

    private void selectOffer(ShopOffer chosen) {
        chosenOffer = chosen;
        String details = "";
        if (chosen != null) {
            selectedId = chosen.id();
            var cosmetic = chosen.cosmetic();
            boolean armor = cosmetic != null && cosmetic.armor();
            details = chosen.description().isBlank() ? "暂无商品描述" : chosen.description();
            if (cosmetic != null && cosmetic.wings())
                details = ShopSection.WING_GUIDE + "\n" + chosen.description();
            if (cosmetic != null && cosmetic.hat())
                details = ShopSection.HAT_GUIDE + "\n" + chosen.description();
            if (armor) details = ShopSection.ARMOR_GUIDE + "\n" + chosen.description();
            if (cosmetic != null && cosmetic.skin()) details += "\n" + ShopSection.SKIN_OWNERSHIP;
            selectedType =
                    cosmetic == null
                            ? "每份 " + chosen.itemCount() + " 个 · " + chosen.price() + " 点"
                            : cosmetic.category()
                                    + (armor
                                            ? " · 四部位"
                                            : ShopSection.animated(chosen)
                                                    ? " · 动态 · 自备装备"
                                                    : cosmetic.skin() ? " · 自备装备" : " · 仅展示");
            if (management && cosmetic == null) selectedType = chosen.itemId();
            if (management) selectedType = (chosen.listed() ? "已上架" : "已下架") + " · " + selectedType;
        }
        descriptionScroll = 0;
        description =
                chosen == null
                        ? List.of()
                        : font.split(DisplayText.of(details), layout.detailWidth() - 19);
        purchase.active = chosen != null && refreshUntil == 0;
        if (management) return;
        boolean cosmetic = chosen != null && chosen.cosmetic() != null;
        quantity.visible = quantity.active = chosen != null && !cosmetic;
        tryOn.visible = tryOn.active = cosmetic && chosen.cosmetic().skin();
        int tryWidth = layout.actionX() - layout.detailLeft() - 10;
        tryOn.setWidth(tryWidth);
        tryOn.setMessage(Component.literal(tryWidth >= 56 ? "3D 试穿" : "试穿"));
        purchase.visible = chosen != null;
        updateQuote();
    }

    private void syncCards() {
        int maximum = layout.maxScroll(rows.size());
        scroll = Math.clamp(scroll, 0, maximum);
        previousPage.active = scroll > 0;
        nextPage.active = scroll < maximum;
        syncRefresh();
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

    private void dressingRoom() {
        dressingRoom(null);
    }

    private void dressingRoom(MouseButtonEvent press) {
        var chosen = chosenOffer;
        if (chosen == null
                || chosen.cosmetic() == null
                || !chosen.cosmetic().skin()
                || minecraft.player == null) return;
        var screen = new SkinPreviewScreen(this, chosen);
        minecraft.gui.setScreen(screen);
        if (press != null && minecraft.gui.screen() == screen) screen.beginDrag(press);
    }

    private void act() {
        ShopOffer chosen = chosenOffer;
        if (chosen == null || refreshUntil != 0 || submittingUntil != 0) return;
        if (management) {
            command("shop admin edit " + chosen.id());
            return;
        }
        if (pendingOrder != null) {
            submittingUntil = System.nanoTime() + 5_000_000_000L;
            message = "正在查询上笔订单…";
            updateQuote();
            command("shop order " + pendingOrder);
            return;
        }
        if (chosen.owned() && chosen.cosmetic() != null) {
            command(ShopSection.cosmeticCommand(chosen));
            return;
        }
        if (quote != null && quote.valid() && submittingUntil == 0) {
            submittingUntil = System.nanoTime() + 5_000_000_000L;
            latestReview =
                    new ReviewRequest(
                            session,
                            chosen.id(),
                            quote.quantity(),
                            System.nanoTime() + 15_000_000_000L);
            message = "正在核对商品与余额…";
            updateQuote();
            command(
                    "shop review "
                            + chosen.id()
                            + " "
                            + quote.quantity()
                            + " "
                            + chosen.revision());
        }
    }

    private void updateQuote() {
        syncRefresh();
        if (management) {
            purchase.active = chosenOffer != null && refreshUntil == 0;
            return;
        }
        if (chosenOffer == null) return;
        boolean owned = chosenOffer.owned() && chosenOffer.cosmetic() != null;
        quote = ShopQuote.estimate(chosenOffer, snapshot.balance(), amount);
        String action =
                chosenOffer.cosmetic() != null ? ShopSection.cosmeticAction(chosenOffer) : "核对订单";
        boolean pending = submittingUntil != 0;
        purchase.active =
                !pending && refreshUntil == 0 && (pendingOrder != null || owned || quote.valid());
        purchase.setMessage(
                Component.literal(
                        pending
                                ? pendingOrder == null ? "核对中" : "已提交"
                                : pendingOrder != null
                                        ? "查询订单"
                                        : owned || quote.valid() ? action : "暂不可购"));
        purchase.setTooltip(
                Tooltip.create(
                        Component.literal(
                                pendingOrder != null
                                        ? "查询上笔订单，确认结果后刷新商店"
                                        : owned
                                                ? action
                                                : quote.valid()
                                                        ? "核对商品、金额和剩余余额后再确认"
                                                        : quote.error())));
        price =
                owned
                        ? (chosenOffer.equipped() ? "展示中" : "已拥有")
                        : !quote.valid()
                                ? quote.error()
                                : chosenOffer.cosmetic() == null
                                        ? "合计 " + quote.total() + " 点"
                                        : chosenOffer.price() + " 点";
    }

    @Override
    public void tick() {
        if (mode == Mode.REVIEW && reviewed.valid() && System.nanoTime() >= confirmAfter)
            confirm.active = true;
        if (refreshUntil != 0 && System.nanoTime() >= refreshUntil) {
            refreshUntil = 0;
            message = "刷新尚未返回，可重试";
            if (mode == Mode.CATALOG) updateQuote();
        }
        if (submittingUntil != 0 && System.nanoTime() >= submittingUntil) {
            submittingUntil = 0;
            message = pendingOrder == null ? "核对尚未返回，可重试" : "结果待确认，请先查询上笔订单";
            if (mode == Mode.CATALOG) updateQuote();
        }
    }

    private int choiceWidth() {
        return Math.min(336, width - 24);
    }

    private int choiceHeight() {
        return switch (mode) {
            case REVIEW -> 174;
            case SECTIONS -> 166;
            case RESTORE -> 164;
            default -> 116;
        };
    }

    // Only the foreground controls participate in mouse and keyboard navigation.
    private void initChoice() {
        int w = choiceWidth(),
                h = choiceHeight(),
                left = (width - w) / 2 + 12,
                top = (height - h) / 2;
        int col = (w - 30) / 2;
        addRenderableWidget(
                UiKit.button(
                                Component.literal(mode == Mode.REVIEW ? "取消" : "返回目录"),
                                b -> cancelChoice())
                        .bounds(left, top + h - 31, mode == Mode.REVIEW ? col : w - 24, 20)
                        .build());
        if (mode == Mode.REVIEW) {
            confirm =
                    addRenderableWidget(
                            UiKit.primary(Component.literal("确认购买"), b -> confirmPurchase())
                                    .bounds(left + col + 6, top + h - 31, col, 20)
                                    .build());
            // On short screens the initiating button can be directly under confirmation.
            confirm.active = reviewed.valid() && System.nanoTime() >= confirmAfter;
            return;
        }
        if (mode == Mode.RESTORE) {
            int y = top + 29;
            for (var target : ShopSection.Restore.values()) {
                addRenderableWidget(
                        UiKit.button(
                                        Component.literal(target.label),
                                        b -> {
                                            mode(Mode.CATALOG);
                                            command(target.command);
                                        })
                                .bounds(left, y, w - 24, 20)
                                .build());
                y += 24;
            }
            return;
        }
        boolean categories = mode == Mode.SECTIONS;
        ShopSection[] sections = ShopSection.values();
        for (int i = 0; i < (categories ? sections.length : SORTS.length); i++) {
            int index = i;
            ShopSection section = sections[i];
            addRenderableWidget(
                    new ShopTab(
                            left + (i % 2) * (col + 6),
                            top + 30 + (i / 2) * 25,
                            col,
                            22,
                            categories ? section.label(management) : SORTS[i],
                            categories ? ShopTab.categoryIcon(section, management) : null,
                            false,
                            () -> categories ? section == category : index == sort,
                            b -> {
                                if (categories) selectCategory(section);
                                else {
                                    sort = index;
                                    scroll = 0;
                                    mode(Mode.CATALOG);
                                }
                            }));
        }
    }

    private void cancelChoice() {
        if (mode == Mode.REVIEW && detached) {
            command("shop back");
            return;
        }
        mode(Mode.CATALOG);
    }

    private void confirmPurchase() {
        if (mode != Mode.REVIEW
                || reviewed == null
                || !reviewed.valid()
                || pendingOrder != null
                || System.nanoTime() < confirmAfter) return;
        pendingOrder = reviewed.order();
        submittingUntil = System.nanoTime() + 5_000_000_000L;
        message = "订单已提交，请等待服务器确认";
        mode(Mode.CATALOG);
        command("shop confirm " + pendingOrder);
    }

    private void drawChoice(GuiGraphicsExtractor g, int x, int y) {
        int w = choiceWidth(),
                h = choiceHeight(),
                left = (width - w) / 2 + 12,
                top = (height - h) / 2;
        UiKit.panel(g, left - 12, top, w, h, UiKit.PANEL, UiKit.EDGE);
        String title =
                switch (mode) {
                    case SECTIONS -> "选择分类";
                    case SORT -> "排序方式";
                    case RESTORE -> "选择要还原的外观";
                    default -> reviewed.changed() ? "商品已更新，请按新内容重新核对" : "核对订单";
                };
        UiKit.label(g, font, title, left, top + 11, w - 24, UiKit.GOLD);
        if (mode != Mode.REVIEW) return;
        var chosenOffer = reviewed.offer();
        var quote = reviewed;
        var item = preview(chosenOffer);
        if (!item.isEmpty()) UiKit.largeItem(g, item, left, top + 29, 42);
        int content = left + 52, space = w - 76;
        String name = DisplayText.label(chosenOffer.name()).getString() + "  #" + chosenOffer.id();
        UiKit.label(g, font, name, content, top + 33, space, UiKit.TEXT);
        if (x >= left && x < left + w - 24 && y >= top + 29 && y < top + 71)
            g.setTooltipForNextFrame(font, Component.literal(name), x, y);
        var cosmetic = chosenOffer.cosmetic();
        String detail =
                cosmetic == null
                        ? chosenOffer.price()
                                + " 点 × "
                                + quote.quantity()
                                + " 份，共 "
                                + quote.items()
                                + " 个"
                        : cosmetic.wings()
                                ? "永久解锁 · 鞘翅外观"
                                : cosmetic.hat()
                                        ? "永久解锁 · 单件头饰"
                                        : cosmetic.armor()
                                                ? "永久解锁 · 整套四部位"
                                                : cosmetic.skin()
                                                        ? "永久解锁 · 武器或工具外观"
                                                        : "永久解锁 · 展柜小物";
        UiKit.label(g, font, detail, content, top + 54, space, UiKit.MUTED);
        g.fill(left, top + 78, left + w - 24, top + 79, UiKit.EDGE);
        UiKit.label(g, font, "支付 " + quote.total() + " 点", left, top + 88, w - 24, UiKit.GOLD);
        UiKit.label(
                g,
                font,
                "余额 " + quote.balance() + "  →  " + quote.remaining() + " 点",
                left,
                top + 103,
                w - 24,
                UiKit.TEXT);
        String note =
                cosmetic == null
                        ? "背包放不下的部分保留待领，可用 /shop claim 领取。"
                        : cosmetic.wings()
                                ? "穿上鞘翅或普通添翼胸甲后，在商店换装。"
                                : cosmetic.hat()
                                        ? "戴好头盔或海龟壳后，在商店更换头部外观。"
                                        : cosmetic.armor()
                                                ? "穿好盔甲后，在商店一次更换所有兼容部位的外观。"
                                                : cosmetic.skin()
                                                        ? "购买后请自备装备，在商店应用到主手。"
                                                        : "购买后可在展柜展示，不发放实物。";
        UiKit.label(
                g,
                font,
                quote.valid() ? note : quote.error(),
                left,
                top + 121,
                w - 24,
                quote.valid() ? UiKit.MUTED : UiKit.RED);
    }

    cn.contribution.ui.UiPage observedPage() {
        if (mode == Mode.REVIEW) return cn.contribution.ui.UiPage.PREVIEW;
        return management
                ? cn.contribution.ui.UiPage.SHOP_ADMIN
                : cn.contribution.ui.UiPage.CATALOG;
    }

    static void command(String value) {
        var connection = Minecraft.getInstance().getConnection();
        if (connection != null) {
            if (!java.util.Set.of("shop showcase", "shop auction", "shop lottery", "honor")
                    .contains(value)) ClientUiMonitor.request();
            connection.sendCommand(value);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        if (mode != Mode.CATALOG) cancelChoice();
        else if (management) command("shop back");
        else if (fromHome) UiKit.openHome();
        else super.onClose();
    }

    @Override
    public void resize(int width, int height) {
        if (search != null) term = search.getValue();
        if (quantity != null) amount = quantity.getValue();
        super.resize(width, height);
    }

    @Override
    public boolean keyPressed(KeyEvent key) {
        if (mode != Mode.CATALOG) return super.keyPressed(key);
        if (key.hasControlDownWithQuirk() && key.key() == InputConstants.KEY_F) {
            setFocused(search);
            search.moveCursorToEnd(false);
            search.setHighlightPos(0);
            return true;
        }
        if (!search.isFocused() && (quantity == null || !quantity.isFocused())) {
            int target =
                    switch (key.key()) {
                        case InputConstants.KEY_PAGEUP ->
                                layout.pageScroll(scroll, rows.size(), -1);
                        case InputConstants.KEY_PAGEDOWN ->
                                layout.pageScroll(scroll, rows.size(), 1);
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
        if (doubleClick && mode == Mode.REVIEW) return true;
        if (mode == Mode.CATALOG && event.button() == 0 && canTryAt(event.x(), event.y())) {
            dressingRoom(event);
            return true;
        }
        if (mode == Mode.CATALOG
                && event.button() == 0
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
        if (mode != Mode.CATALOG || grabOffset < 0) return super.mouseDragged(event, dx, dy);
        moveGrid(event.y());
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (mode != Mode.CATALOG || grabOffset < 0) return super.mouseReleased(event);
        grabOffset = -1;
        return true;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        ShopLayout l = layout;
        if (mode == Mode.CATALOG && vertical != 0 && y >= ShopLayout.TOP && y < l.bottom()) {
            if (x >= l.catalogLeft() && x < l.detailLeft()) {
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
        if (mode != Mode.CATALOG) {
            drawChoice(g, x, y);
            super.extractRenderState(g, x, y, delta);
            return;
        }
        int end = width - (snapshot.admin() && !management ? 162 : 124);
        String summary = management ? "共 " + rows.size() + " 件" : "余额 " + snapshot.balance();
        int free = end - 88;
        if (!management && font.width(summary) > free) summary = Long.toString(snapshot.balance());
        UiKit.header(
                g,
                font,
                0,
                0,
                width,
                management ? "admin" : "shop",
                getTitle().getString(),
                end,
                summary,
                management ? UiKit.MUTED : UiKit.GOLD);
        if (l.sidebar())
            g.fill(l.left(), ShopLayout.TOP, l.catalogLeft() - 8, l.bottom(), UiKit.ALT);
        if (rows.isEmpty()) {
            UiKit.label(
                    g,
                    font,
                    "没有符合条件的商品",
                    l.catalogLeft() + 9,
                    ShopLayout.TOP + 12,
                    l.gridRight() - l.catalogLeft() - 18,
                    UiKit.TEXT);
            UiKit.label(
                    g,
                    font,
                    "试试更换分类或清空搜索",
                    l.catalogLeft() + 9,
                    ShopLayout.TOP + 28,
                    l.gridRight() - l.catalogLeft() - 18,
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
            info =
                    range
                            + (rows.isEmpty()
                                    ? ""
                                    : management
                                            ? "   ·   选择商品后编辑"
                                            : gridBar.scrollable() ? "   ·   滚轮或翻页键浏览" : "");
        }
        int noteWidth = l.detailLeft() - l.catalogLeft() - 8;
        UiKit.label(
                g,
                font,
                info,
                l.catalogLeft(),
                l.bottom() - 11,
                noteWidth,
                message.isBlank() ? UiKit.MUTED : UiKit.GOLD);
        if (x >= l.catalogLeft()
                && x < l.gridRight()
                && y >= l.bottom() - 15
                && y < l.bottom()
                && font.width(info) > noteWidth)
            g.setTooltipForNextFrame(font, Component.literal(info), x, y);
        super.extractRenderState(g, x, y, delta);
    }

    private boolean canTryAt(double x, double y) {
        return !management
                && chosenOffer != null
                && chosenOffer.cosmetic() != null
                && chosenOffer.cosmetic().skin()
                && x >= layout.detailLeft()
                && x < layout.right()
                && y >= ShopLayout.TOP
                && y < ShopLayout.TOP + layout.previewHeight() + 6;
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
        g.fillGradient(
                l.detailLeft() + 1,
                top + 1,
                l.right() - 1,
                top + l.previewHeight() + 6,
                UiKit.RAISED,
                UiKit.PANEL);
        var item = preview(offer);
        if (!item.isEmpty()) {
            UiKit.largeItem(g, item, ix, top + 8, side);
            if (canTryAt(x, y)) {
                g.setTooltipForNextFrame(
                        Component.literal(
                                DisplayText.label(offer.name()).getString() + " · 点击或拖动试穿"),
                        x,
                        y);
            } else if (x >= ix && x < ix + side && y >= top + 8 && y < top + 8 + side)
                g.setTooltipForNextFrame(font, item, x, y);
        }
        int title = l.titleY();
        UiKit.label(
                g,
                font,
                DisplayText.label(offer.name()).getString(),
                left,
                title,
                space,
                UiKit.TEXT);
        String status = management ? offer.price() + " 点" : price;
        int statusColor =
                management
                        ? UiKit.GOLD
                        : offer.owned() ? UiKit.JADE : quote.valid() ? UiKit.GOLD : UiKit.RED;
        UiKit.label(g, font, status, left, title + 13, space, statusColor);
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
                                    + DisplayText.label(offer.name()).getString()
                                    + "\n"
                                    + status
                                    + " · "
                                    + category
                                    + "\n"
                                    + offer.itemId()),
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
