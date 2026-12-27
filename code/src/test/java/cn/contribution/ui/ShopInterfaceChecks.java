package cn.contribution.ui;

import cn.contribution.client.ShopLayout;
import cn.contribution.items.FunItems;
import cn.contribution.shop.Cosmetic;
import cn.contribution.shop.ItemStackSpec;
import cn.contribution.shop.ShopCatalog;
import cn.contribution.shop.ShopOffer;
import cn.contribution.shop.ShopSnapshotPayload;
import cn.contribution.shop.ShopUiNetwork;

import com.google.gson.Gson;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.serialization.JsonOps;

import io.netty.buffer.Unpooled;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.dialog.Dialog;
import net.minecraft.server.dialog.MultiActionDialog;
import net.minecraft.server.dialog.body.ItemBody;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Real catalog entries, vanilla dialog codecs and the optional client's wire format. */
final class ShopInterfaceChecks {
    private ShopInterfaceChecks() {}

    static void run(HolderLookup.Provider lookup) throws CommandSyntaxException {
        var offers = new ArrayList<ShopOffer>();
        for (int i = 1; i <= 256; i++)
            offers.add(new ShopOffer(i, "测试实物" + i, "minecraft:apple", 1, 10, "测试", true, i, 1));
        int atlas = -1;
        int armor = -1;
        var suits = new java.util.HashSet<String>();
        var families = new java.util.HashSet<String>();
        for (var cosmetic : Cosmetic.catalog().values()) {
            int index = offers.size();
            var offer =
                    new ShopOffer(
                            index + 1,
                            cosmetic.name(),
                            cosmetic.icon(),
                            1,
                            cosmetic.price(),
                            cosmetic.description(),
                            true,
                            index,
                            1,
                            cosmetic.previewSpec(),
                            cosmetic.key(),
                            false,
                            false);
            offers.add(offer);
            check(
                    ShopSection.SKINS.includes(offer, false) == cosmetic.skin()
                            && ShopSection.ARMOR.includes(offer, false) == cosmetic.wearable()
                            && ShopSection.DISPLAY.includes(offer, false) != cosmetic.skin()
                            && ShopSection.matches(offer, cosmetic.category())
                            && ShopSection.matches(offer, cosmetic.key())
                            && ShopSection.matches(offer, "#" + offer.id()),
                    "catalog filters");
            if (cosmetic.armor()) {
                if (armor < 0) armor = index;
                suits.add(cosmetic.key());
                verifyArmor(lookup, offer);
            } else if (cosmetic.wings()) {
                check(
                        ShopSection.matches(offer, "鞘翅")
                                && ShopSection.matches(offer, "翅膀")
                                && !ShopSection.matches(offer, "头盔")
                                && ShopSection.cosmeticAction(offer).contains("鞘翅"),
                        "wing filter");
            } else if (cosmetic.hat()) {
                check(
                        ShopSection.matches(offer, "帽子")
                                && ShopSection.matches(offer, "海龟壳")
                                && !ShopSection.matches(offer, "护腿")
                                && ShopSection.cosmeticAction(offer).contains("头饰"),
                        "hat filter");
            }
            if (ShopSection.animated(offer)) {
                if (atlas < 0) atlas = index;
                families.add(cosmetic.family());
                check(ShopSection.matches(offer, "动态皮肤"), "animated skin search");
            }
        }
        int toys = offers.size();
        for (var toy : FunItems.catalog()) {
            int index = offers.size();
            var offer =
                    new ShopOffer(
                            index + 1,
                            toy.name(),
                            toy.itemId(),
                            1,
                            toy.price(),
                            toy.description(),
                            true,
                            index,
                            7,
                            toy.spec());
            offers.add(offer);
            check(
                    ShopSection.FUN.includes(offer, false)
                            && !ShopSection.ORDINARY.includes(offer, false)
                            && ShopSection.matches(offer, "趣味"),
                    "fun item is a physical product");
        }
        check(
                ShopSection.ORDINARY.includes(offers.getFirst(), false)
                        && !ShopSection.FUN.includes(offers.getFirst(), false),
                "ordinary product");
        check(
                offers.size() == ShopCatalog.MAX_PRODUCTS
                        && offers.size() == 443
                        && offers.stream().filter(o -> ShopSection.SKINS.includes(o, false)).count()
                                == 161
                        && suits.size() == 14
                        && suits.containsAll(
                                Set.of(
                                        "skin/armor/diver",
                                        "skin/armor/oni",
                                        "skin/armor/rose",
                                        "skin/armor/astral"))
                        && families.size() == 12
                        && offers.stream().filter(ShopSection::animated).count() == 56,
                "161 skins including fourteen sets, six hats and ten elytras, 14 display items,"
                        + " twelve toys and all custom slots");
        int pages = ShopDialogs.pageCount(offers.size());
        check(
                pages == 56 && ShopDialogs.pageCount(0) == 1 && ShopDialogs.pageCount(8) == 1,
                "native page capacity");
        String home = page(offers, 0);
        check(
                home.contains("/contribution ui home")
                        && home.contains("/shop auction")
                        && home.contains("/shop lottery")
                        && home.contains("动态皮肤")
                        && home.contains("/shop page " + (atlas / 8))
                        && home.contains("盔甲套装")
                        && home.contains("立体头饰")
                        && home.contains("鞘翅皮肤")
                        && home.contains("/shop restore wings")
                        && home.contains("/shop page " + (armor / 8))
                        && !home.contains("/shop admin")
                        && home.contains("/shop restore head")
                        && home.contains("/shop restore worn")
                        && home.contains("趣味实物")
                        && home.contains("/shop page " + (toys / 8)),
                "native jumps reflect actual offer order");
        String newSkins = page(offers, atlas / 8);
        check(newSkins.contains("/shop preview " + (atlas + 1)), "new skins open preview");
        check(
                newSkins.contains("contribution.dialog.preview")
                        && newSkins.contains("%2$s")
                        && newSkins.contains("contribution:item/"),
                "vanilla catalog carries a pack sprite and a fallback");
        check(
                page(offers, armor / 8).contains("/shop preview " + (armor + 1)),
                "armor catalog opens a preview before purchase");
        String lastPage = page(offers, pages - 1);
        check(
                lastPage.contains("/shop review " + offers.size() + " 1 7")
                        && !lastPage.contains("下一页")
                        && lastPage.contains("/shop page 0"),
                "last physical item can be purchased");
        check(
                !lastPage.contains("/shop admin") && !lastPage.contains("/shop buy "),
                "native catalog contains neither admin nor direct purchase actions");
        var token = java.util.UUID.randomUUID();
        var offer = offers.getFirst();
        var review = new cn.contribution.shop.ShopReview(token, offer, 3, 100, false, "");
        var confirmation = ShopDialogs.reviewDialog(review);
        var json = Dialog.DIRECT_CODEC.encodeStart(JsonOps.INSTANCE, confirmation).getOrThrow();
        Dialog.DIRECT_CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();
        check(
                json.toString().contains("/shop confirm " + token)
                        && json.toString().contains("/shop back")
                        && json.toString().contains("合计 30 点")
                        && json.toString().contains("100 → 70 点")
                        && json.toString().contains("/shop review 1 2 1")
                        && !json.toString().contains("/shop buy "),
                "native review binds quantity, total and balance");
        var denied =
                ShopDialogs.reviewDialog(
                        new cn.contribution.shop.ShopReview(null, offer, 3, 0, true, "余额不足"));
        check(
                !Dialog.DIRECT_CODEC
                        .encodeStart(JsonOps.INSTANCE, denied)
                        .getOrThrow()
                        .toString()
                        .contains("/shop confirm "),
                "no payment action on invalid review");
        var wire =
                new ShopUiNetwork.Snapshot("review", 100, List.of(), false, null, "", review, null);
        check(
                new Gson()
                        .fromJson(new Gson().toJson(wire), ShopUiNetwork.Snapshot.class)
                        .review()
                        .equals(review),
                "dedicated review metadata");
        var physical =
                ShopDialogs.previewDialog(offer, ItemStackSpec.parse(lookup, offer.itemSpec()));
        check(
                physical.actions().stream()
                        .anyMatch(
                                action -> DialogStyle.command(action).equals("shop review 1 1 1")),
                "physical product details route to review");
        for (int width : new int[] {320, 480, 640, 960}) {
            for (int height : new int[] {240, 270, 360, 720}) {
                var layout = ShopLayout.of(width, height);
                int last = layout.maxScroll(offers.size()) * layout.columns();
                check(
                        last < offers.size()
                                && last + layout.capacity() >= offers.size()
                                && last + layout.capacity() - offers.size() < layout.columns()
                                && layout.maxScroll(layout.capacity()) == 0
                                && layout.maxScroll(0) == 0,
                        "last partial row is reachable on every screen size");
            }
        }
        verifySnapshot(offers);
    }

