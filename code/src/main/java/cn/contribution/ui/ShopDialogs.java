package cn.contribution.ui;

import cn.contribution.runtime.ContributionRuntime;
import cn.contribution.shop.ShopOffer;
import cn.contribution.shop.ShopUiNetwork;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.dialog.ActionButton;
import net.minecraft.server.dialog.action.StaticAction;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Native dialog catalog and administrator editor for unmodified clients. */
public final class ShopDialogs {
    private static final int PAGE_SIZE = 8;

    private ShopDialogs() {}

    public static void open(CommandSourceStack source) {
        ShopUiNetwork.openDefault(source);
    }

    public static void openVanilla(CommandSourceStack source) {
        ShopUiNetwork.openVanilla(source);
    }

    public static void page(CommandSourceStack source, int page) {
        list(source, page, false, "");
    }

    public static void management(CommandSourceStack source, int page, String message) {
        if (ShopUiNetwork.admin(source)) list(source, page, true, message);
    }

    private static void list(CommandSourceStack source, int page, boolean admin, String message) {
        if (source.getPlayer() == null || ContributionRuntime.shop() == null) return;
        (admin
                        ? ContributionRuntime.shop().offers(true)
                        : ContributionRuntime.shop().offers(source.getPlayer().getUUID()))
                .whenComplete(
                        (offers, error) ->
                                source.getServer()
                                        .execute(
                                                () -> {
                                                    if (source.getPlayer().hasDisconnected())
                                                        return;
                                                    if (error != null) {
                                                        source.sendFailure(
                                                                Component.literal("商店数据暂时不可用"));
                                                        return;
                                                    }
                                                    int pages =
                                                            Math.max(
                                                                    1,
                                                                    (offers.size() + PAGE_SIZE - 1)
                                                                            / PAGE_SIZE);
                                                    if (page < 0 || page >= pages) {
                                                        source.sendFailure(
                                                                Component.literal("商店页码无效"));
                                                        return;
                                                    }
                                                    List<String> lines = new ArrayList<>();
                                                    List<ActionButton> buttons = new ArrayList<>();
                                                    if (!message.isEmpty()) lines.add(message);
                                                    lines.add(
                                                            "第 "
                                                                    + (page + 1)
                                                                    + "/"
                                                                    + pages
                                                                    + " 页 · 悬停看详情与编号");
                                                    for (var offer :
                                                            offers.subList(
                                                                    page * PAGE_SIZE,
                                                                    Math.min(
                                                                            offers.size(),
                                                                            (page + 1)
                                                                                    * PAGE_SIZE))) {
                                                        boolean cosmetic = offer.cosmetic() != null;
                                                        String value =
                                                                offer.owned()
                                                                        ? (offer.equipped()
                                                                                ? "展示中"
                                                                                : "已拥有")
                                                                        : offer.price() + " 贡献值";
                                                        String info =
                                                                "#"
                                                                        + offer.id()
                                                                        + " "
                                                                        + offer.name()
                                                                        + " · "
                                                                        + (cosmetic
                                                                                ? offer.cosmetic()
                                                                                                .category()
                                                                                        + " · 永久"
                                                                                : offer.itemCount()
                                                                                        + " 个")
                                                                        + " · "
                                                                        + value
                                                                        + (offer.listed()
                                                                                ? ""
                                                                                : " · 已下架")
                                                                        + (offer.description()
                                                                                        .isBlank()
                                                                                ? ""
                                                                                : "\n"
                                                                                        + offer
                                                                                                .description());
                                                        String action =
                                                                admin
                                                                        ? "/shop admin edit "
                                                                                + offer.id()
                                                                        : cosmetic
                                                                                ? "/shop preview "
                                                                                        + offer.id()
                                                                                : "/shop buy "
                                                                                        + offer.id()
                                                                                        + " 1 "
                                                                                        + offer
                                                                                                .revision();
                                                        String badge =
                                                                admin
                                                                        ? "#"
                                                                                + offer.id()
                                                                                + (offer.listed()
                                                                                        ? ""
                                                                                        : " 下架")
                                                                        : offer.owned()
                                                                                ? value
                                                                                : (cosmetic
                                                                                                ? ""
                                                                                                : "购 ")
                                                                                        + offer
                                                                                                .price()
                                                                                        + " 点";
                                                        String glyph =
                                                                admin
                                                                        ? "admin"
                                                                        : cosmetic
                                                                                        && offer.cosmetic()
                                                                                                .skin()
                                                                                ? "skin"
                                                                                : "shop";
                                                        buttons.add(
                                                                new ActionButton(
                                                                        DialogStyle.entry(
                                                                                glyph,
                                                                                offer.name(),
                                                                                badge,
                                                                                !offer.listed()
                                                                                        ? DialogStyle
                                                                                                .RED
                                                                                        : offer
                                                                                                        .owned()
                                                                                                ? DialogStyle
                                                                                                        .JADE
                                                                                                : DialogStyle
                                                                                                        .GOLD,
                                                                                info
                                                                                        + "\n"
                                                                                        + (admin
                                                                                                ? "点击编辑"
                                                                                                : cosmetic
                                                                                                        ? "点击预览"
                                                                                                        : "点击直接购买"
                                                                                                              + " 1 份"),
                                                                                !admin
                                                                                        && !cosmetic),
                                                                        Optional.of(
                                                                                new StaticAction(
                                                                                        new ClickEvent
                                                                                                .RunCommand(
                                                                                                action)))));
                                                    }
                                                    String navigation =
                                                            admin
                                                                    ? "/shop admin page "
                                                                    : "/shop page ";
                                                    if (page > 0)
                                                        buttons.add(
                                                                button(
                                                                        "上一页",
                                                                        navigation + (page - 1)));
                                                    if (page + 1 < pages)
                                                        buttons.add(
                                                                button(
                                                                        "下一页",
                                                                        navigation + (page + 1)));
                                                    buttons.add(
                                                            button(
                                                                    "刷新",
                                                                    admin
                                                                            ? "/shop admin"
                                                                            : "/shop refresh"));
                                                    if (admin) {
                                                        buttons.add(
                                                                button(
                                                                        "新建商品",
                                                                        "/shop admin create"));
                                                        buttons.add(button("返回商店", "/shop back"));
                                                    } else {
                                                        buttons.add(
                                                                button("领取待发物品", "/shop claim"));
                                                        if (ShopUiNetwork.admin(source))
                                                            buttons.add(
                                                                    button("商品管理", "/shop admin"));
                                                        buttons.add(
                                                                button("还原主手外观", "/shop restore"));
                                                        buttons.add(
                                                                button("我的展柜", "/shop showcase"));
                                                        lines.add(
                                                                "外观先预览再解锁，皮肤需配套资源包。\n"
                                                                        + "「购」为实物，点击即买，背包满时掉落。");
                                                    }
                                                    var dialog =
                                                            ContributionDialogs.create(
                                                                    admin ? "商品管理" : "服务器商店",
                                                                    lines,
                                                                    List.of(),
                                                                    buttons,
                                                                    false,
                                                                    2);
                                                    if (admin)
                                                        dialog =
                                                                ContributionDialogs.cancelTo(
                                                                        dialog,
                                                                        button(
                                                                                "返回商店",
                                                                                "/shop back"));
                                                    source.getPlayer()
                                                            .openDialog(Holder.direct(dialog));
                                                }));
    }

