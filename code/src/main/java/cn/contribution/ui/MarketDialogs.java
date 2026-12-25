package cn.contribution.ui;

import static cn.contribution.ui.ContributionDialogs.*;

import cn.contribution.auction.AuctionService;
import cn.contribution.command.RequestLimiter;
import cn.contribution.runtime.ContributionRuntime;
import cn.contribution.shop.Cosmetic;
import cn.contribution.shop.LotteryService;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.dialog.ActionButton;
import net.minecraft.server.dialog.CommonButtonData;
import net.minecraft.server.dialog.Dialog;
import net.minecraft.server.dialog.action.StaticAction;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Server-owned previews and one-use confirmations for both the vanilla and optional shop. */
public final class MarketDialogs {
    private MarketDialogs() {}

    private static final Map<UUID, Session> sessions = new HashMap<>();
    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("MM-dd HH:mm").withZone(ZoneOffset.ofHours(8));

    private record Preview(
            UUID token, long until, long lot, int amount, int debit, LotteryService.Offer pool) {}

    private static final class Session {
        boolean busy;
        Preview preview;

        UUID prepare(long lot, int amount, int debit, LotteryService.Offer pool) {
            UUID token = UUID.randomUUID();
            preview =
                    new Preview(
                            token, System.nanoTime() + 300_000_000_000L, lot, amount, debit, pool);
            return token;
        }
    }

    public static void forget(UUID id) {
        sessions.remove(id);
    }

    public static void clear() {
        sessions.clear();
    }

    public static LiteralArgumentBuilder<CommandSourceStack> auctionCommand() {
        return Commands.literal("auction")
                .executes(x -> auction(x.getSource(), 0, 0))
                .then(Commands.literal("mine").executes(x -> auction(x.getSource(), -1, 0)))
                .then(
                        Commands.literal("claim")
                                .executes(
                                        x ->
                                                run(
                                                        x.getSource(),
                                                        (id, s) ->
                                                                ContributionRuntime.auctions()
                                                                        .collect(id)
                                                                        .thenApply(
                                                                                msg ->
                                                                                        receipt(
                                                                                                true,
                                                                                                msg)))))
                .then(
                        Commands.literal("bid")
                                .then(
                                        Commands.argument("lot", LongArgumentType.longArg(1))
                                                .executes(
                                                        x ->
                                                                auction(
                                                                        x.getSource(),
                                                                        LongArgumentType.getLong(
                                                                                x, "lot"),
                                                                        0))
                                                .then(
                                                        Commands.argument(
                                                                        "amount",
                                                                        IntegerArgumentType.integer(
                                                                                1))
                                                                .executes(
                                                                        x ->
                                                                                auction(
                                                                                        x
                                                                                                .getSource(),
                                                                                        LongArgumentType
                                                                                                .getLong(
                                                                                                        x,
                                                                                                        "lot"),
                                                                                        IntegerArgumentType
                                                                                                .getInteger(
                                                                                                        x,
                                                                                                        "amount"))))))
                .then(confirm(true));
    }

    public static LiteralArgumentBuilder<CommandSourceStack> lotteryCommand() {
        return Commands.literal("lottery")
                .executes(x -> lottery(x.getSource(), false, false))
                .then(Commands.literal("mine").executes(x -> lottery(x.getSource(), true, false)))
                .then(
                        Commands.literal("preview")
                                .executes(x -> lottery(x.getSource(), false, true)))
                .then(confirm(false));
    }

