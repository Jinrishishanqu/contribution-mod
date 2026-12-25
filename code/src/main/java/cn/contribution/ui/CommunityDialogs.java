package cn.contribution.ui;

import cn.contribution.command.RequestLimiter;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.server.dialog.*;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/** Simple server-authored pages. No game objects are inspected on database threads. */
public final class CommunityDialogs {
    private CommunityDialogs() {}

    private static final Map<UUID, Object> pending = new HashMap<>();

    static void forget(UUID player) {
        pending.remove(player);
        DialogLinks.forget(player);
    }

    static void clear() {
        pending.clear();
        DialogLinks.clear();
    }

    static ActionButton link(String label, String command) {
        return StockDialogSession.command(DialogStyle.action(label), command);
    }

    static Dialog page(String title, List<String> lines, List<ActionButton> actions, String back) {
        return ContributionDialogs.cancelTo(
                ContributionDialogs.create(
                        keyFor(back, title), title, lines, List.of(), actions, 2),
                link(backLabel(back), back));
    }

    static Dialog form(
            String title,
            List<String> lines,
            List<Input> fields,
            List<ActionButton> actions,
            String back) {
        return ContributionDialogs.cancelTo(
                ContributionDialogs.create(keyFor(back, title), title, lines, fields, actions, 2),
                link(backLabel(back), back));
    }

    private static String keyFor(String back, String title) {
        if (back.startsWith("stock")) return "stock";
        if (back.startsWith("chronicle")) return "chronicle";
        return DialogStyle.section(title);
    }

    private static String backLabel(String back) {
        return switch (back) {
            case "stock" -> "返回市场";
            case "stock news" -> "返回快讯";
            case "chronicle" -> "返回大事记";
            case "contribution ui community" -> "返回社区";
            default -> "返回上级";
        };
    }

    static Dialog note(String text, String back) {
        return page("操作结果", List.of(text), List.of(link("继续", back)), back);
    }

    static int home(CommandSourceStack src) {
        if (src.getPlayer() == null) return fail(src, "请在游戏内查看服务器社区");
        src.getPlayer().openDialog(Holder.direct(directory()));
        return 1;
    }

    static MultiActionDialog directory() {
        var actions =
                List.of(
                        shortcut("服务器邮局", "mail", "收信、写信、归档与通知设置"),
                        shortcut("活动中心", "event", "近期活动、报名与现场签到"),
                        shortcut("服务器周报", "weekly", "本周摘要、往期周报与活动预告"),
                        shortcut("服务器大事记", "chronicle", "回顾重大事件和全服里程碑"),
                        shortcut("个人主页", "profile", "名片、收藏图鉴和访客留言"),
                        shortcut("设施管理", "facility", "查找设施、手册、监控与报修"),
                        shortcut("全服挑战", "task challenge", "本周协作目标与个人进度"),
                        shortcut("市场快讯", "stock news", "公司资讯、自选股与模拟赛"),
                        shortcut("活动纪念票", "chronicle tickets", "查看参与活动后的纪念票"),
                        shortcut("股东纪念册", "stock album", "查看已获得的市场徽章"));
        return DialogStyle.page(
                "community",
                "服务器社区",
                List.of(DialogStyle.line("收信、报名、查设施，或回顾这一周。", DialogStyle.MUTED)),
                List.of(),
                actions,
                link("贡献值首页", "contribution ui home"),
                2);
    }

    private static ActionButton shortcut(String label, String command, String hint) {
        var data = DialogStyle.action(label);
        return StockDialogSession.command(
                new CommonButtonData(
                        data.label(),
                        Optional.of(Component.literal(hint).withColor(DialogStyle.TEXT)),
                        data.width()),
                command);
    }

    static int fail(CommandSourceStack src, String text) {
        src.sendFailure(Component.literal(text));
        return 0;
    }

    // On the server thread, re-read the player's own permission level. A command source
    // captured before a database call may retain permissions that have since been revoked.
    public static boolean adminUi(CommandSourceStack src) {
        var player = src.getPlayer();
        return player != null
                && !player.hasDisconnected()
                && Commands.hasPermission(Commands.LEVEL_ADMINS).test(src)
                && Commands.hasPermission(Commands.LEVEL_ADMINS)
                        .test(player.createCommandSourceStack())
                && ContributionUiNetwork.available(player);
    }

    public static int runAdmin(CommandSourceStack src, Supplier<CompletableFuture<Dialog>> action) {
        return run(src, true, action);
    }

    public static int run(CommandSourceStack src, Supplier<CompletableFuture<Dialog>> action) {
        return run(src, false, action);
    }

    /** Shared lists containing privileged actions also recheck access before sending the view. */
    public static int run(
            CommandSourceStack src, boolean adminView, Supplier<CompletableFuture<Dialog>> action) {
        var player = src.getPlayer();
        if (player == null) return fail(src, "请在游戏内打开");
        if (adminView && !adminUi(src)) return fail(src, "管理界面需要管理员权限和模组客户端");
        if (!RequestLimiter.allow(src)) return fail(src, "操作过快，请稍候");
        var id = player.getUUID();
        Object token = new Object();
        if (pending.putIfAbsent(id, token) != null) return fail(src, "上一页仍在加载");
        try {
            action.get()
                    .whenComplete(
                            (dialog, error) ->
                                    src.getServer()
                                            .execute(
                                                    () -> {
                                                        if (!pending.remove(id, token)
                                                                || player.hasDisconnected()
                                                                || src.getServer()
                                                                                .getPlayerList()
                                                                                .getPlayer(id)
                                                                        != player) return;
                                                        if (adminView && !adminUi(src)) {
                                                            fail(src, "管理权限或客户端状态已改变，请重新打开");
                                                            return;
                                                        }
                                                        if (error != null) {
                                                            cn.contribution.ContributionMod.LOGGER
                                                                    .warn(
                                                                            "Community page"
                                                                                + " unavailable",
                                                                            error);
                                                            fail(src, "操作结果未确认，请先刷新查看记录");
                                                        } else
                                                            player.openDialog(
                                                                    Holder.direct(
                                                                            DialogLinks.prepare(
                                                                                    player,
                                                                                    dialog)));
                                                    }));
        } catch (RuntimeException e) {
            pending.remove(id, token);
            return fail(src, "数据服务尚未就绪，请稍候再试");
        }
        return 1;
    }
}
