package cn.contribution.client;

import cn.contribution.shop.ShopOffer;
import cn.contribution.ui.ShopSection;

/** These estimates and layouts do not require a game window or account. */
public final class ShopPreviewChecks {
    private ShopPreviewChecks() {}

    private static void drag() {
        var rotation = new PreviewRotation(true);
        check(rotation.spinning(), "automatic preview");
        rotation.press(320.5, 120.25);
        rotation.move(270.5, 160.25);
        check(
                !rotation.spinning()
                        && rotation.dragging()
                        && rotation.yaw(.5f) == 60
                        && rotation.pitch() == 30,
                "both axes from absolute GUI coordinates");
        rotation.move(270.5, 160.25);
        check(rotation.yaw(0) == 60 && rotation.pitch() == 30, "move and drag do not double apply");
        rotation.move(270.5, -80);
        check(rotation.pitch() == -60, "out-of-stage drag clamps pitch");
        rotation.release();
        rotation.tick();
        rotation.move(345, 250);
        check(rotation.yaw(0) == 60 && rotation.pitch() == -60, "release stops manual motion");
        rotation.press(345, 250);
        rotation.move(295, 500);
        check(rotation.yaw(0) == 140 && rotation.pitch() == 60, "second drag preserves heading");
        rotation.face(180);
        check(
                rotation.facing(180) && !rotation.dragging() && rotation.pitch() == 0,
                "preset levels model");
        rotation.toggle();
        rotation.tick();
        check(rotation.spinning() && rotation.yaw(0) > 180, "automatic rotation resumes");
        rotation.reset();
        check(rotation.facing(-20), "headwear reset");
        var tool = new PreviewRotation(false);
        tool.reset();
        check(tool.facing(-90), "side-on tool reset");
    }

    public static void run() {
        drag();
        var cache = new PreviewCache<Object>(2);
        var hot = cache.get("a", key -> new Object());
        var cold = cache.get("b", key -> new Object());
        check(cache.get("a", key -> new Object()) == hot, "preview hit");
        cache.get("c", key -> new Object());
        check(
                cache.get("a", key -> new Object()) == hot
                        && cache.get("b", key -> new Object()) != cold,
                "only the oldest preview is evicted");
        cache.clear();
        check(cache.get("a", key -> new Object()) != hot, "disconnect clears previews");
        ShopOffer goods = new ShopOffer(1, "普通物品", "minecraft:torch", 36, 10, "", true, 1, 3);
        var q = ShopQuote.estimate(goods, 640, "64");
        check(
                q.valid()
                        && q.quantity() == 64
                        && q.items() == 2304
                        && q.total() == 640
                        && q.remaining() == 0,
                "exact purchase limits");
        for (String invalid : new String[] {"", "0", "-1", "65", "a", "2147483648"})
            check(!ShopQuote.estimate(goods, 640, invalid).valid(), "invalid quantity");
        check(!ShopQuote.estimate(goods, 639, "64").valid(), "insufficient funds");
        check(!ShopQuote.estimate(goods, -1, "1").valid(), "unknown balance");
        ShopOffer full = new ShopOffer(2, "整组", "minecraft:torch", 64, 10, "", true, 1, 3);
        check(!ShopQuote.estimate(full, 1000, "37").valid(), "too many items");
        ShopOffer costly =
                new ShopOffer(3, "高价", "minecraft:torch", 1, Integer.MAX_VALUE, "", true, 1, 3);
        q = ShopQuote.estimate(costly, Integer.MAX_VALUE, "2");
        check(!q.valid() && q.total() == 2L * Integer.MAX_VALUE, "no cost overflow");
        ShopOffer skin =
                new ShopOffer(
                        4,
                        "外观",
                        "minecraft:diamond_helmet",
                        1,
                        150,
                        "",
                        true,
                        1,
                        3,
                        "minecraft:diamond_helmet",
                        "skin/armor/diver",
                        false,
                        false);
        q = ShopQuote.estimate(skin, 200, "64");
        check(
                q.valid() && q.quantity() == 1 && q.remaining() == 50,
                "hidden quantity never affects cosmetics");
        for (int w : new int[] {320, 363, 364, 426, 480, 499, 500, 501, 640, 854, 960, 1920}) {
            for (int h : new int[] {240, 270, 338, 480, 1080}) {
                ShopLayout l = ShopLayout.of(w, h);
                var footer = l.footer();
                check(
                        footer.y() + 20 == h - 9
                                && footer.left() == l.left()
                                && footer.nextX() + footer.width() == l.right()
                                && footer.previousX() + footer.width() + 4 == footer.nextX()
                                && footer.available() >= 6 * 28 + 6,
                        "fixed refresh and paging slots leave room for all six shortcuts");
                check(
                        l.actionX() >= l.detailLeft() + 29 + 23 + 4
                                && l.actionWidth() >= 62
                                && l.actionX() + l.actionWidth() == l.right() - 6,
                        "quantity, try-on and permanent unlock targets cannot overlap");
                for (int count :
                        new int[] {
                            0, 1, l.capacity(), l.capacity() + 1, 161, 177, 187, 417, 433, 443
                        }) {
                    int last = l.maxScroll(count);
                    int current = 0;
                    while (current < last) {
                        int next = l.pageScroll(current, count, 1);
                        check(
                                next > current
                                        && next <= last
                                        && l.pageScroll(next, count, -1) == current,
                                "paging forward and back restores the grid, including partial final"
                                        + " pages");
                        current = next;
                    }
                    check(
                            l.pageScroll(0, count, -1) == 0 && l.pageScroll(last, count, 1) == last,
                            "page edges stay in place");
                }
                check(
                        l.catalogLeft() == l.columnX(0) && l.gridRight() + 10 <= l.detailLeft(),
                        "catalog bounds");
                check(l.sidebar() == (w >= 500), "collapsed categories");
                if (l.sidebar()) {
                    check(
                            l.catalogLeft() >= l.left() + 80 && l.categoryStride() >= 18,
                            "category targets");
                    check(
                            ShopLayout.TOP + ShopSection.values().length * l.categoryStride()
                                    <= l.bottom(),
                            "category height");
                }
                check(
                        l.columns() >= 2
                                && l.rows() >= 2
                                && l.cardWidth() >= 80
                                && l.cardHeight() >= 60,
                        "small screen grid");
                check(
                        l.descriptionRows() >= 2
                                && l.descriptionY() + l.descriptionRows() * 11 < l.actionY(),
                        "usable detail text");
            }
        }
    }

    private static void check(boolean value, String detail) {
        if (!value) throw new AssertionError(detail);
    }
}
