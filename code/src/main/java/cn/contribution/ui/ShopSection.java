package cn.contribution.ui;

import cn.contribution.shop.ShopOffer;

import java.util.Locale;
import java.util.regex.Pattern;

/** Shared shop filters and actions. Purchase and ownership checks remain server-side. */
public enum ShopSection {
    ALL("全部分类"),
    ANIMATED("动态皮肤"),
    ARMOR("穿戴外观"),
    SKINS("全部皮肤"),
    DISPLAY("展示小物"),
    FUN("趣味实物"),
    ORDINARY("普通实物"),
    PERSONAL("已拥有");

    public static final String SKIN_OWNERSHIP = "转送装备不会转移解锁。每 6000 游戏刻检查双手和穿戴栏，未解锁的外观会被还原。";
    public static final String WING_GUIDE = "请穿上鞘翅或普通添翼胸甲。只换翅膀，保留胸甲外观。";
    public static final String HAT_GUIDE = "请先戴上普通头盔或海龟壳。只替换头部外观，保留原有纹饰数据。";
    public static final String ARMOR_GUIDE = "请穿上头盔、胸甲、护腿或靴子。一次换装所有兼容部位，支持海龟壳和普通添翼胸甲，跳过主题甲与特殊模型。";

    public enum Restore {
        HAND("还原主手外观", "shop restore"),
        HEAD("仅还原头部外观", "shop restore head"),
        WINGS("仅还原鞘翅外观", "shop restore wings"),
        WORN("还原全部穿戴外观", "shop restore worn");

        public final String label;
        public final String command;

        Restore(String label, String command) {
            this.label = label;
            this.command = command;
        }
    }

    private static final ShopSection[] ORDER = values();
    private static final Pattern FUN_MODEL =
            Pattern.compile(
                    "[\\[,]\\s*(?:minecraft:)?item_model\\s*=\\s*['\"]?contribution:(fun/[a-z0-9_./-]+)['\"]?\\s*[,\\]]");
    private final String label;

    ShopSection(String label) {
        this.label = label;
    }

    public String label(boolean management) {
        return this == PERSONAL && management ? "已下架" : label;
    }

    public ShopSection next() {
        return ORDER[(ordinal() + 1) % ORDER.length];
    }

    public static boolean animated(ShopOffer offer) {
        var key = offer.cosmeticKey();
        var cosmetic = offer.cosmetic();
        return (cosmetic != null && cosmetic.modeledHead())
                || key != null
                        && key.startsWith("skin/")
                        && key.startsWith("/atlas_", key.indexOf('/', 5));
    }

    public static boolean fun(ShopOffer offer) {
        return funModel(offer) != null;
    }

    static String funModel(ShopOffer offer) {
        if (offer.cosmeticKey() != null || !offer.itemSpec().contains("contribution:fun/"))
            return null;
        var match = FUN_MODEL.matcher(offer.itemSpec());
        return match.find() ? match.group(1) : null;
    }

    /** Both clients submit a single revision-checked unlock or apply the existing entitlement. */
    public static String cosmeticCommand(ShopOffer offer) {
        if (!offer.owned()) return "shop review " + offer.id() + " 1 " + offer.revision();
        return (!offer.cosmetic().skin() && offer.equipped() ? "shop hide " : "shop equip ")
                + offer.id();
    }

    public static String cosmeticAction(ShopOffer offer) {
        var cosmetic = offer.cosmetic();
        if (cosmetic.wings()) return offer.owned() ? "鞘翅换装" : "永久解锁鞘翅";
        if (cosmetic.hat()) return offer.owned() ? "头部换装" : "永久解锁头饰";
        if (cosmetic.armor()) return offer.owned() ? "穿戴栏换装" : "永久解锁整套";
        if (!offer.owned()) return "永久解锁";
        if (cosmetic.skin()) return "应用到主手";
        return offer.equipped() ? "隐藏小物" : "展示小物";
    }

    public boolean includes(ShopOffer offer, boolean management) {
        return switch (this) {
            case ALL -> true;
            case ANIMATED -> animated(offer);
            case ARMOR -> offer.cosmetic() != null && offer.cosmetic().wearable();
            case SKINS -> offer.cosmeticKey() != null && offer.cosmeticKey().startsWith("skin/");
            case DISPLAY ->
                    offer.cosmeticKey() != null && offer.cosmeticKey().startsWith("vanity/");
            case FUN -> fun(offer);
            case ORDINARY -> offer.cosmeticKey() == null && !fun(offer);
            case PERSONAL -> management ? !offer.listed() : offer.owned();
        };
    }

    /** The caller normalizes the query once when the search text changes. */
    public static boolean matches(ShopOffer offer, String query) {
        if (query.isEmpty()
                || offer.name().toLowerCase(Locale.ROOT).contains(query)
                || offer.itemId().contains(query)
                || Long.toString(offer.id())
                        .equals(query.startsWith("#") ? query.substring(1) : query)
                || (offer.owned() && query.equals("已拥有"))
                || (!offer.listed() && query.equals("已下架"))) return true;
        var cosmetic = offer.cosmetic();
        if (cosmetic == null) return (fun(offer) ? FUN : ORDINARY).label.contains(query);
        return cosmetic.key().contains(query)
                || cosmetic.category().contains(query)
                || (cosmetic.wings() && "翅膀 翼面 添翼 滑翔 wings".contains(query))
                || (cosmetic.hat() && "头盔 帽子 海龟壳".contains(query))
                || (cosmetic.modeledHead() && "立体 动态头盔".contains(query))
                || (cosmetic.armor() && "头盔 胸甲 护腿 靴子 海龟壳 添翼 铠甲".contains(query))
                || (cosmetic.skin() ? SKINS : DISPLAY).label.contains(query)
                || (animated(offer) && ANIMATED.label.contains(query));
    }
}
