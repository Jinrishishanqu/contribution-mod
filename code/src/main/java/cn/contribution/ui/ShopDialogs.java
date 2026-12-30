package cn.contribution.ui;

import cn.contribution.runtime.ContributionRuntime;
import cn.contribution.shop.ShopOffer;
import cn.contribution.shop.ShopReview;
import cn.contribution.shop.ShopUiNetwork;
import cn.contribution.text.DisplayText;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.resources.Identifier;
import net.minecraft.server.dialog.ActionButton;
import net.minecraft.server.dialog.Dialog;
import net.minecraft.server.dialog.action.StaticAction;
import net.minecraft.server.dialog.body.DialogBody;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Native player catalog, product details and immutable order review. */
public final class ShopDialogs {
    private static final int PAGE_SIZE = 8;

    private ShopDialogs() {}

    private static DialogBody description(String text, int color) {
        return new net.minecraft.server.dialog.body.PlainMessage(
                DisplayText.of(text).withColor(color), DialogStyle.WIDTH);
    }

    public static void open(CommandSourceStack source) {
        ShopUiNetwork.openDefault(source);
    }

    public static void openVanilla(CommandSourceStack source) {
        ShopUiNetwork.openVanilla(source);
    }

    public static void page(CommandSourceStack source, int page) {
        var player = source.getPlayer();
        if (player == null || ContributionRuntime.shop() == null) return;
        long request = ShopUiNetwork.request(player);
        ContributionRuntime.shop()
                .offers(player.getUUID())
                .whenComplete(
                        (offers, error) ->
                                source.getServer()
                                        .execute(
                                                () -> {
                                                    if (!ShopUiNetwork.current(player, request))
                                                        return;
                                                    if (error != null)
                                                        source.sendFailure(
                                                                DisplayText.label("商店数据暂时不可用"));
                                                    else present(source, offers, page, "");
                                                }));
    }

    private static Dialog previewPage(
            net.minecraft.server.level.ServerPlayer player, Dialog dialog) {
        var linked = DialogLinks.prepare(player, dialog);
        return ShopUiNetwork.clientUi(player) ? linked : DialogStyle.nativeView(linked);
    }

    static int pageCount(int size) {
        return Math.max(1, (size + PAGE_SIZE - 1) / PAGE_SIZE);
    }

    /** Also used if the optional-client snapshot is too large for a single custom packet. */
    public static void present(
            CommandSourceStack source, List<ShopOffer> offers, int page, String message) {
        var player = source.getPlayer();
        if (player == null) return;
        int pages = pageCount(offers.size());
        // -1 is an internal resume request. A relisted or removed offer can shrink the catalog.
        if (page == -1) page = Math.min(ShopUiNetwork.lastPage(player), pages - 1);
        if (page < 0 || page >= pages) {
            source.sendFailure(DisplayText.label("商店页码无效，请重新打开商店"));
            return;
        }
        var dialog = catalogDialog(offers, page, message);
        player.openDialog(Holder.direct(DialogStyle.nativeView(dialog)));
        ShopUiNetwork.rememberPage(player, page);
        UiPage.CATALOG.sent(player.getUUID(), false);
    }

