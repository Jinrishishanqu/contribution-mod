package cn.contribution.raid;

import static cn.contribution.raid.RaidFrame.Tone.*;
import static cn.contribution.raid.RaidStore.Action.*;

import cn.contribution.raid.Goods.Type;
import cn.contribution.raid.RaidPages.Page;
import cn.contribution.raid.RaidStore.Action;

import java.util.List;

/** Catalog filtering is a view of one account snapshot. Purchases still use the server revision. */
final class RaidInventoryPages {
    private static final List<Goods> STORE_ITEMS =
            Goods.ALL.stream().filter(g -> g.price > 0).toList();
    private final RaidPages owner;
    private final RaidAccount account;
    private final Type category;

    RaidInventoryPages(RaidPages owner, Type category) {
        this.owner = owner;
        this.account = owner.account;
        this.category = category;
    }

    // Never retain a player's inventory in a shared catalog.
    static List<Goods> listed(Page page, RaidAccount account, Type category) {
        List<Goods> candidates =
                switch (page) {
                    case ATLAS, STOCK -> Goods.ALL;
                    case STORE, KIT -> STORE_ITEMS;
                    default -> throw new IllegalArgumentException("Not a catalog");
                };
        boolean ownedOnly = page == Page.STOCK || page == Page.KIT;
        if (category == null && !ownedOnly) return candidates;
        return candidates.stream()
                .filter(
                        g ->
                                (category == null || g.type == category)
                                        && (!ownedOnly || account.count(g) > 0))
                .toList();
    }

    private void filter(Page page, int index) {
        var b = owner.base(page, "筛选分类", page.title + " · 选择后从该分类的第一页开始");
        b.card(
                "hopper",
                "全部",
                "清除分类限制",
                category == null ? JADE : NORMAL,
                () -> owner.show(page, 0));
        var types = Type.values();
        var count = new int[types.length];
        var first = new Goods[types.length];
        for (var item : listed(page, account, null)) {
            int i = item.type.ordinal();
            if (count[i]++ == 0) first[i] = item;
        }
        for (var t : types) {
            int i = t.ordinal();
            if (count[i] == 0) continue;
            b.card(
                    first[i].icon,
                    t.name,
                    count[i] + " 种",
                    t == category ? JADE : NORMAL,
                    () -> new RaidInventoryPages(owner, t).items(page, 0));
        }
        b.back(() -> items(page, index));
        b.send();
    }

    void items(Page page, int requested) {
        var all = listed(page, account, category);
        if (all.isEmpty() && category != null) {
            owner.show(page, 0);
            return;
        }
        int pages = Math.max(1, (all.size() + RaidBoard.PAGE_SIZE - 1) / RaidBoard.PAGE_SIZE);
        int offset = Math.clamp(requested, 0, pages - 1);
        String hint =
                switch (page) {
                    case KIT -> "已选 " + account.kit().title();
                    case STORE -> "战备点购物 · 结算前可核对价格";
                    case STOCK -> "零件可售 " + account.resale() + " · 批量回收会保留装备和纪念品";
                    default ->
                            "已发现 "
                                    + account.collected().size()
                                    + " / "
                                    + Goods.ALL.size()
                                    + " · 出售后仍保留记录";
                };
        var b =
                owner.base(
                        page,
                        page.title
                                + (category == null ? "" : " · " + category.name)
                                + "  "
                                + (offset + 1)
                                + "/"
                                + pages,
                        hint);
        if (all.isEmpty()) {
            b.card("bundle", "免费巡检包", "无库存也能出击", JADE, owner::ready, "短剑、弓、箭、护具、药包、拆障短斧、指南针");
            b.card("gold_ingot", "前往补给", "战备点购买并配装", GOLD, () -> items(Page.STORE, 0));
        }
        for (int i = offset * RaidBoard.PAGE_SIZE;
                i < Math.min(all.size(), (offset + 1) * RaidBoard.PAGE_SIZE);
                i++) {
            var g = all.get(i);
            boolean wearing = account.kit().items().contains(g);
            String sub =
                    switch (page) {
                        case STORE -> g.price + " 战备 · 库存 " + account.count(g);
                        case ATLAS ->
                                account.collected().contains(g)
                                        ? "已发现 · " + g.type.name
                                        : "未发现 · " + g.type.name;
                        case STOCK -> "库存 " + account.count(g) + " · 可售 " + g.sale + "/件";
                        default -> (wearing ? "已选 · " : "") + g.type.name + " ×" + account.count(g);
                    };
            var color =
                    wearing
                            ? JADE
                            : page == Page.ATLAS && !account.collected().contains(g)
                                    ? QUIET
                                    : page == Page.STORE ? GOLD : NORMAL;
            b.card(
                    g.icon,
                    g.title,
                    sub,
                    color,
                    () -> detail(page, offset, g),
                    g.use,
                    RaidMission.source(g),
                    "点击查看详情");
        }
        if (offset > 0) b.add(46, "arrow", "上一页", "", NORMAL, false, () -> items(page, offset - 1));
        if (offset + 1 < pages)
            b.add(52, "arrow", "下一页", "", NORMAL, false, () -> items(page, offset + 1));
        b.back(owner::home);
        if (page != Page.KIT)
            b.secondary(
                    "hopper",
                    "筛选分类",
                    category == null ? "全部" : category.name,
                    () -> filter(page, offset));
        if (page == Page.STORE)
            b.primary(
                    "emerald",
                    "兑换战备",
                    account.exchanged() ? "本周已兑换" : "2 贡献 → 200 战备",
                    () -> confirm(page, offset, EXCHANGE, null));
        else if (page == Page.STOCK && account.resale() > 0)
            b.primary(
                    "gold_nugget",
                    "出售全部零件",
                    "+" + account.resale() + " 战备",
                    () -> confirm(page, offset, LIQUIDATE, null));
        else if (page == Page.KIT) {
            b.primary(
                    "stone_sword", "使用免费包", "卸下所有配装，不消耗库存", () -> apply(page, offset, FREE, null));
            b.secondary("lodestone", "准备出发", "核对配装", owner::ready);
        }
        b.send();
    }