    public static void preview(CommandSourceStack source, long id) {
        var player = source.getPlayer();
        if (player == null || ContributionRuntime.shop() == null) return;
        ContributionRuntime.shop()
                .preview(player.getUUID(), id)
                .whenComplete(
                        (offer, error) ->
                                source.getServer()
                                        .execute(
                                                () -> {
                                                    if (player.hasDisconnected()) return;
                                                    if (error != null || offer == null) {
                                                        source.sendFailure(
                                                                Component.literal("外观不存在或暂时不可用"));
                                                        return;
                                                    }
                                                    try {
                                                        var item =
                                                                cn.contribution.shop.ItemStackSpec
                                                                        .parse(
                                                                                source.getServer()
                                                                                        .registryAccess(),
                                                                                offer.itemSpec());
                                                        player.openDialog(
                                                                Holder.direct(
                                                                        previewDialog(
                                                                                offer, item)));
                                                    } catch (
                                                            com.mojang.brigadier.exceptions
                                                                            .CommandSyntaxException
                                                                    invalid) {
                                                        source.sendFailure(
                                                                Component.literal("预览物品暂时不可用"));
                                                    }
                                                }));
    }

    public static net.minecraft.server.dialog.MultiActionDialog previewDialog(
            ShopOffer offer, net.minecraft.world.item.ItemStack preview) {
        boolean skin = offer.cosmetic().skin();
        String explanation = skin ? "只改变外观，需自备对应工具。" : "仅在展柜内显示，不发放实物。";
        // ItemBody only reserves space. The native renderer still draws a 16px item
        // from the upper left. Use the centered GUI transform on a disposable copy.
        var display = preview.copy();
        if (skin) {
            display.set(DataComponents.ITEM_NAME, Component.literal(offer.cosmetic().name()));
            display.set(
                    DataComponents.ITEM_MODEL,
                    Identifier.fromNamespaceAndPath(
                            "contribution", "weapon_skin/preview/" + offer.cosmetic().family()));
        }
        int size = skin ? 96 : 16;
        var itemBody =
                new net.minecraft.server.dialog.body.ItemBody(
                        net.minecraft.world.item.ItemStackTemplate.fromNonEmptyStack(display),
                        Optional.empty(),
                        false,
                        false,
                        size,
                        size);
        var common =
                new net.minecraft.server.dialog.CommonDialogData(
                        DialogStyle.title(offer.name() + " · " + offer.cosmetic().category()),
                        Optional.empty(),
                        true,
                        false,
                        net.minecraft.server.dialog.DialogAction.CLOSE,
                        List.of(
                                itemBody,
                                new net.minecraft.server.dialog.body.PlainMessage(
                                        DialogStyle.line(offer.description() + "\n" + explanation),
                                        DialogStyle.WIDTH)),
                        List.of());
        var actions = new ArrayList<ActionButton>();
        if (!offer.owned())
            actions.add(
                    button(
                            "永久解锁 · " + offer.price() + " 贡献值",
                            "/shop buy " + offer.id() + " 1 " + offer.revision()));
        else if (skin) {
            actions.add(button("应用到主手", "/shop equip " + offer.id()));
            actions.add(button("还原主手外观", "/shop restore"));
        } else
            actions.add(
                    button(
                            offer.equipped() ? "隐藏小物" : "展示小物",
                            (offer.equipped() ? "/shop hide " : "/shop equip ") + offer.id()));
        return new net.minecraft.server.dialog.MultiActionDialog(
                common, actions, Optional.of(button("返回商店", "/shop back")), 2);
    }

