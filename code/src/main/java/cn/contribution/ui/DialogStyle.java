package cn.contribution.ui;

import cn.contribution.text.DisplayText;

import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.contents.objects.AtlasSprite;
import net.minecraft.resources.Identifier;
import net.minecraft.server.dialog.*;
import net.minecraft.server.dialog.action.StaticAction;
import net.minecraft.server.dialog.body.DialogBody;
import net.minecraft.server.dialog.body.PlainMessage;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Server-only vanilla components. No font replacement, pack negotiation or client dependency. */
public final class DialogStyle {
    public static final int JADE = 0x85DBBD,
            GOLD = 0xFFCF78,
            MUTED = 0xB6C0CE,
            TEXT = 0xF6F3EA,
            RED = 0xFF9994,
            GREEN = 0x87DEAE;
    public static final int WIDTH = 282, HALF = 137;
    public static final String DIALOG_MARKER = "contribution.ui.dialog";

    // Inline dialog text accepts atlas sprites. An inventory renderer can also display a
    // block model or a dynamic item (for example, a clock) in the same navigation slot.
    private record Icon(String model, String sprite) {
        Icon(String item) {
            this(item, item);
        }
    }

    private static final Map<String, Icon> ITEMS =
            Map.ofEntries(
                    Map.entry("home", new Icon("beacon", "emerald")),
                    Map.entry("account", new Icon("gold_ingot")),
                    Map.entry("history", new Icon("book")),
                    Map.entry("industries", new Icon("diamond_pickaxe")),
                    Map.entry("checkin", new Icon("clock", "clock_00")),
                    Map.entry("ranking", new Icon("golden_helmet")),
                    Map.entry("admin", new Icon("command_block", "comparator")),
                    Map.entry("shop", new Icon("chest", "bundle")),
                    Map.entry("stock", new Icon("spyglass")),
                    Map.entry("skin", new Icon("diamond_chestplate")),
                    Map.entry("receipt", new Icon("feather")),
                    Map.entry("tickets", new Icon("map")),
                    Map.entry("album", new Icon("enchanted_book")),
                    Map.entry("community", new Icon("bell")),
                    Map.entry("task", new Icon("writable_book")),
                    Map.entry("honor", new Icon("name_tag")),
                    Map.entry("profile", new Icon("armor_stand")),
                    Map.entry("mail", new Icon("paper")),
                    Map.entry("event", new Icon("firework_rocket")),
                    Map.entry("weekly", new Icon("written_book")),
                    Map.entry("facility", new Icon("piston", "redstone")),
                    Map.entry("chronicle", new Icon("bookshelf", "knowledge_book")),
                    Map.entry("auction", new Icon("anvil", "mace")),
                    Map.entry("lottery", new Icon("ender_eye")),
                    Map.entry("challenge", new Icon("nether_star")));

    private static Icon definition(String key) {
        return ITEMS.getOrDefault(key, ITEMS.get("home"));
    }

    public static Set<String> iconKeys() {
        return ITEMS.keySet();
    }

    /** Retained for integrations that queried the optional custom GUI atlas. */
    @Deprecated
    public static boolean hasSprite(String key) {
        return false;
    }

    public static String vanillaItem(String key) {
        return definition(key).sprite();
    }

    public static Identifier inventoryItem(String key) {
        return Identifier.withDefaultNamespace(definition(key).model());
    }

    public static String cut(String text, int maxCodePoints) {
        if (maxCodePoints <= 0) return "";
        if (text.length() <= maxCodePoints
                || text.codePointCount(0, text.length()) <= maxCodePoints) return text;
        return text.substring(0, text.offsetByCodePoints(0, maxCodePoints - 1)) + "…";
    }

    public static MutableComponent header(String key, String text) {
        // Native screens resolve the fallback without a language pack. Only our dialogs
        // carry this presentation marker, so other mods' controls keep their own themes.
        return Component.translatableWithFallback(
                DIALOG_MARKER + "." + key, "%1$s  %2$s", icon(key), title(text));
    }

