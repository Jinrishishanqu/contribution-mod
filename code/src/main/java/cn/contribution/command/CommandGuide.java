package cn.contribution.command;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;

import java.util.List;

/** Shared by vanilla clients, the optional client and the server console. */
final class CommandGuide {
    private CommandGuide() {}

    enum Page {
        HOME("贡献值", "/contribution help"),
        STOCK("股票", "/stock help"),
        SHOP("商店", "/shop help"),
        ADMIN("管理", "/contribution admin"),
        ACCOUNT("账户", "/contribution admin account"),
        BALANCE("调账", "/contribution admin balance"),
        EVENT("活动", "/contribution admin event"),
        SERVER("运维", "/contribution admin server");

        final String title;
        final String path;

        Page(String title, String path) {
            this.title = title;
            this.path = path;
        }

        boolean restricted() {
            return switch (this) {
                case HOME, STOCK, SHOP -> false;
                default -> true;
            };
        }
    }

    // Run only navigation and read operations. Anything that can change data is always a draft.
    record Entry(String label, String input, String parameters, boolean draft) {
        Component render(boolean console) {
            String syntax = input.stripTrailing() + (parameters.isEmpty() ? "" : " " + parameters);
            if (console) return Component.literal(label + "  " + syntax);
            var click =
                    draft ? new ClickEvent.SuggestCommand(input) : new ClickEvent.RunCommand(input);
            String hint = (draft ? "填入聊天栏，核对后自行发送" : "点击查看") + "\n" + syntax;
            return Component.literal(label)
                    .withStyle(
                            style ->
                                    style.withColor(draft ? 0xFFD080 : 0x74E0C1)
                                            .withClickEvent(click)
                                            .withHoverEvent(
                                                    new HoverEvent.ShowText(
                                                            Component.literal(hint))));
        }
    }

    private static Entry view(String label, String input) {
        return new Entry(label, input, "", false);
    }

    private static Entry fill(String label, String input, String params) {
        return new Entry(label, input + (params.isEmpty() ? "" : " "), params, true);
    }

    private static Entry go(Page page) {
        return view(page.title, page.path);
    }

    static LiteralArgumentBuilder<CommandSourceStack> help(Page page) {
        return Commands.literal("help").executes(ctx -> show(ctx.getSource(), page));
    }

