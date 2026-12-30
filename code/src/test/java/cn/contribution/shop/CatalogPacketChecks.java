package cn.contribution.shop;

import cn.contribution.shop.ShopUiNetwork.Snapshot;

import com.google.gson.Gson;

import java.util.List;

public final class CatalogPacketChecks {
    public static void run() {
        var gson = new Gson();
        var offer =
                new ShopOffer(
                        12,
                        "试用",
                        "minecraft:iron_sword",
                        1,
                        123,
                        "<文本> & \"表格\"",
                        true,
                        1,
                        2,
                        "minecraft:iron_sword");
        var data = new Snapshot("catalog", 101, List.of(offer), false, null, "");
        var result = ShopUiNetwork.prepare(data);
        require(
                !result.management()
                        && gson.fromJson(result.payload().json(), Snapshot.class).equals(data),
                "JSON round trip");
        var rich =
                new ShopOffer(
                        41,
                        "试用",
                        "minecraft:paper",
                        1,
                        23,
                        "界".repeat(2048),
                        true,
                        1,
                        3,
                        "minecraft:paper");
        var huge = java.util.Collections.nCopies(190, rich);
        var fallback = ShopUiNetwork.prepare(new Snapshot("catalog", 11, huge, false, null, ""));
        require(
                !fallback.management()
                        && fallback.payload() == null
                        && fallback.snapshot().offers() == huge,
                "reuse original catalog");
        var admin = ShopUiNetwork.prepare(new Snapshot("admin", -1, huge, true, null, ""));
        var compact = gson.fromJson(admin.payload().json(), Snapshot.class);
        require(
                admin.management()
                        && compact.offers().size() == huge.size()
                        && compact.offers().getLast().id() == 41,
                "admin compact");
        require(
                ShopUiNetwork.prepare(
                                        new Snapshot(
                                                "edit",
                                                -1,
                                                List.of(),
                                                true,
                                                rich,
                                                "界".repeat(350000)))
                                .payload()
                        == null,
                "oversized edit blocked");
    }

    private static void require(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
