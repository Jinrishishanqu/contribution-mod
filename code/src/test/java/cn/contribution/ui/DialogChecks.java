package cn.contribution.ui;

import cn.contribution.items.FunItems;
import cn.contribution.shop.Cosmetic;
import cn.contribution.shop.ShopOffer;
import cn.contribution.stock.StockChart;
import cn.contribution.stock.StockView;
import cn.contribution.task.TaskGoal;

import com.google.gson.Gson;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;

import io.netty.buffer.Unpooled;

import net.minecraft.SharedConstants;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.ObjectContents;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.chat.contents.objects.AtlasSprite;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.dialog.Dialog;
import net.minecraft.server.dialog.MultiActionDialog;
import net.minecraft.server.dialog.action.StaticAction;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Items;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;

/** Verifies the actual production builder against vanilla's JSON and network codecs. */
public final class DialogChecks {
    private static void checkShopRequests() {
        var requests = new ShopRequests();
        var first = new java.util.UUID(0, 1);
        var second = new java.util.UUID(0, 2);
        long catalog = requests.begin(first);
        requests.rememberPage(first, 15);
        long parallel = requests.begin(second);
        long preview = requests.begin(first);
        if (requests.page(first) != 15
                || requests.page(second) != 0
                || requests.current(first, catalog)
                || !requests.current(first, preview)
                || !requests.current(second, parallel)
                || requests.current(second, preview))
            throw new AssertionError("Only the latest shop navigation for each player can open");
        requests.forget(first);
        long rejoined = requests.begin(first);
        if (requests.page(first) != 0
                || requests.current(first, preview)
                || !requests.current(first, rejoined)
                || !requests.current(second, parallel))
            throw new AssertionError("Shop replies from a previous login must expire");
        requests.clear();
        long reopened = requests.begin(first);
        if (requests.current(second, parallel)
                || requests.current(first, rejoined)
                || !requests.current(first, reopened))
            throw new AssertionError("Shop requests must not survive a server restart");
    }