    public static PlainMessage line(String text, int color) {
        return new PlainMessage(Component.literal(text).withColor(color), WIDTH);
    }

    public static List<DialogBody> compact(List<DialogBody> bodies) {
        if (bodies.size() < 2) return List.copyOf(bodies);
        var result = new ArrayList<DialogBody>();
        MutableComponent block = null;
        int width = 0;
        for (var body : bodies) {
            if (body instanceof PlainMessage p) {
                if (block == null || p.width() != width) {
                    block = Component.empty();
                    width = p.width();
                    result.add(new PlainMessage(block, width));
                } else block.append("\n");
                block.append(p.contents());
            } else {
                block = null;
                result.add(body);
            }
        }
        return List.copyOf(result);
    }

    static String command(ActionButton button) {
        if (button != null
                && button.action().orElse(null) instanceof StaticAction a
                && a.value() instanceof ClickEvent.RunCommand run)
            return run.command().replaceFirst("^/", "");
        return "";
    }

    public enum Role {
        ACTION,
        RECORD,
        PREVIOUS,
        NEXT,
        PRIMARY,
        REFRESH,
        ACCENT
    }

    public enum Layout {
        DIRECTORY,
        LIST,
        DETAIL,
        FORM
    }

    private static final String ROLE = "contribution.ui.role.", LAYOUT = "contribution.ui.layout.";

    // Use vanilla translatable fallbacks so an unmodified client renders the original text.
    public static CommonButtonData role(CommonButtonData data, Role role) {
        var label =
                Component.translatableWithFallback(
                        ROLE + role.name(), "%s", original(data.label()));
        return new CommonButtonData(label, data.tooltip(), data.width());
    }

    public static Component original(Component label) {
        if (label.getContents()
                        instanceof net.minecraft.network.chat.contents.TranslatableContents t
                && t.getKey().startsWith(ROLE)
                && t.getArgs().length == 1
                && t.getArgs()[0] instanceof Component c) return c;
        return label;
    }

    // A vanilla client reads both lines on hover. A PageTile can place the second line
    // under the title without parsing player-supplied names or duplicating the title.
    private static final String RECORD_HINT = "contribution.ui.record_hint";

    public static CommonButtonData recordButton(Component title, Component detail) {
        var hint = Component.translatableWithFallback(RECORD_HINT, "%s\n%s", title, detail);
        return role(new CommonButtonData(title, Optional.of(hint), WIDTH), Role.RECORD);
    }

    public static Optional<Component> recordDetail(CommonButtonData data) {
        if (data.tooltip().isPresent()
                && data.tooltip().get().getContents()
                        instanceof net.minecraft.network.chat.contents.TranslatableContents t
                && RECORD_HINT.equals(t.getKey())
                && t.getArgs().length == 2
                && t.getArgs()[1] instanceof Component detail) return Optional.of(detail);
        return Optional.empty();
    }

    public static Role role(ActionButton item) {
        if (item.button().label().getContents()
                instanceof net.minecraft.network.chat.contents.TranslatableContents t) {
            for (Role r : Role.values()) if (t.getKey().equals(ROLE + r.name())) return r;
        }
        return Role.ACTION;
    }

    public static Layout layout(MultiActionDialog page) {
        if (page.common().title().getContents()
                        instanceof net.minecraft.network.chat.contents.TranslatableContents t
                && t.getArgs().length >= 2
                && t.getArgs()[1] instanceof Component c
                && c.getContents()
                        instanceof net.minecraft.network.chat.contents.TranslatableContents value)
            for (Layout layout : Layout.values())
                if (value.getKey().equals(LAYOUT + layout.name())) return layout;
        return Layout.DETAIL;
    }

    private static ActionButton classify(ActionButton b, boolean directory) {
        if (role(b) != Role.ACTION) return b;
        var hint = b.button().tooltip();
        Role r;
        if (b.action().orElse(null) instanceof net.minecraft.server.dialog.action.CommandTemplate)
            r = Role.PRIMARY;
        else if (directory
                || hint.isPresent()
                        && !hint.get().getString().equals(b.button().label().getString().strip()))
            r = Role.RECORD;
        else {
            int color = tone(b.button().label().getString().strip());
            r = color == JADE || color == GOLD ? Role.ACCENT : Role.ACTION;
        }
        return new ActionButton(role(b.button(), r), b.action());
    }