    static List<List<Entry>> entries(Page page, boolean admin) {
        var rows = new java.util.ArrayList<List<Entry>>();
        if (!page.restricted()) {
            rows.add(
                    admin
                            ? List.of(go(Page.HOME), go(Page.STOCK), go(Page.SHOP), go(Page.ADMIN))
                            : List.of(go(Page.HOME), go(Page.STOCK), go(Page.SHOP)));
        } else {
            if (!admin) return List.of();
            rows.add(
                    List.of(
                            go(Page.ADMIN),
                            go(Page.ACCOUNT),
                            go(Page.BALANCE),
                            go(Page.EVENT),
                            go(Page.SERVER)));
        }
        switch (page) {
            case HOME -> {
                rows.add(
                        List.of(
                                view("待办与收藏", "/contribution hub"),
                                view("我的月报", "/monthly"),
                                view("时间轴", "/chronicle timeline")));
                rows.add(
                        List.of(
                                view("个人主页", "/profile"),
                                view("设施管理", "/facility"),
                                view("大事记", "/chronicle")));
                rows.add(
                        List.of(
                                view("服务器邮局", "/mail"),
                                view("活动中心", "/event"),
                                view("服务器周报", "/weekly")));
                rows.add(
                        List.of(
                                view("全服挑战", "/task challenge"),
                                view("社区", "/contribution ui community")));
                rows.add(
                        List.of(
                                view("首页", "/contribution"),
                                view("我的余额", "/contribution query"),
                                view("排行榜", "/contribution leaderboard")));
                rows.add(
                        List.of(
                                view("贡献回执", "/contribution activity"),
                                view("任务大厅", "/task"),
                                view("行业统计", "/contribution stats")));
                rows.add(
                        List.of(
                                view("最近流水", "/contribution history"),
                                fill("筛选流水", "/contribution history", "type=SHOP_BUY")));
                rows.add(
                        List.of(
                                view("签到进度", "/contribution checkin"),
                                view("活动列表", "/contribution checkin events"),
                                fill("领取活动", "/contribution checkin claim", "<活动编号>")));
                rows.add(List.of(view("原版界面", "/contribution ui_vanilla")));
            }
            case STOCK -> {
                rows.add(
                        List.of(
                                view("区间比较", "/stock compare"),
                                view("投资报告", "/stock record detail"),
                                view("公司大事", "/stock events")));
                rows.add(
                        List.of(
                                view("市场快讯", "/stock news"),
                                view("自选股", "/stock watch"),
                                view("周赛", "/stock contest")));
                rows.add(
                        List.of(
                                view("市场", "/stock"),
                                view("我的持仓", "/stock portfolio"),
                                view("行业简报", "/stock sectors")));
                rows.add(
                        List.of(
                                fill("查走势", "/stock check", "<股票> [时间范围]"),
                                fill("排序筛选", "/stock browse", "<排序> [筛选]")));
                rows.add(
                        List.of(
                                fill("买入", "/stock buy", "<股票> <股数>"),
                                fill("卖出", "/stock sell", "<股票> <股数>"),
                                fill("批量交易", "/stock batch", "<buy|sell> <股数> <编号,编号>")));
                rows.add(
                        List.of(
                                fill("领取余款", "/stock claim", ""),
                                view("原版界面", "/stock ui_vanilla")));
            }
            case SHOP -> {
                rows.add(
                        List.of(
                                fill("核对购买", "/shop review", "<编号> <份数>"),
                                fill("查原单", "/shop order", "<订单号>")));
                rows.add(
                        List.of(
                                view("拍卖场", "/shop auction"),
                                view("抽奖", "/shop lottery"),
                                view("称号", "/honor")));
                rows.add(
                        List.of(
                                view("商店", "/shop"),
                                view("我的展示", "/shop showcase"),
                                view("原版界面", "/shop ui_vanilla")));
                rows.add(
                        List.of(
                                fill("预览", "/shop preview", "<编号>"),
                                fill("试穿", "/shop try", "<编号>"),
                                fill("购买", "/shop buy", "<商品> <数量> [版本号]"),
                                fill("领取待发物品", "/shop claim", "")));
                rows.add(
                        List.of(
                                fill("穿戴", "/shop equip", "<编号>"),
                                fill("隐藏", "/shop hide", "<编号>")));
                rows.add(
                        List.of(
                                fill("还原主手", "/shop restore", ""),
                                fill("还原头部", "/shop restore head", ""),
                                fill("还原鞘翅", "/shop restore wings", ""),
                                fill("还原穿戴", "/shop restore worn", "")));
                if (admin) {
                    rows.add(
                            List.of(
                                    view("商品管理", "/shop admin"),
                                    view("上架表单", "/shop admin create"),
                                    fill("编辑商品", "/shop admin edit", "<编号>")));
                    rows.add(
                            List.of(
                                    fill(
                                            "手持物上架",
                                            "/shop admin put hand_item",
                                            "<名称> <数量> <单价> [说明]"),
                                    fill("下架", "/shop admin unlist", "<编号>")));
                }
            }
            case ADMIN -> {
                rows.add(
                        List.of(
                                view("经济看板", "/contribution admin economy"),
                                view("交付待核实", "/shop admin pending")));
                rows.add(
                        List.of(
                                view("玩家帮助", "/contribution help"),
                                view("商店管理", "/shop admin"),
                                view("商店命令", "/shop help")));
                rows.add(
                        List.of(
                                view("账户列表", "/contribution admin account list"),
                                view("全服流水", "/contribution history *")));
                rows.add(
                        List.of(
                                view("观测状态", "/contribution admin server telemetry"),
                                fill("运行诊断", "/contribution admin server diagnose", "")));
            }
            case ACCOUNT -> {
                rows.add(
                        List.of(
                                view("账户列表", "/contribution admin account list"),
                                fill("查余额", "/contribution query", "<玩家>"),
                                fill("查统计", "/contribution stats", "<玩家>")));
                rows.add(
                        List.of(
                                fill("查流水", "/contribution history", "<玩家或 *> [筛选条件]"),
                                fill("创建账户", "/contribution admin account create", "<UUID> <名称>")));
                rows.add(
                        List.of(
                                view("检查假人", "/contribution admin account bots"),
                                fill(
                                        "迁移账户",
                                        "/contribution admin account migrate",
                                        "<原 UUID> <新 UUID> confirm")));
            }
            case BALANCE -> {
                String fields = "<玩家> <数量> \"原因\" <计入总收入 true|false> [备注]";
                rows.add(
                        List.of(
                                fill("增加余额", "/contribution admin balance add", fields),
                                fill("扣减余额", "/contribution admin balance remove", fields)));
                rows.add(
                        List.of(
                                fill("查余额", "/contribution query", "<玩家>"),
                                fill("核对流水", "/contribution history", "<玩家>")));
            }
            case EVENT -> {
                rows.add(
                        List.of(
                                view("活动列表", "/contribution checkin events"),
                                fill(
                                        "创建活动",
                                        "/contribution admin event create",
                                        "<编号> \"标题\" <开始日> <结束日> <贡献值> [物品 数量]")));
                rows.add(
                        List.of(
                                fill(
                                        "扩展奖励",
                                        "/contribution admin event create-extension",
                                        "<编号> \"标题\" <开始日> <结束日> <提供者> <数据>")));
            }
            case SERVER -> {
                rows.add(
                        List.of(
                                fill("运行诊断", "/contribution admin server diagnose", ""),
                                view("观测状态", "/contribution admin server telemetry")));
                rows.add(List.of(fill("本服导出", "/contribution admin server telemetry export", "")));
            }
        }
        return rows;
    }