    private static void verifyArmor(HolderLookup.Provider lookup, ShopOffer offer)
            throws CommandSyntaxException {
        for (String query : List.of("盔甲套装", "头盔", "胸甲", "护腿", "靴子", "海龟壳", "添翼"))
            check(ShopSection.matches(offer, query), "find full set by " + query);
        check(
                ShopSection.animated(offer) == offer.cosmetic().modeledHead()
                        && !ShopSection.PERSONAL.includes(offer, false),
                "unowned armor set");

        var preview = ItemStackSpec.parse(lookup, offer.itemSpec());
        var original = preview.copy();
        var dialog = ShopDialogs.previewDialog(offer, preview);
        var ops = RegistryOps.create(JsonOps.INSTANCE, lookup);
        var json = Dialog.DIRECT_CODEC.encodeStart(ops, dialog).getOrThrow();
        var decoded = (MultiActionDialog) Dialog.DIRECT_CODEC.parse(ops, json).getOrThrow();
        var body = (ItemBody) decoded.common().body().getFirst();
        var model = Identifier.parse("contribution:wardrobe/" + offer.cosmeticKey());
        check(
                body.width() == 16
                        && body.height() == 16
                        && model.equals(body.item().create().get(DataComponents.ITEM_MODEL))
                        && model.equals(preview.get(DataComponents.ITEM_MODEL))
                        && ItemStack.matches(original, preview),
                "both clients preview an intact full-set icon");
        String buy = "shop review " + offer.id() + " 1 " + offer.revision();
        check(
                ShopSection.cosmeticCommand(offer).equals(buy)
                        && json.toString().contains("/" + buy)
                        && json.toString().contains("永久解锁整套")
                        && json.toString().indexOf("/shop try ") >= 0
                        && json.toString().indexOf("/shop try ")
                                < json.toString().indexOf("/" + buy)
                        && json.toString().contains("/shop back")
                        && !json.toString().contains("/shop equip "),
                "one revision-checked unlock buys all four parts");

        var owned =
                new ShopOffer(
                        offer.id(),
                        offer.name(),
                        offer.itemId(),
                        1,
                        offer.price(),
                        "",
                        false,
                        offer.sortOrder(),
                        offer.revision() + 1,
                        offer.itemSpec(),
                        offer.cosmeticKey(),
                        true,
                        false);
        String equipped =
                Dialog.DIRECT_CODEC
                        .encodeStart(ops, ShopDialogs.previewDialog(owned, preview))
                        .getOrThrow()
                        .toString();
        check(
                ShopSection.ARMOR.includes(owned, false)
                        && ShopSection.PERSONAL.includes(owned, false)
                        && ShopSection.PERSONAL.includes(owned, true)
                        && ShopSection.cosmeticCommand(owned).equals("shop equip " + owned.id())
                        && equipped.contains("/shop equip " + owned.id())
                        && equipped.contains("穿戴栏换装")
                        && equipped.contains("头盔、胸甲、护腿或靴子")
                        && equipped.contains("/shop restore worn")
                        && !equipped.contains("主手")
                        && !equipped.contains("/shop buy ")
                        && !equipped.contains("/shop hide "),
                "an owned retired set can still dress the worn outfit and be restored");
    }