    static MultiActionDialog withExit(
            CommonDialogData data, List<ActionButton> actions, ActionButton exit, int columns) {
        if (actions.isEmpty()) {
            var close = new ActionButton(action("关闭"), Optional.empty());
            actions = List.of(exit == null ? close : exit);
            if (exit == null) exit = close;
        }
        String target = command(exit);
        if (!target.isEmpty() && actions.size() > 1) {
            var filtered = actions.stream().filter(b -> !target.equals(command(b))).toList();
            if (!filtered.isEmpty()) actions = filtered;
        }
        return new MultiActionDialog(
                data, List.copyOf(actions), Optional.ofNullable(exit), columns);
    }

    /**
     * The explicit ui_vanilla route keeps the native renderer even with our client installed. The
     * header stays visible as-is, but does not present a top-level layout marker.
     */
    static Dialog nativeView(Dialog dialog) {
        if (!(dialog instanceof MultiActionDialog page)) return dialog;
        var data = page.common();
        var nativeData =
                new CommonDialogData(
                        Component.empty().append(data.title()),
                        data.externalTitle(),
                        data.canCloseWithEscape(),
                        data.pause(),
                        data.afterAction(),
                        data.body(),
                        data.inputs());
        return new MultiActionDialog(nativeData, page.actions(), page.exitAction(), page.columns());
    }

    public static MultiActionDialog page(
            String key,
            String title,
            List<DialogBody> bodies,
            List<Input> inputs,
            List<ActionButton> actions,
            ActionButton exit,
            int columns) {
        boolean directory = key.equals("community") && inputs.isEmpty();
        var typed = actions.stream().map(b -> classify(b, directory)).toList();
        Layout layout =
                directory
                        ? Layout.DIRECTORY
                        : !inputs.isEmpty()
                                ? Layout.FORM
                                : typed.stream().anyMatch(b -> role(b) == Role.RECORD)
                                        ? Layout.LIST
                                        : Layout.DETAIL;
        var heading =
                Component.translatableWithFallback(
                        DIALOG_MARKER + "." + key,
                        "%1$s  %2$s",
                        icon(key),
                        Component.translatableWithFallback(
                                LAYOUT + layout.name(),
                                "%s",
                                key.equals("skin") || key.equals("shop")
                                        ? DisplayText.of(title)
                                                .withColor(GOLD)
                                                .withStyle(style -> style.withBold(true))
                                        : title(title)));
        var data =
                new CommonDialogData(
                        heading,
                        Optional.empty(),
                        true,
                        false,
                        DialogAction.CLOSE,
                        compact(bodies),
                        List.copyOf(inputs));
        return withExit(data, typed, exit, columns);
    }

    private DialogStyle() {}

    public static MutableComponent title(String text) {
        return Component.literal(text).withColor(GOLD).withStyle(style -> style.withBold(true));
    }

    public static MutableComponent icon(String key) {
        return Component.object(
                new AtlasSprite(
                        Identifier.withDefaultNamespace("items"),
                        Identifier.withDefaultNamespace("item/" + vanillaItem(key))),
                Component.empty());
    }

    public static MutableComponent line(String text) {
        int color = TEXT;
        if (text.startsWith("暂无")
                || text.startsWith("当前没有")
                || text.startsWith("仅预览")
                || text.startsWith("UUID")) color = MUTED;
        if (text.startsWith("余额")
                || text.startsWith("现价")
                || text.startsWith("24h")
                || text.startsWith("第 ")) color = GOLD;
        if (text.startsWith("当日涨跌") || text.startsWith("较前 "))
            color = text.contains("+") ? RED : text.contains("-") ? GREEN : TEXT;
        if (text.startsWith("核算日")
                || text.contains(" · 扶持")
                || text.startsWith("活跃日扶持")
                || text.startsWith("今日在线")) color = JADE;
        if (text.contains("不可用") || text.contains("失败") || text.contains("不足")) color = RED;
        return Component.literal(text).withColor(color);
    }

