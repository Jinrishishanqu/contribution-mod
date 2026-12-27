package cn.contribution.raid;

import static cn.contribution.raid.RaidFrame.Tone.*;

import cn.contribution.raid.RaidFrame.Tone;

import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** The same board drives container cards and the optional native UI. */
final class RaidBoard {
    static final int PAGE_SIZE = 12;
    private final ServerPlayer player;
    private final RaidConsole console;
    private final boolean vanilla;
    private final String title, caption, balance;
    private final List<RaidFrame.Cell> cells = new ArrayList<>();
    private final Map<Integer, Runnable> handlers = new HashMap<>();
    private int index;

    RaidBoard(
            ServerPlayer p,
            RaidConsole console,
            boolean vanilla,
            String title,
            String caption,
            String balance) {
        player = p;
        this.console = console;
        this.vanilla = vanilla;
        this.title = title;
        this.caption = caption;
        this.balance = balance;
    }

    void add(
            int slot,
            String icon,
            String name,
            String subtitle,
            Tone tone,
            boolean selected,
            Runnable handler,
            String... lore) {
        cells.add(
                new RaidFrame.Cell(
                        slot,
                        icon,
                        name,
                        subtitle,
                        List.of(lore),
                        tone,
                        handler != null,
                        selected));
        if (handler != null) handlers.put(slot, handler);
    }

    void card(
            String icon,
            String name,
            String caption,
            Tone tone,
            Runnable handler,
            String... details) {
        if (index >= PAGE_SIZE) throw new IllegalStateException("Full raid page");
        int slot = 10 + index / 4 * 9 + index % 4 * 2;
        index++;
        add(slot, icon, name, caption, tone, false, handler, details);
    }

    void info(String icon, String name, String caption, String... details) {
        card(icon, name, caption, NORMAL, null, details);
    }

    void close() {
        add(8, "barrier", "关闭", "返回游戏", QUIET, false, () -> {});
    }

    void back(Runnable action) {
        add(45, "arrow", "返回", "返回上一页", NORMAL, false, action);
    }

    void primary(String icon, String title, String detail, Runnable action) {
        add(49, icon, title, detail, JADE, false, action);
    }

    void secondary(String icon, String title, String detail, Runnable action) {
        add(51, icon, title, detail, GOLD, false, action);
    }

    void danger(String title, String detail, Runnable action) {
        add(49, "red_concrete", title, detail, WARN, false, action);
    }

    void send() {
        console.send(
                player,
                vanilla,
                new RaidFrame(UUID.randomUUID(), title, caption, balance, cells),
                handlers);
    }
}