    public static void main(String[] args) throws Exception {
        checkShopRequests();
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        cn.contribution.runtime.PlayerSessionsChecks.run();
        var lookup =
                net.minecraft.data.registries.VanillaRegistries.createReloadableLookup(
                        net.minecraft.data.registries.VanillaRegistries.createWorldLookup());
        net.minecraft.core.registries.BuiltInRegistries.DATA_COMPONENT_INITIALIZERS
                .build(lookup)
                .forEach(
                        net.minecraft.core.component.DataComponentInitializers.PendingComponents
                                ::apply);
        previewSprites();
        ShopInterfaceChecks.run(lookup);
        cn.contribution.shop.CatalogPacketChecks.run();
        cn.contribution.stock.StockPacketChecks.run();
        if (!new ContributionSnapshotPayload("界".repeat(65535)).fits()
                || new ContributionSnapshotPayload("a".repeat(65536)).fits())
            throw new AssertionError("Contribution codec limits");
        ActivityReceiptViewChecks.run();
        checkHomeLayouts();
        cn.contribution.client.AccountLayoutChecks.run();
        cn.contribution.client.ShopPreviewChecks.run();
        cn.contribution.client.PageLayoutChecks.run();
        checkNativeStyle();
        DialogNavigationChecks.run();
        var dialog =
                ContributionDialogs.create(
                        "贡献值系统",
                        List.of("余额：123", "行业建设度与繁荣度"),
                        List.of(
                                ContributionDialogs.input("amount", "数量", "1", 11),
                                ContributionDialogs.input("reason", "原因", "测试", 64)),
                        List.of(
                                ContributionDialogs.button("首页", "home"),
                                ContributionDialogs.template(
                                        "确认",
                                        "contribution ui prepare"
                                                + " 00000000-0000-0000-0000-000000000001 $(amount)"
                                                + " $(reason)")));
        var json = Dialog.DIRECT_CODEC.encodeStart(JsonOps.INSTANCE, dialog).getOrThrow();
        Dialog.DIRECT_CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();
        var buffer = Unpooled.buffer();
        try {
            Dialog.CONTEXT_FREE_STREAM_CODEC.encode(buffer, dialog);
            var decoded = Dialog.CONTEXT_FREE_STREAM_CODEC.decode(buffer);
            if (!decoded.common().title().getString().equals("  贡献值系统"))
                throw new AssertionError("Dialog title round-trip");
            if (!(decoded instanceof MultiActionDialog page)
                    || !page.actions().getFirst().button().label().getString().strip().equals("首页")
                    || page.actions().stream().anyMatch(action -> action.button().width() != 137)
                    || page.exitAction().orElseThrow().button().width() != 137)
                throw new AssertionError("Native actions keep their caption and width on the wire");
        } finally {
            buffer.release();
        }
        stockNavigation();
        StockPreviewChecks.run();
        var market =
                new StockView.Market(
                        8,
                        8000,
                        List.of(),
                        8,
                        8000,
                        true,
                        163,
                        java.util.Map.of("科技魔法", new StockView.Sector(7, 42, 3, 19, true, 4)));
        var marketCopy = new Gson().fromJson(new Gson().toJson(market), StockView.Market.class);
        if (!marketCopy.equals(market))
            throw new AssertionError("Stock sector snapshot round-trip");
        var lines = StockBriefing.sectors(marketCopy);
        for (var industry : cn.contribution.industry.BuiltInIndustry.values()) {
            if (lines.stream().filter(line -> line.startsWith(industry.displayName())).count() != 1)
                throw new AssertionError("Every sector listed once");
        }
        if (lines.stream().noneMatch(line -> line.contains("163/300"))
                || lines.stream()
                        .noneMatch(
                                line ->
                                        line.contains("42 分")
                                                && line.contains("扶持")
                                                && line.contains("3 人"))
                || !StockBriefing.marketState(8, 8, 8000).equals("全天交易")
                || !StockBriefing.marketState(8, 9, 1999).equals("全天交易")
                || !StockBriefing.marketState(8, 9, 2000).equals("等待日结")
                || !StockBriefing.quote(20, 1, false).contains("卖得 19")
                || !StockBriefing.quote(25, 3, true).equals("卖得 73 · 费 2"))
            throw new AssertionError("Stock dashboard labels and exact fee estimate");
        for (boolean client : new boolean[] {false, true}) {
            var sectorDialog = StockDialogs.sectorDialog(market, client);
            var sectorJson =
                    Dialog.DIRECT_CODEC.encodeStart(JsonOps.INSTANCE, sectorDialog).getOrThrow();
            Dialog.DIRECT_CODEC.parse(JsonOps.INSTANCE, sectorJson).getOrThrow();
            if (!sectorJson.toString().contains("/stock sectors")
                    || !client && !sectorJson.toString().contains("/stock browse name all"))
                throw new AssertionError("Stock sectors dialog navigation");
            var sectorBytes = Unpooled.buffer();
            try {
                Dialog.CONTEXT_FREE_STREAM_CODEC.encode(sectorBytes, sectorDialog);
                Dialog.CONTEXT_FREE_STREAM_CODEC.decode(sectorBytes);
            } finally {
                sectorBytes.release();
            }
        }
        var chartLines =
                StockChart.draw(
                        List.of(
                                new StockView.PricePoint(2, 100),
                                new StockView.PricePoint(3, 150),
                                new StockView.PricePoint(4, 120)));
        var stockDialog =
                ContributionDialogs.create(
                        "股票股价曲线",
                        chartLines,
                        List.of(ContributionDialogs.input("quantity", "交易股数", "1", 5)),
                        List.of(
                                ContributionDialogs.template(
                                        "买入", "contribution stock buy 1 $(quantity)")));
        var stockJson = Dialog.DIRECT_CODEC.encodeStart(JsonOps.INSTANCE, stockDialog).getOrThrow();
        Dialog.DIRECT_CODEC.parse(JsonOps.INSTANCE, stockJson).getOrThrow();
        var chartBuffer = Unpooled.buffer();
        try {
            Dialog.CONTEXT_FREE_STREAM_CODEC.encode(chartBuffer, stockDialog);
            Dialog.CONTEXT_FREE_STREAM_CODEC.decode(chartBuffer);
        } finally {
            chartBuffer.release();
        }
        var backDialog =
                ContributionDialogs.create(
                        "子页面",
                        List.of(),
                        List.of(),
                        List.of(ContributionDialogs.button("刷新", "account self")),
                        true);
        if (!(backDialog.onCancel().orElseThrow() instanceof StaticAction action)
                || !(action.value() instanceof ClickEvent.RunCommand command)
                || !command.command().equals("/contribution ui back")) {
            throw new AssertionError("Escape must invoke previous-page action");
        }
        String header =
                DialogTable.row(
                        new int[] {10, 12, 12},
                        new boolean[] {false, true, true},
                        "行业",
                        "当日",
                        "总建设度");
        String first =
                DialogTable.row(
                        new int[] {10, 12, 12},
                        new boolean[] {false, true, true},
                        "土建园林",
                        "17",
                        "23805");
        String second =
                DialogTable.row(
                        new int[] {10, 12, 12},
                        new boolean[] {false, true, true},
                        "能源化工",
                        "0",
                        "200000");
        if (DialogTable.displayWidth(header) != DialogTable.displayWidth(first)
                || DialogTable.displayWidth(first) != DialogTable.displayWidth(second)
                || !LedgerDisplay.time(
                                Instant.parse("2026-10-02T07:39:28Z"), ZoneId.of("Asia/Shanghai"))
                        .equals("2026-10-02 15:39:28")
                || !LedgerDisplay.shortTime(
                                Instant.parse("2026-10-02T07:39:28Z"), ZoneId.of("Asia/Shanghai"))
                        .equals("10-02 15:39")) {
            throw new AssertionError("Aligned columns or local ledger time");
        }
        var table =
                ContributionDialogs.createTable(
                        "行业表",
                        List.of(header, first, second),
                        List.of(),
                        List.of(ContributionDialogs.button("首页", "home")),
                        false);
        Dialog.DIRECT_CODEC
                .parse(
                        JsonOps.INSTANCE,
                        Dialog.DIRECT_CODEC.encodeStart(JsonOps.INSTANCE, table).getOrThrow())
                .getOrThrow();
        var tableBuffer = Unpooled.buffer();
        try {
            Dialog.CONTEXT_FREE_STREAM_CODEC.encode(tableBuffer, table);
            Dialog.CONTEXT_FREE_STREAM_CODEC.decode(tableBuffer);
        } finally {
            tableBuffer.release();
        }
        var uiSnapshot =
                new ContributionUiNetwork.Snapshot(
                        "管理员",
                        "admin",
                        List.of(),
                        List.of(),
                        List.of(
                                new ContributionUiNetwork.Action(
                                        "查询", "contribution ui account $(target)")),
                        "玩家查询",
                        List.of(new ContributionUiNetwork.Field("target", "玩家名称或 UUID", "", 64)),
                        List.of());
        var decodedUi =
                new Gson()
                        .fromJson(
                                new Gson().toJson(uiSnapshot),
                                ContributionUiNetwork.Snapshot.class);
        if (decodedUi.fields().size() != 1
                || !decodedUi.actions().getFirst().command().contains("$(target)"))
            throw new AssertionError("Optional client form snapshot round-trip");
        var shopSnapshot =
                new cn.contribution.shop.ShopUiNetwork.Snapshot(
                        "edit",
                        -1,
                        List.of(),
                        true,
                        new cn.contribution.shop.ShopOffer(
                                4, "商品", "minecraft:apple", 1, 20, "描述", false, 3, 5),
                        "");
        var decodedShop =
                new Gson()
                        .fromJson(
                                new Gson().toJson(shopSnapshot),
                                cn.contribution.shop.ShopUiNetwork.Snapshot.class);
        if (!decodedShop.editing().equals(shopSnapshot.editing()))
            throw new AssertionError("Shop editor metadata round-trip");
        var dispatcher =
                new com.mojang.brigadier.CommandDispatcher<
                        net.minecraft.commands.CommandSourceStack>();
        dispatcher.register(
                cn.contribution.command.ShopCommands.root(
                        net.minecraft.commands.CommandBuildContext.simple(
                                lookup, net.minecraft.world.flag.FeatureFlags.DEFAULT_FLAGS)));
        var source =
                new net.minecraft.commands.CommandSourceStack(
                        net.minecraft.commands.CommandSource.NULL,
                        net.minecraft.world.phys.Vec3.ZERO,
                        net.minecraft.world.phys.Vec2.ZERO,
                        null,
                        net.minecraft.server.permissions.PermissionSet.ALL_PERMISSIONS,
                        net.minecraft.network.chat.Component.literal("test"),
                        null);
        for (String input :
                List.of(
                        "shop put_on minecraft:diamond \"测试礼包\" 4 100 建设者精选礼包",
                        "shop put_on item"
                            + " minecraft:wooden_sword[item_model='contribution:weapon_skin/sword',item_name='未定型剑']"
                            + " \"剑皮肤\" 1 100",
                        "shop put_on hand_item \"自定义手持物品\" 1 100 手持快照",
                        "shop modify 4 - - 35",
                        "shop modify 4 - - - \"\"",
                        "shop take_off 4",
                        "shop preview 409",
                        "shop buy 409 1 7",
                        "shop equip 409",
                        "shop restore",
                        "shop page 51",
                        "shop admin publish minecraft:apple \"中文商品\" 3 20 -3 true \"描述正文\"",
                        "shop admin save 4 0 minecraft:apple \"中文商品\" 3 20 -3 false \"含 空格 描述\"",
                        "shop buy 4 1 0")) {
            var parsed = dispatcher.parse(input, source);
            if (parsed.getReader().canRead() || parsed.getContext().getCommand() == null)
                throw new AssertionError(
                        "Shop command grammar: " + input + " " + parsed.getExceptions());
        }
        var navigation = new ContributionNavigation();
        navigation.visit("history self -");
        navigation.visit("history self 00000000-0000-0000-0000-000000000001");
        if (!navigation
                .previous("history self 00000000-0000-0000-0000-000000000001")
                .equals("history self -")) throw new AssertionError("Pagination previous page");
        for (String request :
                List.of("history self -", "history self 00000000-0000-0000-0000-000000000001")) {
            if (!ContributionNavigation.parent(request).equals("account self"))
                throw new AssertionError("Cursor became Escape parent");
        }
        if (!ContributionNavigation.parent("history * -").equals("admin")
                || !ContributionNavigation.parent("account tester").equals("admin")
                || !ContributionNavigation.parent("admin_search test").equals("home")
                || !ContributionNavigation.parent("home").equals("close"))
            throw new AssertionError("Hierarchy is not rooted");
        var controls = ContributionUiNetwork.withNavigation(uiSnapshot);
        if (controls.actions().stream()
                        .noneMatch(control -> control.command().equals("contribution ui close"))
                || controls.actions().stream()
                                .filter(control -> control.command().equals("contribution ui back"))
                                .count()
                        != 1) throw new AssertionError("Single parent and explicit close");
        System.out.println(
                "DIALOG_CODEC_PASS: native codecs, component shop commands, hierarchy and"
                        + " pagination independence");
    }

