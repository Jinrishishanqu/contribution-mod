package cn.contribution.title;

import cn.contribution.reward.DeliveryService;
import cn.contribution.title.TitleCatalog.Kind;
import cn.contribution.title.TitleService.Board;
import cn.contribution.title.TitleService.Result;
import cn.contribution.title.TitleService.Status;
import cn.contribution.ui.DialogStyle;

import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.dialog.ActionButton;
import net.minecraft.server.dialog.CommonButtonData;
import net.minecraft.server.dialog.MultiActionDialog;
import net.minecraft.server.dialog.action.StaticAction;
import net.minecraft.server.dialog.body.DialogBody;
import net.minecraft.server.dialog.body.ItemBody;
import net.minecraft.server.dialog.body.PlainMessage;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** All page actions are explicit fixed commands understood by the vanilla client. */
final class TitleDialogs {
    private static final int PAGE_SIZE = 6;

    private TitleDialogs() {}

    private static ActionButton action(CommonButtonData label, String command) {
        return new ActionButton(
                label, Optional.of(new StaticAction(new ClickEvent.RunCommand("/" + command))));
    }

    private static ActionButton button(String label, String command) {
        return action(DialogStyle.action(label), command);
    }

    private static MultiActionDialog dialog(
            String title, List<DialogBody> body, List<ActionButton> buttons, ActionButton back) {
        return DialogStyle.page("honor", title, body, List.of(), buttons, back, 2);
    }

    private static String progress(Status s) {
        var e = s.title();
        return switch (e.kind()) {
            case RANK -> s.progress() == 0 ? "暂未进入前十" : "当前第 " + s.progress() + " 名";
            case MANUAL -> s.available() ? "已获授" : "等待授予";
            case SHOP -> s.available() ? "已解锁" : "尚未解锁";
            default -> s.progress() + " / " + e.target();
        };
    }

    private static ActionButton entry(Status s) {
        var title = s.title();
        String label =
                s.active()
                        ? "佩戴中"
                        : s.selected() ? "已暂停" : s.available() ? "可用" : title.kind().label;
        var caption =
                Component.literal(title.name())
                        .withColor(s.available() ? DialogStyle.TEXT : DialogStyle.MUTED)
                        .append(
                                Component.literal("  " + label)
                                        .withColor(
                                                s.active()
                                                        ? DialogStyle.GOLD
                                                        : s.available()
                                                                ? DialogStyle.JADE
                                                                : DialogStyle.MUTED));
        var tip = Component.literal(title.hint() + "\n" + progress(s));
        return action(
                new CommonButtonData(caption, Optional.of(tip), DialogStyle.HALF),
                "honor detail " + title.key());
    }

    static MultiActionDialog list(Board board, boolean owned, int requested) {
        if (board.entries().isEmpty()) return receipt(new Result(false, "尚未建立贡献值账户，请稍后重试。"));
        var unlocked = board.entries().stream().filter(Status::available).toList();
        var entries = owned ? unlocked : board.entries();
        int pages = Math.max(1, (entries.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        int page = Math.max(1, Math.min(requested, pages));
        var selected = board.current();
        String wearing =
                selected == null
                        ? "未佩戴"
                        : "「"
                                + selected.title().name()
                                + "」"
                                + (selected.active() ? "" : " · 已暂停展示");
        var body = new ArrayList<DialogBody>();
        body.add(
                new PlainMessage(
                        Component.literal("当前  " + wearing)
                                .withColor(DialogStyle.GOLD)
                                .append(
                                        Component.literal(
                                                        "\n已解锁 "
                                                                + unlocked.size()
                                                                + " / "
                                                                + board.entries().size()
                                                                + "   ·   点击称号查看条件")
                                                .withColor(DialogStyle.TEXT)),
                        DialogStyle.WIDTH));
        if (entries.isEmpty()) body.add(DialogStyle.body("暂无可用称号。打开全部图鉴，查看建设、挖掘和历史贡献的解锁进度。"));
        var controls = new ArrayList<ActionButton>();
        int start = (page - 1) * PAGE_SIZE;
        for (int i = start; i < Math.min(entries.size(), start + PAGE_SIZE); i++)
            controls.add(entry(entries.get(i)));
        String route = owned ? "honor owned " : "honor list ";
        if (page > 1) controls.add(button("上一页", route + (page - 1)));
        if (page < pages) controls.add(button("下一页", route + (page + 1)));
        controls.add(owned ? button("全部图鉴", "honor list") : button("已解锁", "honor owned"));
        if (selected != null) controls.add(button("摘下称号", "honor clear"));
        controls.add(button("查看名片", "honor card"));
        controls.add(button("我的展柜", "shop showcase"));

        return dialog(
                (owned ? "我的称号" : "称号图鉴") + "  ·  " + page + " / " + pages,
                body,
                controls,
                button("贡献值首页", "contribution"));
    }

    static MultiActionDialog detail(Board board, String key) {
        Status s = board.find(key);
        if (s == null) return receipt(new Result(false, "找不到称号，请重新打开图鉴。"));
        var title = s.title();
        var body = new ArrayList<DialogBody>();
        var info =
                Component.literal(title.kind().label + "  ·  " + progress(s))
                        .withColor(DialogStyle.GOLD)
                        .append(Component.literal("\n" + title.hint()).withColor(DialogStyle.TEXT));
        var label = new PlainMessage(info, 238);
        var icon = DeliveryService.findItem(title.display().icon());
        if (icon == null) body.add(label);
        else
            body.add(
                    new ItemBody(
                            ItemStackTemplate.fromNonEmptyStack(new ItemStack(icon)),
                            Optional.of(label),
                            false,
                            false,
                            32,
                            32));
        String note =
                switch (title.kind()) {
                    case RANK -> "只计正收入账户，同分按排行榜顺序。跌出后暂停展示，重回榜内自动恢复。";
                    case INCOME -> "按历史总收入计算。消费不影响解锁进度。";
                    case ACTIVITY -> "按累计活跃进度的整数部分计算，包括尚未发放的进度。";
                    case INDUSTRY -> "以个人行业统计为准，未入库的操作稍后可见。";
                    case PLACED, MINED -> "按个人方块统计计算，重复操作的贡献值计分另有冷却。";
                    case MANUAL -> "管理员授予后可自行佩戴，撤回时自动摘下。";
                    case SHOP -> "已购称号永久保留。商店和图鉴共用一个展示位。";
                };
        body.add(DialogStyle.body(note + "\n佩戴后，称号会出现在头顶名牌、展柜和名片。"));
        var controls = new ArrayList<ActionButton>();
        if (s.selected()) controls.add(button("摘下称号", "honor clear"));
        else if (s.available()) controls.add(button("佩戴称号", "honor equip " + title.key()));
        else if (title.kind() == Kind.SHOP) controls.add(button("前往商店", "shop"));
        var back = button("返回图鉴", "honor list " + (1 + board.entries().indexOf(s) / PAGE_SIZE));
        controls.add(button("我的称号", "honor"));
        return dialog(title.name(), body, controls, back);
    }

    static MultiActionDialog receipt(Result result) {
        var back = button("我的称号", "honor");
        return dialog(
                result.success() ? "称号已更新" : "称号未变更",
                List.of(
                        DialogStyle.line(
                                result.message(),
                                result.success() ? DialogStyle.JADE : DialogStyle.RED)),
                List.of(
                        button("全部图鉴", "honor list"),
                        button("查看名片", "honor card"),
                        button("我的展柜", "shop showcase")),
                back);
    }
}