    public static PlainMessage body(String text) {
        if (!text.isEmpty() && text.codePoints().allMatch(c -> c >= 0x2800 && c <= 0x28ff))
            return new PlainMessage(DialogTable.text(text).copy().withColor(JADE), WIDTH);
        return new PlainMessage(line(text), WIDTH);
    }

    // A separate PlainMessage per line incurs large native gaps and pushes the
    // market listings below the fold. Preserve each line's styling within one block.
    static List<DialogBody> paragraph(List<String> lines, boolean tabular) {
        if (lines.isEmpty()) return List.of();
        var block = Component.empty();
        for (String line : lines) {
            if (!block.getSiblings().isEmpty()) block.append("\n");
            block.append((tabular ? table(line) : body(line)).contents());
        }
        return List.of(new PlainMessage(block, WIDTH));
    }

    static PlainMessage table(String text) {
        if (!text.contains(" | ")) return body(text);
        var row = Component.empty();
        String[] cells = text.split(" \\| ", -1);
        boolean header =
                switch (cells[0].strip()) {
                    case "行业", "名次", "时间" -> true;
                    default -> false;
                };
        for (int i = 0; i < cells.length; i++) {
            if (i > 0) row.append(DialogTable.text("│").copy().withColor(0x668E92));
            int color = header ? JADE : i == 0 ? GOLD : TEXT;
            if (!header && cells.length == 6 && i == 2)
                color = cells[i].strip().startsWith("-") ? RED : GREEN;
            row.append(DialogTable.text(cells[i]).copy().withColor(color));
        }
        return new PlainMessage(row, WIDTH);
    }

    public static String iconKey(String label) {
        return switch (label) {
            case "我的账户", "查看账户", "账户概览", "个人账户" -> "account";
            case "我的流水", "查看流水", "全服流水", "流水明细" -> "history";
            case "贡献回执" -> "receipt";
            case "任务大厅", "我的任务", "任务列表" -> "task";
            case "全服挑战", "本周挑战" -> "challenge";
            case "服务器社区", "返回社区", "社区" -> "community";
            case "服务器邮局", "邮局", "收件箱", "写信", "玩家来信", "未读邮件" -> "mail";
            case "活动中心", "近期活动", "我的活动" -> "event";
            case "服务器周报", "本周预览", "往期周报" -> "weekly";
            case "个人主页", "我的主页", "收藏图鉴", "我的图鉴" -> "profile";
            case "设施管理", "设施管理系统", "我的待办" -> "facility";
            case "服务器大事记", "大事记" -> "chronicle";
            case "活动纪念票", "我的纪念票" -> "tickets";
            case "股东纪念册" -> "album";
            case "行业建设度与繁荣度", "行业建设度", "九行业简报", "各行业榜" -> "industries";
            case "每日签到与活动", "每日签到", "签到", "签到奖励" -> "checkin";
            case "排行榜", "富豪榜" -> "ranking";
            case "管理员功能", "商品管理" -> "admin";
            case "股票市场", "我的股票", "市场快讯", "我的自选", "市场资讯", "自选股" -> "stock";
            case "系统商店", "商店", "返回商店" -> "shop";
            case "拍卖", "三日拍卖", "拍卖场", "三日拍卖场" -> "auction";
            case "抽奖", "商店抽奖" -> "lottery";
            case "我的展柜", "皮肤预览" -> "skin";
            case "我的称号", "称号", "称号与名片" -> "honor";
            case "首页", "贡献值首页", "贡献值系统" -> "home";
            default -> null;
        };
    }