    private static String stockPageJson(Dialog page) {
        var json = Dialog.DIRECT_CODEC.encodeStart(JsonOps.INSTANCE, page).getOrThrow();
        Dialog.DIRECT_CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();
        var bytes = Unpooled.buffer();
        try {
            Dialog.CONTEXT_FREE_STREAM_CODEC.encode(bytes, page);
            var copy = Dialog.CONTEXT_FREE_STREAM_CODEC.decode(bytes);
            if (!copy.common().title().getString().equals(page.common().title().getString()))
                throw new AssertionError("Stock page title changed on wire");
            return json.toString();
        } finally {
            bytes.release();
        }
    }

    private static void stockNavigation() {
        var rows = new java.util.ArrayList<StockView.Listing>();
        for (int i = 1; i <= 18; i++)
            rows.add(
                    new StockView.Listing(
                            i,
                            "minecraft:test_" + i,
                            "公司" + i,
                            i == 1 ? "科技魔法" : "采矿冶金",
                            24 + i,
                            25,
                            "ACTIVE",
                            i == 1 ? 3 : 0,
                            2));
        var market = new StockView.Market(8, 8000, rows, 8, 8000, true, 203, java.util.Map.of());
        var holding = new StockView.PositionInfo(3, 63, 4, 8, 25, 6);
        var account = new StockView.Portfolio(127, 75, 63, 12, 6, java.util.Map.of(1L, holding));
        var order = new cn.contribution.stock.StockOrder(8, 127, 203, 75, 75, 0, 5, 3, "", "");
        var session = new StockDialogSession();
        session.dashboard =
                new StockView.Dashboard(
                        market,
                        java.util.Map.of(),
                        java.util.Map.of(),
                        account,
                        java.util.Map.of(),
                        List.of(),
                        java.util.Map.of(1L, order));
        session.sort = "price";
        session.page = 1;
        var page = stockPageJson(StockDialogLists.market(session));
        String prefix = session.version + " ";
        if (!page.contains("2 / 3")
                || !page.contains(prefix + "detail 10")
                || session.parse(prefix + "detail 11") != null
                || session.parse(prefix + "detail 10") == null
                || session.parse(prefix + "page 0") == null
                || session.parse(prefix + "page 3") != null
                || session.parse(prefix + "sort owned") != null
                || session.parse(prefix + "find 科技魔法") == null
                || session.parse(prefix + "find " + "长".repeat(65)) != null
                || session.parse(prefix + "find hello\nworld") != null)
            throw new AssertionError(
                    "Vanilla market must expose only eight visible stocks and current controls");
        session.advance();
        if (session.parse(prefix + "page 0") != null)
            throw new AssertionError("Old page command accepted");
        stockPageJson(StockDialogLists.sort(session));
        if (session.parse(session.version + " sort owned") == null)
            throw new AssertionError("Missing ownership sort");
        for (String term : List.of("科技魔法", "1", "#1", "公司18", "TEST_18")) {
            session.search(term);
            if (StockDialogLists.filtered(session).size() != 1
                    || session.page != 0
                    || !session.sort.equals("price"))
                throw new AssertionError("Stock filter " + term);
        }
        session.search("all");
        if (StockDialogLists.filtered(session).size() != 18)
            throw new AssertionError("Clear market filter");
        session.search("采矿");
        session.page = 1;
        session.advance();
        session.holdings = true;
        var owned = stockPageJson(StockDialogLists.holdings(session));
        if (!owned.contains("可卖 3")
                || !owned.contains("盈亏 +12")
                || session.page != 1
                || !session.filter.equals("采矿")
                || !session.sort.equals("price"))
            throw new AssertionError(
                    "Portfolio must preserve the market view and show sellable quantity");
        var history = List.of(new StockView.PricePoint(7, 24), new StockView.PricePoint(8, 25));
        var range = new StockView.PriceRange(25, 24);
        session.detail =
                new StockView.Detail(
                        rows.getFirst(),
                        history,
                        360,
                        range,
                        holding,
                        java.util.Map.of(),
                        1,
                        24,
                        order);
        session.advance();
        var detail = stockPageJson(StockDialogOrders.detail(session, ""));
        if (!detail.contains("可买 5 股")
                || !detail.contains("可卖 3 股")
                || !detail.contains("返回持仓")
                || detail.contains("/stock order")
                || detail.contains("stock buy ")
                || detail.contains("stock sell ")
                || !detail.contains("buy $(quantity)")
                || !detail.contains("sell $(quantity)"))
            throw new AssertionError("Detail must open a review without trading");
        for (String invalid : List.of("", "0", "-1", "1 2", "１２", "10001", "99999999999", "1.9")) {
            if (StockDialogSession.shares(invalid) != 0)
                throw new AssertionError("Quantity accepted: " + invalid);
        }
        if (StockDialogSession.shares("10000") != 10000 || StockDialogSession.shares("003") != 3)
            throw new AssertionError("Valid stock quantity rejected");
        session.quantity = 3;
        session.advance();
        var sale = stockPageJson(StockDialogOrders.review(session, false, false));
        if (!sale.contains("/stock order sell 1 3 25 8")
                || !sale.contains("手续费 2")
                || !sale.contains("净得 73")
                || !sale.contains("余额 127  →  200")
                || session.parse(session.version + " return") == null)
            throw new AssertionError("Sale review must price the exact submitted quantity");
        session.advance();
        var buy = stockPageJson(StockDialogOrders.review(session, true, true));
        if (!buy.contains("/stock order buy 1 3 25 8")
                || !buy.contains("手续费 0")
                || !buy.contains("应付 75")
                || !buy.contains("余额 127  →  52")
                || !buy.contains("核算日已变化"))
            throw new AssertionError("Purchase review must pin stock, price, day and balance");
        session.quantity = 4;
        session.advance();
        if (stockPageJson(StockDialogOrders.review(session, false, false)).contains("/stock order"))
            throw new AssertionError("Excess sale must return to quantity input");
        session.advance();
        stockPageJson(StockDialogOrders.metrics(session));
        session.advance();
        stockPageJson(StockDialogOrders.chart(session));
        session.advance();
        var blocked =
                new cn.contribution.stock.StockOrder(
                        8, 0, 203, 75, 75, 3, 0, 0, "余额不足", "当日买入次日可卖");
        session.detail =
                new StockView.Detail(
                        rows.getFirst(),
                        history,
                        360,
                        range,
                        holding,
                        java.util.Map.of(),
                        1,
                        24,
                        blocked);
        var denied = stockPageJson(StockDialogOrders.detail(session, ""));
        if (!denied.contains("余额不足")
                || !denied.contains("当日买入次日可卖")
                || denied.contains("$(quantity)"))
            throw new AssertionError("Unavailable orders need a reason, not a trade action");
        session.advance();
        session.detail =
                new StockView.Detail(
                        rows.getFirst(), history, 360, range, holding, java.util.Map.of(), 1, 24);
        var old = stockPageJson(StockDialogOrders.detail(session, ""));
        if (!old.contains("报价暂不可用") || old.contains("$(quantity)"))
            throw new AssertionError("Legacy detail must request a refreshed quote");
        checkCompanyOrders();
        checkProjectOrders();
    }