    static int show(CommandSourceStack source, Page page) {
        boolean admin = ContributionCommands.admin(source);
        if (page.restricted() && !admin) return 0;
        if (!RequestLimiter.allow(source)) {
            source.sendFailure(Component.literal("操作过快，请稍后重试"));
            return 0;
        }
        boolean console = source.getPlayer() == null;
        String tip =
                switch (page) {
                    case STOCK, SHOP -> "文字订单发送后直接执行，重试请用原回执。";
                    case HOME -> "可用 Tab 补全，例如 /contribution history type=SHOP_BUY";
                    case ADMIN -> "选择上方分组。管理操作沿用服务端权限。";
                    case ACCOUNT -> "迁移仅限主服控制台。先检查假人，再按提示清理。";
                    case BALANCE -> "数量填正数，中文原因用英文双引号。重试请用原回执。";
                    case EVENT -> "日期格式 YYYY-MM-DD，按主服配置时区。";
                    case SERVER -> "导出到当前世界的 contribution/telemetry/server/exports/。";
                };
        var text = Component.literal("▍" + page.title + " · 命令帮助").withColor(0x88D9FF);
        if (!console) text.append(Component.literal("   青色查看 · 金色填入").withColor(0xBBBBBB));
        for (var row : entries(page, admin)) {
            text.append("\n");
            int n = 0;
            for (var e : row) {
                if (n++ > 0) text.append(console ? "\n" : "  ·  ");
                text.append(e.render(console));
            }
        }
        text.append(Component.literal("\n" + tip).withColor(0xBBBBBB));
        source.sendSuccess(() -> text, false);
        return 1;
    }
}