    static Dialog catalogDialog(List<ShopOffer> offers, int page, String message) {
        int pages = pageCount(offers.size());
        List<String> lines = new ArrayList<>();
        List<ActionButton> buttons = new ArrayList<>();
        if (!message.isEmpty()) lines.add(message);
        lines.add("第 " + (page + 1) + "/" + pages + " 页 · 共 " + offers.size() + " 件 · 悬停看详情与编号");
        int start = page * PAGE_SIZE;
        for (var offer : offers.subList(start, Math.min(offers.size(), start + PAGE_SIZE)))
            buttons.add(offerButton(offer));
        String navigation = "/shop page ";
        if (page > 0) buttons.add(button("上一页", navigation + (page - 1)));
        if (page + 1 < pages) buttons.add(button("下一页", navigation + (page + 1)));
        if (page > 1) buttons.add(button("回到第一页", navigation + 0));
        if (pages > 1) {
            // Jump to the actual sorted row, including admin edits and unlisted owned items.
            for (var section :
                    List.of(
                            ShopSection.ANIMATED,
                            ShopSection.ARMOR,
                            ShopSection.FUN,
                            ShopSection.DISPLAY,
                            ShopSection.PERSONAL)) {
                for (int i = 0; i < offers.size(); i++) {
                    var offer = offers.get(i);
                    if (section == ShopSection.ARMOR
                            ? offer.cosmetic() == null || !offer.cosmetic().armor()
                            : !section.includes(offer, false)) continue;
                    int target = i / PAGE_SIZE;
                    if (target != page)
                        buttons.add(
                                button(
                                        (section == ShopSection.ARMOR
                                                        ? "盔甲套装"
                                                        : section.label(false))
                                                + " · 第 "
                                                + (target + 1)
                                                + " 页",
                                        navigation + target));
                    break;
                }
            }
            for (int i = 0; i < offers.size(); i++) {
                var cosmetic = offers.get(i).cosmetic();
                if (cosmetic == null || !cosmetic.hat()) continue;
                int target = i / PAGE_SIZE;
                if (target != page)
                    buttons.add(button("立体头饰 · 第 " + (target + 1) + " 页", navigation + target));
                break;
            }
        }
        for (int i = 0; i < offers.size(); i++) {
            var item = offers.get(i).cosmetic();
            if (item == null || !item.wings()) continue;
            int target = i / PAGE_SIZE;
            if (target != page)
                buttons.add(button("鞘翅皮肤 · 第 " + (target + 1) + " 页", navigation + target));
            break;
        }
        buttons.add(button("刷新本页", navigation + page));
        buttons.add(button("三日拍卖场", "/shop auction"));
        buttons.add(button("商店抽奖", "/shop lottery"));
        buttons.add(button("我的展柜", "/shop showcase"));
        buttons.add(button("我的称号", "/honor"));
        buttons.add(button("领取待发物品", "/shop claim"));
        for (var target : ShopSection.Restore.values())
            buttons.add(button(target.label, "/" + target.command));
        buttons.add(button("贡献值首页", "/contribution ui home"));
        lines.add("选商品后核对订单，确认才扣款。背包放不下的物品保留待领。");
        return ContributionDialogs.create("系统商店", lines, List.of(), buttons, false, 2);
    }

    private static ActionButton offerButton(ShopOffer offer) {
        var cosmetic = offer.cosmetic();
        String value = offer.owned() ? (offer.equipped() ? "展示中" : "已拥有") : offer.price() + " 贡献值";
        String type =
                cosmetic != null
                        ? (ShopSection.animated(offer) ? "动态皮肤 · " : "")
                                + cosmetic.category()
                                + (cosmetic.armor() ? " · 四部位永久解锁" : " · 永久")
                        : (ShopSection.fun(offer) ? "趣味实物 · " : "") + offer.itemCount() + " 个";
        String info =
                "#"
                        + offer.id()
                        + " "
                        + offer.name()
                        + " · "
                        + type
                        + " · "
                        + value
                        + (offer.listed() ? "" : " · 已下架")
                        + (offer.description().isBlank() ? "" : "\n" + offer.description());
        String action = cosmetic != null ? "/shop preview " + offer.id() : reviewCommand(offer, 1);
        String badge = offer.owned() ? value : offer.price() + " 点";
        return new ActionButton(
                DialogStyle.spriteEntry(
                        DialogSprites.offer(offer),
                        offer.name(),
                        badge,
                        !offer.listed()
                                ? DialogStyle.RED
                                : offer.owned() ? DialogStyle.JADE : DialogStyle.GOLD,
                        info + "\n" + (cosmetic != null ? "点击预览" : "点击核对份数和金额"),
                        cosmetic == null),
                Optional.of(new StaticAction(new ClickEvent.RunCommand(action))));
    }