    private static void checkProjectOrders() {
        var active = new StockView.Company(32, 4, 1234, 7010, 0, 0, "@P:481008:铁路施工与物资运输", 480000);
        var closing = new StockView.Company(32, 4, 500, 4010, 0, 0, "@R:480072:码头施工与物资运输", 480000);
        var rail =
                new StockView.Listing(
                        111, "minecraft:rail", "铁路工程", "土建园林", 33, 32, "ACTIVE", 3, 20000, active);
        var harbor =
                new StockView.Listing(
                        112,
                        "minecraft:stone",
                        "港口工程",
                        "流通服务",
                        33,
                        32,
                        "RETIRING",
                        3,
                        19980,
                        closing);
        var market =
                new StockView.Market(
                        20000, 0, List.of(rail, harbor), 8, 21000, true, 300, java.util.Map.of());
        var order =
                new cn.contribution.stock.StockOrder(480000, 500, 300, 198, 99, 0, 3, 3, "", "");
        var sale =
                new cn.contribution.stock.StockOrder(
                        480000, 500, 300, 198, 99, 0, 0, 3, "退市期已停买", "");
        var news =
                List.of(
                        new StockView.News("港口工程进入退市期", 100, false),
                        new StockView.News("铁路二期上市预告", 101, true),
                        new StockView.News("绿地工程已清算", 102, false));
        var session = new StockDialogSession();
        session.dashboard =
                new StockView.Dashboard(
                        market,
                        java.util.Map.of(),
                        java.util.Map.of(),
                        new StockView.Portfolio(500, 198, 192, 6, 0, java.util.Map.of()),
                        java.util.Map.of(),
                        news,
                        java.util.Map.of(111L, order, 112L, sale));
        var copy =
                new Gson()
                        .fromJson(new Gson().toJson(session.dashboard), StockView.Dashboard.class);
        if (!copy.equals(session.dashboard)
                || !active.project()
                || !closing.closing()
                || active.hoursLeft() != 1008
                || closing.hoursLeft() != 72)
            throw new AssertionError("Project report on the existing dashboard wire format");
        String marketJson = stockPageJson(StockDialogLists.market(session));
        String holdings = stockPageJson(StockDialogLists.holdings(session));
        String summary = stockPageJson(StockDialogs.sectorDialog(market, false));
        String board = stockPageJson(StockDialogs.rulesDialog(session));
        if (!marketJson.contains("市场公告")
                || !marketJson.contains("项目股")
                || !holdings.contains("只可卖出")
                || !summary.contains("最多 1008 小时")
                || !summary.contains("剩 72 小时")
                || !board.contains("精工制造")
                || !board.contains("8 倍")
                || !board.contains("3 倍")
                || !board.contains("1000 分")
                || !board.contains("几何平均"))
            throw new AssertionError("Project briefing, deadlines and sensitivity");
        for (var item : news)
            if (!board.contains(item.text()))
                throw new AssertionError("Missing notice " + item.text());
        session.search("项目股");
        if (StockDialogLists.filtered(session).size() != 2)
            throw new AssertionError("Project search");
        session.search("码头施工");
        if (!StockDialogLists.filtered(session).equals(List.of(harbor)))
            throw new AssertionError("Business search");
        session.search("@P:");
        if (!StockDialogLists.filtered(session).isEmpty())
            throw new AssertionError("Internal tag in search");

        String all = marketJson + holdings + summary + board;
        for (var row : market.listings()) {
            session.advance();
            session.quantity = 3;
            session.detail =
                    new StockView.Detail(
                            row,
                            List.of(new StockView.PricePoint(20000, 33)),
                            7,
                            new StockView.PriceRange(33, 32),
                            null,
                            java.util.Map.of(),
                            1,
                            32,
                            session.dashboard.orders().get(row.id()));
            String detail = stockPageJson(StockDialogOrders.detail(session, ""));
            String metrics = stockPageJson(StockDialogOrders.metrics(session));
            String confirm = stockPageJson(StockDialogOrders.review(session, row == rail, false));
            all += detail + metrics + confirm;
            if (!detail.contains(row.report().description())
                    || !detail.contains("业绩与清算")
                    || !metrics.contains("原始分数")
                    || !metrics.contains("向下取整")
                    || !confirm.contains("无分红")
                    || !confirm.contains("72 小时")
                    || detail.contains("分红预算")
                    || metrics.contains("合格持股"))
                throw new AssertionError("Project-specific detail and review");
            if (row == rail
                    && (!confirm.contains("最迟")
                            || !confirm.contains("/stock order buy 111 3 99 480000")))
                throw new AssertionError("Open project quote");
            if (row == harbor
                    && (detail.contains("核对买入")
                            || !detail.contains("核对卖出")
                            || !confirm.contains("/stock order sell 112 3 96 480000")
                            || !confirm.contains("净得 94")
                            || StockBriefing.quote(row, 3).contains("买付")
                            || stockPageJson(StockDialogOrders.review(session, true, false))
                                    .contains("/stock order buy")))
                throw new AssertionError("Closing project sell-only quote");
        }
        session.advance();
        var closed =
                new StockView.Listing(
                        113,
                        "minecraft:stone",
                        "已结项目",
                        "流通服务",
                        32,
                        32,
                        "DELISTED",
                        0,
                        19900,
                        new StockView.Company(32, 0, 0, 0, 0, 0, "@R:480000:已结项目", 480072));
        session.detail =
                new StockView.Detail(
                        closed,
                        List.of(),
                        7,
                        new StockView.PriceRange(32, 32),
                        null,
                        java.util.Map.of(),
                        0,
                        32,
                        null);
        var historical = stockPageJson(StockDialogOrders.detail(session, ""));
        if (!historical.contains("已清算项目")
                || !historical.contains("/stock claim")
                || historical.contains("只可卖出")
                || historical.contains("$(quantity)"))
            throw new AssertionError("Closed project is history, not a live exit order");
        all += historical;
        if (all.contains("@P:")
                || all.contains("@R:")
                || all.contains("14:00")
                || all.contains("免手续费"))
            throw new AssertionError("Internal label or legacy exit rule leaked to player");
    }

