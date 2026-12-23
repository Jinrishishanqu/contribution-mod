package cn.contribution.ui;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.contents.objects.AtlasSprite;
import net.minecraft.resources.Identifier;
import net.minecraft.server.dialog.CommonButtonData;
import net.minecraft.server.dialog.body.DialogBody;
import net.minecraft.server.dialog.body.PlainMessage;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Server-only vanilla components. No font replacement, pack negotiation or client dependency. */
public final class DialogStyle {
    public static final int JADE = 0x67E1BE,
            GOLD = 0xFFD482,
            MUTED = 0xB4CACC,
            TEXT = 0xF0F4EC,
            RED = 0xFF9B91,
            GREEN = 0x76E2A1;
    static final int WIDTH = 282;
    private static final Map<String, String> ITEMS =
            Map.of(
                    "home",
                    "emerald",
                    "account",
                    "gold_ingot",
                    "history",
                    "book",
                    "industries",
                    "diamond_pickaxe",
                    "checkin",
                    "clock_00",
                    "ranking",
                    "golden_helmet",
                    "admin",
                    "comparator",
                    "shop",
                    "bundle",
                    "stock",
                    "spyglass",
                    "skin",
                    "diamond_chestplate");

    private DialogStyle() {}

    public static MutableComponent title(String text) {
        return Component.literal(text).withColor(GOLD).withStyle(style -> style.withBold(true));
    }

    public static MutableComponent icon(String key) {
        // Both choices are components. A vanilla language with no custom key formats only the
        // first argument. The optional pack supplies the second placeholder and the GUI atlas.
        var vanilla =
                Component.object(
                        new AtlasSprite(
                                Identifier.withDefaultNamespace("items"),
                                Identifier.withDefaultNamespace(
                                        "item/" + ITEMS.getOrDefault(key, "emerald"))),
                        Component.empty());
        var custom =
                Component.object(
                        new AtlasSprite(
                                Identifier.withDefaultNamespace("gui"),
                                Identifier.fromNamespaceAndPath("contribution", "ui/" + key)),
                        Component.empty());
        return Component.translatableWithFallback(
                "contribution.ui.symbol", "%1$s", vanilla, custom);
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

    public static CommonButtonData action(String label) {
        String key =
                switch (label) {
                    case "我的账户", "查看账户" -> "account";
                    case "我的流水", "查看流水", "全服流水" -> "history";
                    case "行业建设度与繁荣度", "行业建设度", "九行业简报", "各行业榜" -> "industries";
                    case "每日签到与活动", "签到" -> "checkin";
                    case "排行榜", "富豪榜" -> "ranking";
                    case "管理员功能", "商品管理" -> "admin";
                    case "我的股票" -> "stock";
                    case "我的展柜" -> "skin";
                    case "首页" -> "home";
                    default -> null;
                };
        int color =
                switch (label) {
                    case "关闭" -> MUTED;
                    case "确认定型", "保存", "应用到主手", "主手单件换装", "展示小物", "筛选" -> JADE;
                    case "买入", "领取待发物品" -> GOLD;
                    case "卖出", "下架", "删除", "确认删除" -> RED;
                    default -> label.startsWith("永久解锁") || label.startsWith("领取 ") ? GOLD : TEXT;
                };
        var caption = Component.empty();
        if (key != null) caption.append(icon(key)).append("  ");
        caption.append(Component.literal(label).withColor(color));
        return new CommonButtonData(
                caption,
                label.length() > 12 ? Optional.of(Component.literal(label)) : Optional.empty(),
                137);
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
        var caption = Component.empty();
        if (icon != null) caption.append(icon(icon)).append(" ");
        var title = Component.literal(name).withColor(TEXT);
        var value = Component.literal(detail).withColor(color);
        caption.append(priceFirst ? value : title).append("  ").append(priceFirst ? title : value);
        return new CommonButtonData(
                caption, Optional.of(Component.literal(tooltip).withColor(TEXT)), 137);
    }
}
