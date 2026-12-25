package cn.contribution.client;

import cn.contribution.shop.ShopOffer;
import cn.contribution.shop.ShopUiNetwork;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.LinkedHashMap;
import java.util.Map;

/** Full product editor; the server authorizes and validates every submitted field. */
final class ShopAdminScreen extends Screen {
    private final ShopOffer offer;
    private final ShopScreen parent;

    ShopScreen parent() {
        return parent;
    }

    private final Map<String, EditBox> fields = new LinkedHashMap<>();
    private final Map<String, String> retained = new LinkedHashMap<>();
    private boolean listed;
    private String error = "";
    private String invalid = "";
    private Button saveButton;
    private boolean saving;
    private long responseDeadline;

    ShopAdminScreen(ShopUiNetwork.Snapshot snapshot, ShopScreen parent) {
        super(
                Component.literal(
                        snapshot.editing() == null ? "新建商品" : "编辑商品 #" + snapshot.editing().id()));
        this.parent = parent;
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
                fixed ? "数量 · 固定" : "每份 1–64 个",
                offer == null ? "1" : "" + offer.itemCount(),
                l.column(0),
                l.row(2),
                l.third(),
                2);
        field(
                "price",
                "单价（点）",
                offer == null ? "1" : "" + offer.price(),
                l.column(1),
                l.row(2),
                l.third(),
                10);
        field(
                "order",
                "排序（小值在前）",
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
        }
        addRenderableWidget(UiKit.closeButton(width - 8, () -> minecraft.gui.setScreen(null)));
        addRenderableWidget(UiKit.homeButton(width - 8));
        addRenderableWidget(
                UiKit.button(Component.literal("返回"), b -> ShopScreen.command("shop admin"))
                        .tooltip(Tooltip.create(Component.literal("返回商品管理")))
                        .bounds(width - 118, 4, 34, 18)
                        .build());
        if (offer != null)
            addRenderableWidget(
                    UiKit.button(
                                    Component.literal("重新读取"),
                                    b -> ShopScreen.command("shop admin edit " + offer.id()))
                            .tooltip(Tooltip.create(Component.literal("丢弃未保存的更改，重新读取服务器商品")))
                            .bounds(l.column(0), l.footer(), l.third(), 20)
                            .build());
        addRenderableWidget(
                UiKit.button(
                                Component.literal(stateLabel()),
                                button -> {
                                    listed = !listed;
                                    button.setMessage(Component.literal(stateLabel()));
                                    saveButton.setMessage(saveLabel());
                                })
                        .tooltip(Tooltip.create(Component.literal("切换上架或下架，保存后生效")))
                        .bounds(l.column(1), l.footer(), l.third(), 20)
                        .build());
        saveButton =
                addRenderableWidget(
                        UiKit.primary(saveLabel(), b -> save())
                                .bounds(l.column(2), l.footer(), l.right() - l.column(2), 20)
                                .build());
        fields.get("name").setHint(Component.literal("输入玩家看到的商品名称"));
        fields.get("description").setHint(Component.literal("可选，建议说明用途和使用方法"));
        fields.forEach(
                (key, box) ->
                        box.setResponder(
                                text -> {
                                    if (key.equals("item"))
                                        preview = ShopScreen.parsePreview(text.strip());
                                    if (!saving) error = "";
                                    validateFields();
                                }));
        validateFields();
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
        saving = false;
        saveButton.setMessage(saveLabel());
        validateFields();
    }

    private String stateLabel() {
        return listed ? "状态 · 上架" : "状态 · 下架";
    }

    private Component saveLabel() {
        return Component.literal(saving ? "已提交" : listed ? "保存并上架" : "保存并下架");
    }

    private void validateFields() {
        invalid = invalidField();
        saveButton.active = !saving && invalid.isEmpty();
        saveButton.setTooltip(
                invalid.isEmpty() ? null : Tooltip.create(Component.literal(invalid)));
    }

    private String invalidField() {
        if (value("name").isBlank()) return "请输入商品名称";
        if (value("item").isBlank()) return "请填写物品 ID，可附带组件";
        try {
            int count = Integer.parseInt(value("count"));
            if (count < 1 || count > 64) return "每份数量应为 1–64 个";
        } catch (NumberFormatException invalidCount) {
            return "每份数量应为 1–64 的整数";
        }
        try {
            if (Integer.parseInt(value("price")) < 1) return "售价至少 1 点";
        } catch (NumberFormatException invalidPrice) {
            return "售价应为正整数，最多 2147483647 点";
        }
        try {
            Integer.parseInt(value("order"));
        } catch (NumberFormatException invalidOrder) {
            return "排序应为 -2147483648 到 2147483647 的整数";
        }
        return "";
    }

    static String quote(String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private void save() {
        if (saving || !saveButton.active) return;
        int count = Integer.parseInt(value("count")), price = Integer.parseInt(value("price"));
        int order = Integer.parseInt(value("order"));
        String command =
                offer == null
                        ? "shop admin publish "
                        : "shop admin save " + offer.id() + " " + offer.revision() + " ";
        saving = true;
        responseDeadline = System.nanoTime() + 8_000_000_000L;
        saveButton.active = false;
        saveButton.setMessage(saveLabel());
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
    }

    @Override
    public void tick() {
        // Publishing a new item has no revision token. Never unlock a duplicate on timeout.
        if (saving && responseDeadline != 0 && System.nanoTime() >= responseDeadline) {
            responseDeadline = 0;
            error = "尚未收到保存结果，请返回管理核实，勿重复上架";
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
        ShopScreen.command("shop admin");
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int x, int y, float delta) {
        var l = layout;
        UiKit.background(g, width, height);
        UiKit.header(
                g,
                font,
                0,
                0,
                width,
                "admin",
                getTitle().getString(),
                width - 124,
                "商品管理",
                UiKit.MUTED);
        UiKit.panel(
                g,
                l.left() - 9,
                l.top() - 7,
                l.right() - l.left() + 18,
                l.footer() - l.top() - 15,
                UiKit.PANEL,
                UiKit.EDGE);
        g.fillGradient(
                l.left(),
                l.top(),
                l.left() + l.preview(),
                l.top() + l.preview(),
                UiKit.RAISED,
                UiKit.ALT);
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
        String hint =
                !error.isBlank()
                        ? error
                        : !invalid.isEmpty()
                                ? invalid
                                : preview.isEmpty()
                                        ? "无法预览，请检查物品 ID 与组件"
                                        : listed ? "保存后玩家可立即购买" : "下架后保留已有订单与外观权益";
        UiKit.label(
                g,
                font,
                hint,
                l.left(),
                l.footer() - 15,
                l.right() - l.left(),
                !error.isBlank()
                        ? UiKit.GOLD
                        : !invalid.isEmpty()
                                ? UiKit.RED
                                : preview.isEmpty()
                                        ? UiKit.GOLD
                                        : listed ? UiKit.JADE : UiKit.MUTED);
        if (x >= l.left()
                && x < l.right()
                && y >= l.footer() - 18
                && y < l.footer() - 3
                && font.width(hint) > l.right() - l.left())
            g.setTooltipForNextFrame(font, Component.literal(hint), x, y);
        super.extractRenderState(g, x, y, delta);
    }
}