    private static void checkCompanyOrders() {
        var company = new StockView.Company(32, 4, 1234, 7010, 3, 2, "建筑施工", 480001L);
        var stock =
                new StockView.Listing(
                        91, "minecraft:brick", "天际建筑", "土建园林", 33, 32, "ACTIVE", 3, 20000, company);
        var order =
                new cn.contribution.stock.StockOrder(
                        company.hour(), 500, 300, 99, 99, 0, 3, 3, "", "");
        var market =
                new StockView.Market(
                        20000, 0, List.of(stock), 9, 23100, true, 300, java.util.Map.of());
        var copy = new Gson().fromJson(new Gson().toJson(market), StockView.Market.class);
        if (!market.equals(copy)
                || !String.join(" ", StockBriefing.sectors(copy)).contains("1234 / 7010"))
            throw new AssertionError("Company report and snapshot");
        var s = new StockDialogSession();
        s.detail =
                new StockView.Detail(
                        stock,
                        List.of(new StockView.PricePoint(20000, 33)),
                        7,
                        new StockView.PriceRange(33, 32),
                        new StockView.PositionInfo(3, 96, 20000, 20000, 32, 0),
                        java.util.Map.of(),
                        1,
                        32,
                        order);
        s.quantity = 3;
        var text =
                stockPageJson(StockDialogOrders.detail(s, ""))
                        + stockPageJson(StockDialogOrders.metrics(s))
                        + stockPageJson(StockDialogOrders.chart(s));
        if (!text.contains("基本价值 32")
                || !text.contains("分红预算 3/12")
                || !text.contains("合格持股 2 股")
                || !text.contains("2024-10-04")
                || text.contains("退市")
                || text.contains("核算日")
                || text.contains("游戏日"))
            throw new AssertionError(
                    "Company report must use UTC calendar days and weekly dividends");
        s.advance();
        var sale = stockPageJson(StockDialogOrders.review(s, false, true));
        if (!sale.contains("/stock order sell 91 3 96 480001")
                || !sale.contains("净得 94")
                || !sale.contains("余额 500  →  594"))
            throw new AssertionError("Company sale must pin the reverse curve gross and UTC hour");
        s.advance();
        var buy = stockPageJson(StockDialogOrders.review(s, true, false));
        if (!buy.contains("/stock order buy 91 3 99 480001")
                || !buy.contains("应付 99")
                || !buy.contains("01:00 UTC"))
            throw new AssertionError("Company purchase must pin total, not marginal price");
    }