    private static String page(List<ShopOffer> offers, int page) {
        var dialog = ShopDialogs.catalogDialog(offers, page, "");
        var json = Dialog.DIRECT_CODEC.encodeStart(JsonOps.INSTANCE, dialog).getOrThrow();
        Dialog.DIRECT_CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();
        var buffer = Unpooled.buffer();
        try {
            Dialog.CONTEXT_FREE_STREAM_CODEC.encode(buffer, dialog);
            check(
                    Dialog.CONTEXT_FREE_STREAM_CODEC.decode(buffer) instanceof MultiActionDialog,
                    "native shop page wire round-trip");
        } finally {
            buffer.release();
        }
        return json.toString();
    }

    private static void verifySnapshot(List<ShopOffer> offers) {
        var snapshot = new ShopUiNetwork.Snapshot("catalog", 500, offers, false, null, "");
        var gson = new Gson();
        String json = gson.toJson(snapshot);
        check(
                ShopSnapshotPayload.fits(json)
                        && ShopSnapshotPayload.fits("a".repeat(350000))
                        && !ShopSnapshotPayload.fits("界".repeat(350000))
                        && !ShopSnapshotPayload.fits("a".repeat(1 << 20)),
                "custom payload budget uses encoded bytes");
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            ShopSnapshotPayload.CODEC.encode(buffer, new ShopSnapshotPayload(json));
            check(buffer.readableBytes() < (1 << 20), "catalog fits a single network packet");
            String received = ShopSnapshotPayload.CODEC.decode(buffer).json();
            check(
                    gson.fromJson(received, ShopUiNetwork.Snapshot.class).equals(snapshot),
                    "every offer survives optional-client encoding");
        } finally {
            buffer.release();
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
