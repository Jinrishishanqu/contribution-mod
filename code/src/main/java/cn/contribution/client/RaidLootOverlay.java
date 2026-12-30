package cn.contribution.client;

import static cn.contribution.client.UiKit.*;

import cn.contribution.raid.Goods;
import cn.contribution.text.DisplayText;

import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.item.ItemStack;

import java.util.Arrays;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Read-only. Vanilla owns the container geometry, cursor, tooltips and every input. */
final class RaidLootOverlay {
    private static final Pattern TITLE = Pattern.compile("搜寻 · .+ · (10|14) 格");
    private static final Map<String, Goods> GOODS =
            Arrays.stream(Goods.values())
                    .collect(
                            Collectors.toUnmodifiableMap(
                                    g -> "loot/" + g.key(), Function.identity()));
    private final ContainerScreen screen;
    private final int capacity;
    private final ItemStack[] previous = new ItemStack[26];
    private final Goods[] known = new Goods[26];

    private RaidLootOverlay(ContainerScreen screen, int capacity) {
        this.screen = screen;
        this.capacity = capacity;
    }

    // Read the capacity from the message arguments, independent of word order and language.
    static int capacity(Component title) {
        if (title.getContents() instanceof TranslatableContents text
                && DisplayText.LOOT_TITLE.equals(text.getKey())
                && text.getArgs().length == 2) {
            var arg = text.getArgs()[1];
            return switch (arg instanceof Component c ? c.getString() : String.valueOf(arg)) {
                case "10" -> 10;
                case "14" -> 14;
                default -> 0;
            };
        }
        // Older servers send a literal.
        var match = TITLE.matcher(title.getString());
        return match.matches() ? Integer.parseInt(match.group(1)) : 0;
    }

    static void register() {
        ScreenEvents.AFTER_INIT.register(
                (client, view, width, height) -> {
                    if (!(view instanceof ContainerScreen container)
                            || container.getMenu().slots.size() != 63) return;
                    int size = capacity(view.getTitle());
                    if (size == 0) return;
                    var overlay = new RaidLootOverlay(container, size);
                    ScreenEvents.afterExtract(view)
                            .register((s, g, x, y, d) -> overlay.draw(g, client.font));
                });
    }

    private static Goods loot(ItemStack stack) {
        if (stack.isEmpty()) return null;
        var data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) return null;
        var tag = data.copyTag();
        return tag.contains("contribution_raid")
                ? GOODS.get(tag.getStringOr("raid_slot", ""))
                : null;
    }

    private void draw(GuiGraphicsExtractor g, Font font) {
        var menu = screen.getMenu();
        int count = 0, total = 0;
        for (int i = 0; i < known.length; i++) {
            var stack = menu.getSlot(i + 28).getItem();
            if (stack != previous[i] || stack.isEmpty() && known[i] != null) {
                previous[i] = stack;
                known[i] = loot(stack);
            }
            if (known[i] != null) {
                count++;
                total += known[i].sale;
            }
        }
        boolean full = count >= capacity;
        boolean held = !menu.getCarried().isEmpty();
        String amount = count + " / " + capacity;
        int x = (screen.width - 176) / 2 - 134, y = (screen.height - 168) / 2;
        int color = full ? GOLD : JADE;
        if (x < 6 || y < 2) {
            if (y < 21) return;
            panel(g, screen.width / 2 - 88, y - 21, 176, 18, PANEL, EDGE);
            label(
                    g,
                    font,
                    "携行 " + amount + "   ·   可售 " + total + " 战备",
                    screen.width / 2 - 80,
                    y - 16,
                    160,
                    color);
            return;
        }
        panel(g, x, y, 126, 168, PANEL, EDGE);
        label(g, font, DisplayText.plain("本局携行"), x + 10, y + 11, 70, TEXT);
        label(g, font, amount, x + 116 - font.width(amount), y + 11, 56, color);
        for (int i = 0; i < capacity; i++) {
            int left = x + 10 + i * 107 / capacity, right = x + 9 + (i + 1) * 107 / capacity;
            g.fill(left, y + 29, right, y + 34, i < count ? color : EDGE);
        }
        label(g, font, DisplayText.plain("可售估值"), x + 10, y + 45, 106, MUTED);
        label(g, font, total + " 战备", x + 10, y + 60, 106, GOLD);
        g.fill(x + 10, y + 79, x + 116, y + 80, EDGE);
        label(
                g,
                font,
                held
                        ? DisplayText.plain("点空位放下")
                        : full ? DisplayText.plain("已满 · 可交换") : DisplayText.plain("Shift + 点击快取"),
                x + 10,
                y + 91,
                106,
                color);
        label(
                g,
                font,
                held ? DisplayText.plain("关窗放回原位") : DisplayText.plain("点两格交换物品"),
                x + 10,
                y + 106,
                106,
                TEXT);
        label(g, font, DisplayText.plain("撤离后存入仓库"), x + 10, y + 131, 106, MUTED);
        label(g, font, DisplayText.plain("保留或出售由你选"), x + 10, y + 146, 106, MUTED);
    }
}