    private static void checkHomeLayouts() {
        // Preserve legacy snapshots alongside the new receipt and task destinations.
        for (int count : new int[] {5, 6, 7, 8, 9, 10, 11, 12}) {
            for (int width : new int[] {320, 321, 453, 454, 480, 640, 1280}) {
                for (int height : new int[] {240, 270, 279, 280, 360, 720}) {
                    var frame = HomeLayout.fit(width, height, count);
                    if (frame.columns() != (width < 454 ? 2 : 3)
                            || frame.x() < 12
                            || frame.y() < 12
                            || frame.x() + frame.width() > width - 12
                            || frame.footer() + 20 > height - 12)
                        throw new AssertionError(
                                "Home header or close button outside frame: " + frame);
                    for (int i = 0; i < count; i++) {
                        var tile = frame.tile(i);
                        if (tile.width() < 130
                                || tile.height()
                                        < (count > 8
                                                ? (frame.columns() == 2 ? 21 : 31)
                                                : count > 6 && frame.columns() == 2 ? 31 : 40)
                                || tile.x() < frame.x()
                                || tile.x() + tile.width() > frame.x() + frame.width()
                                || tile.y() < frame.y() + frame.hero() + frame.gap()
                                || tile.y() + tile.height() + frame.gap() > frame.footer())
                            throw new AssertionError(
                                    "Home destination outside usable area: " + tile);
                        if ((i == count - 1 || (i + 1) % frame.columns() == 0)
                                && tile.x() + tile.width() != frame.x() + frame.width())
                            throw new AssertionError("Last tile must fill its row");
                        for (int j = 0; j < i; j++) {
                            var earlier = frame.tile(j);
                            if (earlier.x() + earlier.width() + frame.gap() > tile.x()
                                    && earlier.y() + earlier.height() + frame.gap() > tile.y())
                                throw new AssertionError("Overlapping home destinations: " + frame);
                        }
                    }
                }
            }
        }
    }