    static String section(String title) {
        String key = iconKey(title);
        if (key != null) return key;
        if (title.contains("行业")) return "industries";
        if (title.contains("称号") || title.contains("名片")) return "honor";
        if (title.contains("活动纪念票")) return "tickets";
        if (title.contains("股东纪念册")) return "album";
        if (title.contains("全服挑战")) return "challenge";
        if (title.contains("任务") || title.contains("委托")) return "task";
        if (title.contains("流水") || title.contains("回执")) return "history";
        if (title.contains("榜")) return "ranking";
        if (title.contains("签到")) return "checkin";
        if (title.contains("挑战")) return "challenge";
        if (title.contains("竞拍") || title.contains("拍卖")) return "auction";
        if (title.contains("奖池") || title.contains("抽奖")) return "lottery";
        if (title.contains("商店") || title.contains("商品")) return "shop";
        if (title.contains("股")
                || title.contains("市场")
                || title.contains("持仓")
                || title.contains("行情")
                || title.contains("公司")) return "stock";
        return "account";
    }

    private static boolean starts(String text, String... choices) {
        for (String p : choices) if (text.startsWith(p)) return true;
        return false;
    }

    public static int tone(String label) {
        if (starts(
                label, "保存并下架", "确认撤单", "确认删除", "删除", "永久删除", "撤回", "确认撤回", "封存", "确认封存", "撤下",
                "确认撤下", "放弃", "取消活动", "确认取消", "退出活动", "下架", "卖出", "拒收", "确认卖出", "确认放弃", "确认退出"))
            return RED;
        if (starts(
                label, "确认扣", "确认发布 · ", "永久解锁", "买入", "确认买入", "领取", "确认购买", "确认出价", "确认竞拍", "抽一次",
                "出价")) return GOLD;
        if (starts(
                label, "确认", "保存", "核对", "发布", "提交", "新增设施", "查看当前进度", "接取任务", "报名参加", "现场签到",
                "已修好", "佩戴称号", "应用到主手", "鞘翅换装", "穿戴栏换装", "头部换装", "展示小物", "筛选", "写信", "新建", "创建",
                "人偶试穿", "免费试穿")) return JADE;
        if (starts(label, "关闭", "取消", "返回", "上一页", "下一页")) return MUTED;
        return TEXT;
    }

    public static CommonButtonData action(String label) {
        return action(label, HALF);
    }

    public static CommonButtonData action(String label, int width) {
        String key = iconKey(label);
        var caption = Component.empty();
        if (key != null) caption.append(icon(key)).append("  ");
        caption.append(Component.literal(label).withColor(tone(label)));
        int estimated =
                label.codePoints().map(cp -> cp < 128 ? 6 : 10).sum() + (key == null ? 0 : 15);
        Role type =
                switch (label) {
                    case "上一页" -> Role.PREVIOUS;
                    case "下一页" -> Role.NEXT;
                    default ->
                            label.startsWith("刷新")
                                    ? Role.REFRESH
                                    : label.startsWith("确认") ? Role.PRIMARY : Role.ACTION;
                };
        var button =
                new CommonButtonData(
                        caption,
                        estimated > width - 12
                                ? Optional.of(Component.literal(label))
                                : Optional.empty(),
                        width);
        return type == Role.ACTION ? button : role(button, type);
    }

    static CommonButtonData entry(
            String icon, String name, String detail, int color, String tooltip) {
        return entry(icon, name, detail, color, tooltip, false);
    }

    static CommonButtonData entry(
            String icon,
            String name,
            String detail,
            int color,
            String tooltip,
            boolean priceFirst) {
        return spriteEntry(
                icon == null ? null : icon(icon), name, detail, color, tooltip, priceFirst);
    }

    static CommonButtonData spriteEntry(
            Component preview,
            String name,
            String detail,
            int color,
            String tooltip,
            boolean priceFirst) {
        var caption = Component.empty();
        if (preview != null) caption.append(preview).append(" ");
        var title = DisplayText.label(name).withColor(TEXT);
        var value = Component.literal(detail).withColor(color);
        caption.append(priceFirst ? value : title).append("  ").append(priceFirst ? title : value);
        return new CommonButtonData(
                caption, Optional.of(DisplayText.of(tooltip).withColor(TEXT)), 137);
    }
}