    /** Render a small, request-only exhibit on either client; never spawn display entities. */
    public static net.minecraft.server.dialog.MultiActionDialog showcaseDialog(
            String name, List<cn.contribution.shop.Cosmetic> items) {
        var body = new ArrayList<net.minecraft.server.dialog.body.DialogBody>();
        String title = name + " 的展柜";
        for (var item : items) {
            if (item.skin()) continue;
            if (item.category().equals("边框"))
                title =
                        item.key().equals("vanity/blast")
                                ? "✦  " + title + "  ✦"
                                : "▸  " + title + "  ◂";
            var icon = cn.contribution.reward.DeliveryService.findItem(item.icon());
            if (icon == null) continue;
            var label =
                    new net.minecraft.server.dialog.body.PlainMessage(
                            DialogStyle.line(item.category() + "  ·  " + item.name())
                                    .withColor(DialogStyle.JADE),
                            230);
            body.add(
                    new net.minecraft.server.dialog.body.ItemBody(
                            net.minecraft.world.item.ItemStackTemplate.fromNonEmptyStack(
                                    new net.minecraft.world.item.ItemStack(icon)),
                            Optional.of(label),
                            false,
                            false,
                            24,
                            24));
        }
        if (body.isEmpty())
            body.add(
                    new net.minecraft.server.dialog.body.PlainMessage(
                            Component.literal("尚未展示小物。解锁后在商店选择展示，同类小物可随时切换。"), 280));
        var common =
                new net.minecraft.server.dialog.CommonDialogData(
                        DialogStyle.title(title),
                        Optional.empty(),
                        true,
                        false,
                        net.minecraft.server.dialog.DialogAction.CLOSE,
                        body,
                        List.of());
        return new net.minecraft.server.dialog.MultiActionDialog(
                common,
                List.of(button("返回商店", "/shop back")),
                Optional.of(new ActionButton(DialogStyle.action("关闭"), Optional.empty())),
                1);
    }

    public static void editor(CommandSourceStack source, ShopOffer offer, String message) {
        if (!ShopUiNetwork.admin(source) || source.getPlayer() == null) return;
        source.getPlayer().openDialog(Holder.direct(editorDialog(offer, message)));
    }

    static net.minecraft.server.dialog.Dialog editorDialog(ShopOffer offer, String message) {
        var inputs =
                List.of(
                        ContributionDialogs.input(
                                "item",
                                "物品及组件（原版命令语法）",
                                offer == null ? "minecraft:torch" : offer.itemSpec(),
                                2048),
                        ContributionDialogs.input(
                                "name", "商品名称", offer == null ? "" : offer.name(), 64),
                        ContributionDialogs.input(
                                "count",
                                "每份数量（1—64）",
                                offer == null ? "1" : "" + offer.itemCount(),
                                2),
                        ContributionDialogs.input(
                                "price", "售价（正整数）", offer == null ? "1" : "" + offer.price(), 10),
                        ContributionDialogs.input(
                                "order",
                                "排序（小的在前）",
                                offer == null ? "0" : "" + offer.sortOrder(),
                                11),
                        ContributionDialogs.input(
                                "description",
                                "描述（最多 512 字）",
                                offer == null ? "" : offer.description(),
                                512));
        String prefix =
                offer == null
                        ? "shop admin publish "
                        : "shop admin save " + offer.id() + " " + offer.revision() + " ";
        String template = prefix + "$(item) \"$(name)\" $(count) $(price) $(order) ";
        return ContributionDialogs.cancelTo(
                ContributionDialogs.create(
                        offer == null ? "新建商品" : "编辑商品 #" + offer.id(),
                        List.of("选择保存并上架或保存并下架。名称、描述中请不要输入双引号或反斜杠。", message),
                        inputs,
                        List.of(
                                ContributionDialogs.template(
                                        "保存并上架", template + "true \"$(description)\""),
                                ContributionDialogs.template(
                                        "保存并下架", template + "false \"$(description)\""),
                                button("返回管理", "/shop admin")),
                        false,
                        2),
                button("返回管理", "/shop admin"));
    }

    private static ActionButton button(String label, String command) {
        return new ActionButton(
                DialogStyle.action(label),
                Optional.of(new StaticAction(new ClickEvent.RunCommand(command))));
    }
}