    private static void checkNativeStyle() {
        var blocks = Set.of("home", "admin", "shop", "facility", "chronicle", "auction");
        if (!DialogStyle.iconKeys().containsAll(blocks) || DialogStyle.iconKeys().size() < 25)
            throw new AssertionError("Missing navigation icons");
        // Check both paths against the pinned game JAR, including the clock's static frame.
        for (String key : DialogStyle.iconKeys()) {
            var inline = sprite(DialogStyle.icon(key));
            var itemId = DialogStyle.inventoryItem(key);
            var item = BuiltInRegistries.ITEM.getValue(itemId);
            if (!inline.atlas().toString().equals("minecraft:items")
                    || !inline.sprite().toString().startsWith("minecraft:item/")
                    || DialogChecks.class.getResource(
                                    "/assets/minecraft/textures/"
                                            + inline.sprite().getPath()
                                            + ".png")
                            == null
                    || !itemId.getNamespace().equals("minecraft")
                    || item == Items.AIR
                    || DialogChecks.class.getResource(
                                    "/assets/minecraft/items/" + itemId.getPath() + ".json")
                            == null
                    || (blocks.contains(key) && !(item instanceof BlockItem)))
                throw new AssertionError("Invalid inventory model or inline sprite: " + key);
        }
        if (!DialogStyle.inventoryItem("checkin").getPath().equals("clock")
                || !DialogStyle.vanillaItem("checkin").equals("clock_00")
                || !DialogStyle.inventoryItem("unknown").equals(DialogStyle.inventoryItem("home")))
            throw new AssertionError("Clock and default navigation resources");
        System.out.println(
                "VANILLA_ICONS_PASS: "
                        + DialogStyle.iconKeys().size()
                        + " native sprites and inventory models");
        for (String label :
                List.of(
                        "首页", "我的账户", "我的流水", "行业建设度", "每日签到与活动", "排行榜", "管理员功能", "我的股票", "我的展柜",
                        "关闭")) {
            var action = DialogStyle.action(label);
            if (!action.label().getString().strip().equals(label)
                    || action.width() != 137
                    || 2 * action.width() + 8 > DialogStyle.WIDTH
                    || DialogStyle.WIDTH > 296)
                throw new AssertionError("Readable native two-column button: " + label);
        }
        var entry = DialogStyle.entry("shop", "小摆件", "12 点", DialogStyle.GOLD, "小摆件详情");
        if (!entry.label().getString().strip().equals("小摆件  12 点")
                || entry.width() != 137
                || !entry.tooltip().orElseThrow().getString().equals("小摆件详情"))
            throw new AssertionError("Native shop button loses price or tooltip");
        String longLabel = "永久解锁这件测试用的限量版皮肤";
        if (!DialogStyle.action(longLabel).tooltip().orElseThrow().getString().equals(longLabel))
            throw new AssertionError("Long captions need a full tooltip");
    }