    public static void preview(CommandSourceStack source, long id) {
        var player = source.getPlayer();
        if (player != null) cn.contribution.shop.SkinPreview.remove(player);
        if (player == null || ContributionRuntime.shop() == null) return;
        long request = ShopUiNetwork.request(player);
        ContributionRuntime.shop()
                .preview(player.getUUID(), id)
                .whenComplete(
                        (offer, error) ->
                                source.getServer()
                                        .execute(
                                                () -> {
                                                    if (!ShopUiNetwork.current(player, request))
                                                        return;
                                                    if (error != null || offer == null) {
                                                        source.sendFailure(
                                                                DisplayText.label("商品不存在或暂时不可用"));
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
                                                                        previewPage(
                                                                                player,
                                                                                previewDialog(
                                                                                        offer,
                                                                                        item))));
                                                        UiPage.PREVIEW.sent(
                                                                player.getUUID(), false);
                                                    } catch (com.mojang.brigadier.exceptions
                                                                    .CommandSyntaxException
                                                            | IllegalArgumentException invalid) {
                                                        source.sendFailure(
                                                                DisplayText.label("预览物品暂时不可用"));
                                                    }
                                                }));
    }

    public static net.minecraft.server.dialog.MultiActionDialog previewDialog(
            ShopOffer offer, net.minecraft.world.item.ItemStack preview) {
        var cosmetic = offer.cosmetic();
        boolean physical = cosmetic == null;
        boolean skin = !physical && cosmetic.skin();
        boolean armor = !physical && cosmetic.armor();
        boolean legacyPreview = skin && !cosmetic.wearable() && !ShopSection.animated(offer);
        String explanation =
                physical
                        ? "每份 " + offer.itemCount() + " 个。背包放不下的部分保留待领。"
                        : cosmetic.wings()
                                ? ShopSection.WING_GUIDE
                                : cosmetic.hat()
                                        ? ShopSection.HAT_GUIDE
                                        : armor
                                                ? "永久解锁整套，含四部位外观。" + ShopSection.ARMOR_GUIDE
                                                : skin
                                                        ? "只改变外观，主手需自备一件"
                                                                + offer.cosmetic().category()
                                                                + "。"
                                                        : "仅在展柜内显示，不发放实物。";
        // Only legacy weapons scale and center their own 96px preview. Animated skins and
        // armor sets have their own GUI model. Keep the full-set icon, not a wearable part.
        var display = preview.copy();
        if (skin) {
            display.set(DataComponents.ITEM_NAME, DisplayText.label(offer.cosmetic().name()));
            if (legacyPreview)
                display.set(
                        DataComponents.ITEM_MODEL,
                        Identifier.fromNamespaceAndPath(
                                "contribution",
                                "weapon_skin/preview/" + offer.cosmetic().family()));
        }
        int size = legacyPreview ? 96 : 16;
        var itemBody =
                new net.minecraft.server.dialog.body.ItemBody(
                        net.minecraft.world.item.ItemStackTemplate.fromNonEmptyStack(display),
                        Optional.empty(),
                        false,
                        false,
                        size,
                        size);

        var body = new ArrayList<DialogBody>();
        body.add(itemBody);
        body.add(
                DialogStyle.line(
                        physical
                                ? "每份 " + offer.price() + " 点"
                                : offer.owned() ? "已拥有 · 可随时使用" : "永久解锁 · " + offer.price() + " 点",
                        offer.owned() ? DialogStyle.JADE : DialogStyle.GOLD));
        if (!offer.description().isBlank())
            body.add(description(offer.description(), DialogStyle.TEXT));
        body.add(description(explanation, DialogStyle.MUTED));
        if (skin) body.add(description(ShopSection.SKIN_OWNERSHIP, DialogStyle.MUTED));
        var actions = new ArrayList<ActionButton>();
        if (skin) actions.add(button("免费试穿 · 12 秒", "/shop try " + offer.id()));
        if (offer.owned())
            actions.add(
                    button(
                            ShopSection.cosmeticAction(offer),
                            "/" + ShopSection.cosmeticCommand(offer)));
        else actions.add(button("核对订单 · " + offer.price() + " 点", reviewCommand(offer, 1)));
        if (offer.owned() && skin) {
            var target =
                    cosmetic.wings()
                            ? ShopSection.Restore.WINGS
                            : cosmetic.hat()
                                    ? ShopSection.Restore.HEAD
                                    : armor ? ShopSection.Restore.WORN : ShopSection.Restore.HAND;
            actions.add(button(target.label, "/" + target.command));
        }
        return DialogStyle.page(
                skin ? "skin" : "shop",
                offer.name() + " · " + (physical ? "实物" : offer.cosmetic().category()),
                body,
                List.of(),
                actions,
                button("返回商店", "/shop back"),
                2);
    }

    /** Render a small, request-only exhibit on either client; never spawn display entities. */
    public static net.minecraft.server.dialog.MultiActionDialog showcaseDialog(
            String name, List<cn.contribution.shop.Cosmetic> items) {
        var body = new ArrayList<DialogBody>();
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
                            DisplayText.of(item.category() + "  ·  " + item.name())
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
            body.add(description("尚未展示小物。解锁后在商店选择展示，同类小物可随时切换。", DialogStyle.MUTED));
        return DialogStyle.page(
                "skin",
                title,
                body,
                List.of(),
                List.of(button("我的称号", "/honor"), button("个人主页", "/profile")),
                button("返回商店", "/shop back"),
                2);
    }

    private static String reviewCommand(ShopOffer offer, int quantity) {
        return "/shop review " + offer.id() + " " + quantity + " " + offer.revision();
    }

    public static void review(CommandSourceStack source, ShopReview review) {
        var player = source.getPlayer();
        if (player == null) return;
        player.openDialog(Holder.direct(DialogStyle.nativeView(reviewDialog(review))));
        UiPage.PREVIEW.sent(player.getUUID(), false);
    }

    static net.minecraft.server.dialog.MultiActionDialog reviewDialog(ShopReview review) {
        var offer = review.offer();
        boolean physical = offer.cosmeticKey() == null;
        var body = new ArrayList<DialogBody>();
        if (review.changed()) body.add(description("商品已更新，请按新内容重新核对", DialogStyle.GOLD));
        body.add(description("#" + offer.id() + "  " + offer.name(), DialogStyle.TEXT));
        body.add(
                DialogStyle.line(
                        offer.price()
                                + " 点 × "
                                + review.quantity()
                                + " 份    合计 "
                                + review.total()
                                + " 点",
                        DialogStyle.GOLD));
        body.add(
                DialogStyle.line(
                        "余额 " + review.balance() + " → " + review.remaining() + " 点",
                        review.remaining() < 0 ? DialogStyle.RED : DialogStyle.TEXT));
        body.add(
                DialogStyle.line(
                        physical
                                ? "共 " + review.items() + " 件。放不下的部分留在待发队列，可用 /shop claim 领取。"
                                : "永久解锁外观，不发放实物。",
                        DialogStyle.MUTED));
        if (!offer.description().isBlank())
            body.add(description(offer.description(), DialogStyle.MUTED));
        if (!review.valid()) body.add(description(review.error(), DialogStyle.RED));
        var actions = new ArrayList<ActionButton>();
        if (physical) {
            if (review.quantity() > 1)
                actions.add(button("减一份", reviewCommand(offer, review.quantity() - 1)));
            if (review.quantity() < 64)
                actions.add(button("加一份", reviewCommand(offer, review.quantity() + 1)));
        }
        if (review.valid())
            actions.add(button("确认支付 " + review.total() + " 点", "/shop confirm " + review.order()));
        if (actions.isEmpty()) actions.add(button("查看商品", "/shop preview " + offer.id()));
        return DialogStyle.page(
                "shop", "核对订单", body, List.of(), actions, button("取消并返回商店", "/shop back"), 2);
    }

    private static ActionButton button(String label, String command) {
        return new ActionButton(
                DialogStyle.action(label),
                Optional.of(new StaticAction(new ClickEvent.RunCommand(command))));
    }
}