    private static int lottery(CommandSourceStack src, boolean history, boolean preview) {
        return run(
                src,
                (id, s) ->
                        ContributionRuntime.lottery()
                                .board(id)
                                .thenApply(b -> drawPage(b, preview ? s : null, history)));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> confirm(boolean auction) {
        return Commands.literal("confirm")
                .then(
                        Commands.argument("token", StringArgumentType.word())
                                .executes(
                                        x -> {
                                            String token = StringArgumentType.getString(x, "token");
                                            return run(
                                                    x.getSource(),
                                                    (id, s) -> confirm(id, s, token, auction),
                                                    true);
                                        }));
    }

    private static CompletableFuture<Dialog> confirm(
            UUID id, Session s, String token, boolean auction) {
        Preview p = s.preview;
        if (p == null
                || System.nanoTime() - p.until() >= 0
                || !p.token().toString().equals(token)
                || (p.pool() == null) != auction) {
            return CompletableFuture.completedFuture(receipt(auction, "确认已失效，请刷新并查看记录。"));
        }
        s.preview = null;
        var payment =
                auction
                        ? ContributionRuntime.auctions()
                                .bid(id, p.lot(), p.amount(), p.token(), p.debit())
                        : ContributionRuntime.lottery().draw(id, p.pool(), p.token());
        return payment.thenApply(msg -> receipt(auction, msg));
    }

    private static int fail(CommandSourceStack source, String reason) {
        source.sendFailure(Component.literal(reason));
        return 0;
    }

    private interface Load {
        CompletableFuture<Dialog> load(UUID player, Session session);
    }

    private static int run(CommandSourceStack src, Load request) {
        return run(src, request, false);
    }

    private static int run(CommandSourceStack src, Load request, boolean confirming) {
        var player = src.getPlayer();
        if (player == null) return fail(src, "请在游戏中打开商店，或使用 /shop help");
        if (!RequestLimiter.allow(src)) return fail(src, "操作过快，请稍后重试");
        if (ContributionRuntime.auctions() == null || ContributionRuntime.lottery() == null)
            return fail(src, "商店暂不可用");
        UUID id = player.getUUID();
        var session = sessions.computeIfAbsent(id, k -> new Session());
        if (session.busy) return fail(src, "上一笔操作处理中，请稍候");
        session.busy = true;
        if (!confirming) session.preview = null;
        try {
            request.load(id, session)
                    .whenComplete(
                            (dialog, error) ->
                                    src.getServer()
                                            .execute(
                                                    () -> {
                                                        session.busy = false;
                                                        if (sessions.get(id) != session
                                                                || player.hasDisconnected()
                                                                || src.getServer()
                                                                                .getPlayerList()
                                                                                .getPlayer(id)
                                                                        != player) return;
                                                        if (error != null) {
                                                            fail(src, "请求未能确认，请先查个人记录及流水。");
                                                            return;
                                                        }
                                                        player.openDialog(
                                                                Holder.direct(
                                                                        DialogLinks.prepare(
                                                                                player, dialog)));
                                                    }));
        } catch (RuntimeException ex) {
            session.busy = false;
            return fail(src, "请求未能确认，请先查看个人记录。");
        }
        return 1;
    }

    private static int auction(CommandSourceStack src, long lot, int amount) {
        return run(
                src,
                (id, s) ->
                        ContributionRuntime.auctions()
                                .board(id)
                                .thenApply(
                                        b ->
                                                lot == 0
                                                        ? board(b)
                                                        : lot < 0
                                                                ? bidHistory(b)
                                                                : quote(b, s, lot, amount)));
    }

    private static Dialog bidHistory(AuctionService.Board b) {
        var lines = new ArrayList<>(b.history());
        if (lines.isEmpty()) lines.add("还没有竞拍记录。");
        lines.add("待退 " + b.pending() + " 点 · 余额 " + b.balance() + " 点");
        var actions = new ArrayList<ActionButton>();
        if (b.pending() > 0) actions.add(button("领取退款", "shop auction claim"));
        actions.add(button("竞拍流水", "contribution history source=contribution:auction"));
        actions.add(button("刷新记录", "shop auction mine"));
        return cancelTo(
                create("auction", "我的竞拍", lines, List.of(), actions, 2),
                button("返回拍卖场", "shop auction"));
    }

    private static Dialog quote(AuctionService.Board b, Session s, long lot, int amount) {
        var item = b.lots().stream().filter(l -> l.id() == lot).findFirst().orElse(null);
        if (item == null) return receipt(true, "这件拍品已结束，请刷新拍卖场。");
        if (item.owned() || item.minimum() > Integer.MAX_VALUE)
            return receipt(true, item.owned() ? "已拥有这款外观，无需竞拍" : "价格已达上限");
        String cmd = "shop auction bid " + lot;
        var lines =
                new ArrayList<>(
                        List.of(
                                info(item),
                                "截止 "
                                        + DATE.format(Instant.ofEpochSecond(b.endsAt()))
                                        + "（北京时间） · 可用 "
                                        + b.balance()
                                        + " 点"));
        var cosmetic = Cosmetic.catalog().get(item.key());
        if (cosmetic != null) lines.add(cosmetic.category() + " · " + cosmetic.description());
        var back = button("返回拍卖场", "shop auction");
        var actions = new ArrayList<ActionButton>();
        if (item.shopId() > 0) {
            lines.add(
                    "商店现价 "
                            + item.shopPrice()
                            + " 点"
                            + (amount >= item.shopPrice() ? " · 叫价已达到或超过直购价" : ""));
        }
        if (amount < item.minimum()) {
            lines.add(
                    "本次至少 "
                            + item.minimum()
                            + " 点。"
                            + (amount > 0 ? "报价已变化或出价不足，请重新核对。" : "输入叫价后先核对金额。"));
            actions.add(template("核对叫价", cmd + " $(amount)"));
            if (item.shopId() > 0) actions.add(button("查看商店预览", "shop preview " + item.shopId()));
            // A preview may return to a fresh lot list, never to the entered amount or a stale
            // confirmation.
            return DialogLinks.origin(
                    "shop auction",
                    cancelTo(
                            create(
                                    "auction",
                                    "竞拍 · " + item.name(),
                                    lines,
                                    List.of(
                                            input(
                                                    "amount",
                                                    "出价（点）",
                                                    Long.toString(item.minimum()),
                                                    10)),
                                    actions,
                                    2),
                            back));
        }
        int cost = amount - (item.mine() ? item.price() : 0);
        lines.add(
                "叫价 "
                        + amount
                        + " 点 · 本次冻结 "
                        + cost
                        + " 点"
                        + (cost > b.balance()
                                ? " · 余额不足"
                                : " · 预计剩余 " + (b.balance() - cost) + " 点"));
        lines.add("领先期间不可撤回。被超价退回本金，结拍时最高者解锁，不再扣款。");
        if (cost <= b.balance())
            actions.add(
                    button(
                            "确认出价 " + amount + " 点",
                            "shop auction confirm " + s.prepare(lot, amount, cost, null)));
        if (cost > b.balance()) actions.add(back);
        return cancelTo(
                create("auction", "核对竞拍 · " + item.name(), lines, List.of(), actions, 2),
                button("返回修改出价", cmd));
    }

    private static String info(AuctionService.Lot lot) {
        return "#"
                + lot.id()
                + " "
                + lot.name()
                + " · "
                + (lot.price() == 0
                        ? "起拍 " + lot.start() + " 点"
                        : "最高 " + lot.price() + " 点 · " + (lot.mine() ? "我正领先" : lot.leader()));
    }

    static Dialog board(AuctionService.Board board) {
        var actions = new ArrayList<ActionButton>();
        List<String> lines = new ArrayList<>();

        lines.add("余额 " + board.balance() + " 点  ·  待退 " + board.pending() + " 点  ·  每 3 天 6 席");
        if (board.lots().isEmpty()) lines.add("本期正在准备或结算，稍后刷新。");
        else {
            lines.add("截止 " + DATE.format(Instant.ofEpochSecond(board.endsAt())) + "（北京时间）");
            lines.add("至少加价 1%，向上取整。选拍品核对出价，确认后冻结，被超价自动退款。");
        }
        for (var lot : board.lots()) {
            boolean capped = lot.minimum() > Integer.MAX_VALUE;
            boolean available = !lot.owned() && !capped;
            String tip =
                    lot.owned() ? "已拥有" : capped ? "价格已封顶" : "最低 " + lot.minimum() + " 点 · 先核对再付款";
            String amount =
                    lot.price() == 0 ? "起拍 " + lot.start() + " 点" : "最高 " + lot.price() + " 点";
            String status =
                    !available
                            ? tip
                            : lot.mine()
                                    ? "我正领先"
                                    : lot.price() == 0 ? "暂无出价" : DialogStyle.cut(lot.leader(), 8);
            var text =
                    Component.literal(DialogStyle.cut(lot.name(), 10))
                            .withColor(available ? DialogStyle.TEXT : DialogStyle.MUTED)
                            .append(Component.literal("  " + amount).withColor(DialogStyle.GOLD))
                            .append(
                                    Component.literal("  " + status)
                                            .withColor(
                                                    lot.mine()
                                                            ? DialogStyle.JADE
                                                            : DialogStyle.MUTED));
            actions.add(
                    new ActionButton(
                            new CommonButtonData(
                                    Component.empty()
                                            .append(
                                                    DialogSprites.cosmetic(
                                                            Cosmetic.catalog().get(lot.key())))
                                            .append(" ")
                                            .append(text),
                                    Optional.of(Component.literal(info(lot) + "\n" + tip)),
                                    DialogStyle.WIDTH),
                            available
                                    ? Optional.of(
                                            new StaticAction(
                                                    new ClickEvent.RunCommand(
                                                            "/shop auction bid " + lot.id())))
                                    : Optional.empty()));
        }
        actions.add(button("我的竞拍与退款", "shop auction mine"));
        actions.add(button("刷新报价", "shop auction"));
        actions.add(button("服务器邮局", "mail"));
        return DialogLinks.origin(
                "shop auction",
                cancelTo(create("auction", "三日拍卖场", lines, List.of(), actions, 1), shop()));
    }

    static Dialog drawPage(LotteryService.Board board, boolean history) {
        return drawPage(board, null, history);
    }

    private static Dialog drawPage(LotteryService.Board board, Session session, boolean history) {
        var offer = board.offer();
        var lines = new ArrayList<String>();
        var actions = new ArrayList<ActionButton>();

        boolean review = session != null;
        if (history) {
            lines.addAll(board.recent());
            if (lines.isEmpty()) lines.add("暂无抽奖记录。");
            actions.add(button("领取待发物品", "shop claim"));
            actions.add(button("刷新记录", "shop lottery mine"));
        } else {
            if (offer.price() == 0) lines.add("奖池尚未开放，不会扣款。");
            else if (offer.prizes().isEmpty()) lines.add("可抽外观已拥有或正领拍，本次无法抽取。");
            else {
                lines.add("余额 " + board.balance() + " 点 · 每次 " + offer.price() + " 点 · 每次获得一份");
                int after = board.balance() - offer.price();
                if (after < 0) lines.add("余额不足，还差 " + (-after) + " 点。");
                else if (review) {
                    lines.add("确认后扣款 " + offer.price() + " 点，预计剩余 " + after + " 点。");
                    actions.add(
                            button(
                                    "确认扣 " + offer.price() + " 点",
                                    "shop lottery confirm " + session.prepare(0, 0, 0, offer)));
                } else actions.add(button("核对抽奖", "shop lottery preview"));
                lines.add("已拥有或领拍的永久外观已排除，实物可重复。");
                lines.add("奖品  ·  本次概率");
                for (var p : offer.prizes())
                    lines.add(p.name() + "　" + p.weight() + " / " + offer.total());
            }
            actions.add(button("最近五次结果", "shop lottery mine"));
            if (!review) actions.add(button("刷新奖池", "shop lottery"));
        }
        return cancelTo(
                create(
                        "lottery",
                        history ? "我的抽奖" : review ? "核对抽奖" : "商店抽奖",
                        lines,
                        List.of(),
                        actions,
                        2),
                history || review ? button("返回抽奖", "shop lottery") : shop());
    }

    private static ActionButton button(String text, String cmd) {
        return new ActionButton(
                DialogStyle.action(text),
                Optional.of(new StaticAction(new ClickEvent.RunCommand("/" + cmd))));
    }

    private static ActionButton shop() {
        return button("返回商店", "shop back");
    }

    private static Dialog receipt(boolean auction, String text) {
        String root = auction ? "shop auction" : "shop lottery";

        return cancelTo(
                create(
                        auction ? "auction" : "lottery",
                        auction ? "竞拍回执" : "抽奖回执",
                        List.of(text),
                        List.of(),
                        List.of(button("查看记录", root + " mine"), shop()),
                        2),
                button(auction ? "返回拍卖场" : "返回抽奖", root));
    }
}