    private void detail(Page page, int offset, Goods g) {
        var b =
                owner.base(
                        page, "物资详情", g.title + " · " + g.type.name + " · 库存 " + account.count(g));
        b.info(g.icon, g.title, g.use);
        if (g.type == Goods.Type.TOOL) {
            b.info(
                    "bundle",
                    g.cooldownSeconds() > 0 ? "异能 · 可重复使用" : "消耗品",
                    g.cooldownSeconds() > 0 ? "右键施放 · 成功撤离后保留" : "生效时消耗一件，未用可带出",
                    "从木桶搜到的道具可在携行袋中临时装备到第 6 格");
        }
        b.info("gold_nugget", "出售单价", g.sale + " 战备点");
        b.info("book", "取得方法", RaidMission.source(g), "成功撤离后入库，出售后保留发现记录");
        b.back(() -> items(page, offset));
        if (page == Page.STORE) {
            b.primary(
                    "gold_ingot",
                    "购买一件",
                    "−" + g.price + " 战备",
                    () -> confirm(page, offset, BUY, g));
            if (account.count(g) > 0)
                b.secondary(
                        "bundle",
                        "前往配装",
                        g.title,
                        () -> new RaidInventoryPages(owner, null).detail(Page.KIT, 0, g));
        } else {
            if (g.price > 0 && account.count(g) > 0) {
                boolean active = account.kit().items().contains(g);
                b.primary(
                        "bundle",
                        active ? "卸下" : "带入下局",
                        g.title,
                        () -> apply(page, offset, EQUIP, g));
            }
            if (account.count(g) > 0)
                b.secondary(
                        "gold_nugget",
                        "出售一件",
                        "+" + g.sale + " 战备",
                        () -> confirm(page, offset, SELL, g));
            else if (g.price > 0)
                b.secondary("gold_ingot", "查看补给", g.price + " 战备", () -> detail(Page.STORE, 0, g));
        }
        b.send();
    }

    private void confirm(Page page, int index, Action action, Goods g) {
        String label =
                switch (action) {
                    case BUY -> "购买 " + g.title;
                    case SELL -> "出售 " + g.title;
                    case LIQUIDATE -> "出售全部零件";
                    case EXCHANGE -> "贡献兑换战备点";
                    default -> throw new IllegalArgumentException();
                };
        int change =
                switch (action) {
                    case BUY -> -g.price;
                    case SELL -> g.sale;
                    case LIQUIDATE -> account.resale();
                    default -> RaidStore.EXCHANGE_VALUE;
                };
        boolean exchange = action == EXCHANGE;
        var b = owner.base(page, "核对交易", label);
        b.info(
                g == null ? "emerald" : g.icon,
                label,
                exchange ? "仅限每周一次，不能换回贡献" : g == null ? "不动装备和纪念品" : "数量 1 · " + g.use);
        b.info(
                "gold_ingot",
                "战备点",
                account.credits() + " → " + ((long) account.credits() + change));
        if (exchange)
            b.info(
                    "emerald",
                    "贡献值",
                    account.balance() + " → " + (account.balance() - RaidStore.EXCHANGE_COST));
        b.back(
                () -> {
                    if (g == null) items(page, index);
                    else detail(page, index, g);
                });
        String block =
                exchange && account.exchanged()
                        ? "本周已兑换"
                        : exchange && account.balance() < RaidStore.EXCHANGE_COST
                                ? "贡献余额不足"
                                : (long) account.credits() + change < 0 ? "战备点不足" : "";
        if (!block.isEmpty()) b.add(49, "barrier", block, "交易不可用", WARN, false, null);
        else b.primary("lime_concrete", "确认交易", label, () -> apply(page, index, action, g));
        b.send();
    }

    private void apply(Page page, int index, Action action, Goods g) {
        owner.engine.order(
                owner.player,
                account,
                action,
                g,
                result -> {
                    RaidEngine.tell(owner.player, result.message());
                    var next =
                            new RaidInventoryPages(
                                    new RaidPages(
                                            owner.ui,
                                            owner.player,
                                            result.account(),
                                            owner.vanilla),
                                    category);
                    if (result.ok() && action == BUY) next.detail(Page.STORE, index, g);
                    else next.items(page, index);
                });
    }
}