    private static void previewSprites() throws Exception {
        try (var in = DialogChecks.class.getResourceAsStream("/contribution/dialog-sprites.json")) {
            var index =
                    JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8))
                            .getAsJsonObject();
            for (var entry : index.entrySet()) {
                var ref = entry.getValue().getAsString().split(":", 2);
                if (!Set.of("minecraft", "contribution").contains(ref[0])
                        || !ref[1].matches("(item|block)/[a-z0-9_./-]+")
                        || DialogChecks.class.getResource(
                                        "/assets/" + ref[0] + "/textures/" + ref[1] + ".png")
                                == null)
                    throw new AssertionError("Missing sprite for " + entry.getKey());
            }
            for (var c : Cosmetic.catalog().values()) {
                if (!c.skin()) continue;
                checkPreview(DialogSprites.cosmetic(c), index.get(c.key()).getAsString());
            }
            for (var toy : FunItems.catalog()) {
                var offer =
                        new ShopOffer(
                                1,
                                toy.name(),
                                toy.itemId(),
                                1,
                                toy.price(),
                                "",
                                true,
                                0,
                                1,
                                toy.spec());
                checkPreview(
                        DialogSprites.offer(offer), index.get("fun/" + toy.key()).getAsString());
            }
            for (var goal : TaskGoal.values()) {
                String item = goal.iconItem().replace("minecraft:", "");
                if (!index.has("minecraft:" + item))
                    throw new AssertionError("Missing template icon: " + item);
            }
            for (var lang : List.of("en_us", "zh_cn")) {
                try (var stream =
                        DialogChecks.class.getResourceAsStream(
                                "/assets/contribution/lang/" + lang + ".json")) {
                    var data =
                            JsonParser.parseString(
                                            new String(
                                                    stream.readAllBytes(), StandardCharsets.UTF_8))
                                    .getAsJsonObject();
                    if (!"%1$s".equals(data.get("contribution.dialog.preview").getAsString()))
                        throw new AssertionError("Missing pack selector for " + lang);
                }
            }
            if (!sprite(DialogSprites.item("sea_lantern", "shop"))
                            .atlas()
                            .toString()
                            .equals("minecraft:blocks")
                    || !sprite(DialogSprites.item("missing:id", "shop"))
                            .equals(sprite(DialogStyle.icon("shop"))))
                throw new AssertionError("Block sprite or unknown item fallback");
            System.out.println(
                    "DIALOG_SPRITES_PASS: "
                            + index.size()
                            + " texture references, skin and toy selections, vanilla fallbacks");
        }
    }

    private static void checkPreview(Component caption, String expected) {
        if (!(caption.getContents() instanceof TranslatableContents t)
                || !t.getKey().equals("contribution.dialog.preview")
                || !"%2$s".equals(t.getFallback())
                || t.getArgs().length != 2
                || !sprite((Component) t.getArgs()[0]).sprite().toString().equals(expected)
                || !sprite((Component) t.getArgs()[1]).sprite().getNamespace().equals("minecraft"))
            throw new AssertionError("Preview or vanilla fallback for " + expected);
    }

    private static AtlasSprite sprite(Component component) {
        if (component.getContents() instanceof ObjectContents object
                && object.contents() instanceof AtlasSprite sprite) return sprite;
        throw new AssertionError("Expected native atlas sprite");
    }
}
