package cn.contribution.client;

import cn.contribution.shop.ShopOffer;
import cn.contribution.shop.ShopUiNetwork;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.LinkedHashMap;
import java.util.Map;

/** Full product editor; the server authorizes and validates every submitted field. */
final class ShopAdminScreen extends Screen {
    private final ShopOffer offer;
    private final Map<String, EditBox> fields = new LinkedHashMap<>();
    private final Map<String, String> retained = new LinkedHashMap<>();
    private boolean listed;
    private String error = "";

    ShopAdminScreen(ShopUiNetwork.Snapshot snapshot) {
        super(
                Component.literal(
                        snapshot.editing() == null ? "新建商品" : "编辑商品 #" + snapshot.editing().id()));
        offer = snapshot.editing();
        listed = offer == null || offer.listed();
    }

    private ShopLayout.Editor layout;
    private ItemStack preview = ItemStack.EMPTY;

    @Override
    protected void init() {
        fields.clear();
        var l = layout = ShopLayout.editor(width, height);
        boolean fixed = offer != null && offer.cosmetic() != null;
        field(
                "name",
                "商品名称",
                offer == null ? "" : offer.name(),
                l.wideX(),
                l.row(0),
                l.wideWidth(),
                64);
        field(
                "item",
                fixed ? "预览物品 · 固定" : "物品及组件",
                offer == null ? "minecraft:torch" : offer.itemSpec(),
                l.wideX(),
                l.row(1),
                l.wideWidth(),
                2048);
        field(
                "count",
                fixed ? "数量 · 固定" : "数量 1—64",
                offer == null ? "1" : "" + offer.itemCount(),
                l.column(0),
                l.row(2),
                l.third(),
                2);
        field(
                "price",
                "售价（点）",
                offer == null ? "1" : "" + offer.price(),
                l.column(1),
                l.row(2),
                l.third(),
                10);
        field(
                "order",
                "排序 · 小值在前",
                offer == null ? "0" : "" + offer.sortOrder(),
                l.column(2),
                l.row(2),
                l.right() - l.column(2),
                11);
        field(
                "description",
                "商品描述 · 最多 512 字",
                offer == null ? "" : offer.description(),
                l.left(),
                l.row(3),
                l.right() - l.left(),
                512);
        preview = ShopScreen.parsePreview(value("item").strip());
        if (fixed) {
            fields.get("item").setEditable(false);
            fields.get("count").setEditable(false);
            fields.get("item").setTextColorUneditable(UiKit.MUTED);
            fields.get("count").setTextColorUneditable(UiKit.MUTED);
        } else {
            fields.get("item")
                    .setResponder(text -> preview = ShopScreen.parsePreview(text.strip()));
        }
        if (offer != null)
            addRenderableWidget(
                    UiKit.button(
                                    Component.literal("重新读取"),
                                    b -> ShopScreen.command("shop admin edit " + offer.id()))
                            .bounds(width - 80, 5, 72, 18)
                            .build());
        addRenderableWidget(
                UiKit.button(Component.literal("返回管理"), b -> onClose())
                        .bounds(l.column(0), l.footer(), l.third(), 20)
                        .build());
        addRenderableWidget(
                UiKit.button(
                                Component.literal(stateLabel()),
                                button -> {
                                    listed = !listed;
                                    button.setMessage(Component.literal(stateLabel()));
                                })
                        .bounds(l.column(1), l.footer(), l.third(), 20)
                        .build());
        addRenderableWidget(
                UiKit.primary(Component.literal("保存商品"), b -> save())
                        .bounds(l.column(2), l.footer(), l.right() - l.column(2), 20)
                        .build());
    }

    private void field(String key, String label, String value, int x, int y, int width, int limit) {
        var box =
                addRenderableWidget(
                        new UiKit.Field(font, x, y + 12, width, 19, Component.literal(label)));
        box.setMaxLength(limit);
        box.setValue(retained.getOrDefault(key, value));
        fields.put(key, box);
    }

    private String value(String key) {
        return fields.get(key).getValue();
    }

    void feedback(String value) {
        error = value;
    }

    private String stateLabel() {
        return listed ? "上架 · 切换" : "下架 · 切换";
    }

    static String quote(String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private void save() {
        try {
            int count = Integer.parseInt(value("count")), price = Integer.parseInt(value("price"));
            int order = Integer.parseInt(value("order"));
            if (count < 1 || count > 64 || price < 1 || value("name").isBlank()) {
                error = "名称不能为空，数量为 1—64，售价必须为正整数";
                return;
            }
            String command =
                    offer == null
                            ? "shop admin publish "
                            : "shop admin save " + offer.id() + " " + offer.revision() + " ";
            ShopScreen.command(
                    command
                            + value("item").strip()
                            + " "
                            + quote(value("name"))
                            + " "
                            + count
                            + " "
                            + price
                            + " "
                            + order
                            + " "
                            + listed
                            + " "
                            + quote(value("description")));
            error = "已提交，等待服务器确认";
        } catch (NumberFormatException invalid) {
            error = "数量、售价和排序需要填写整数";
        }
    }

    @Override
    public void resize(int width, int height) {
        fields.forEach((key, field) -> retained.put(key, field.getValue()));
        super.resize(width, height);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        super.onClose();
        ShopScreen.command("shop admin");
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int x, int y, float delta) {
        var l = layout;
        UiKit.background(g, width, height);
        UiKit.icon(g, "admin", 12, 6);
        UiKit.label(g, font, getTitle().getString(), 34, 10, width - 124, UiKit.GOLD);
        g.fill(8, 27, width - 8, 28, UiKit.EDGE);
        UiKit.panel(
                g,
                l.left() - 9,
                l.top() - 7,
                l.right() - l.left() + 18,
                l.footer() - l.top() - 15,
                UiKit.PANEL,
                UiKit.EDGE);
        UiKit.panel(g, l.left(), l.top(), l.preview(), l.preview(), UiKit.ALT, UiKit.EDGE);
        if (preview.isEmpty()) {
            UiKit.label(
                    g,
                    font,
                    "暂无预览",
                    l.left() + 9,
                    l.top() + l.preview() / 2 - 4,
                    l.preview() - 16,
                    UiKit.MUTED);
        } else {
            WeaponSkinScreen.largeItem(g, preview, l.left() + 6, l.top() + 6, l.preview() - 12);
            if (x >= l.left()
                    && x < l.left() + l.preview()
                    && y >= l.top()
                    && y < l.top() + l.preview()) g.setTooltipForNextFrame(font, preview, x, y);
        }
        for (var field : fields.values())
            UiKit.label(
                    g,
                    font,
                    field.getMessage().getString(),
                    field.getX(),
                    field.getY() - 12,
                    field.getWidth(),
                    UiKit.MUTED);
        String hint = !error.isBlank() ? error : listed ? "保存后上架，玩家可购买" : "保存后下架，已有订单及外观权益保留";
        UiKit.label(
                g,
                font,
                hint,
                l.left(),
                l.footer() - 15,
                l.right() - l.left(),
                !error.isBlank() ? UiKit.GOLD : listed ? UiKit.JADE : UiKit.RED);
        if (x >= l.left()
                && x < l.right()
                && y >= l.footer() - 18
                && y < l.footer() - 3
                && font.width(hint) > l.right() - l.left())
            g.setTooltipForNextFrame(font, Component.literal(hint), x, y);
        super.extractRenderState(g, x, y, delta);
    }
}
