package cn.contribution.ui;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.dialog.ActionButton;
import net.minecraft.server.dialog.Dialog;
import net.minecraft.server.dialog.MultiActionDialog;
import net.minecraft.server.level.ServerPlayer;

import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * Server-issued, short-lived return paths between independently queried native views. Never cache a
 * rendered dialog, text input, administrative form or purchase confirmation.
 */
public final class DialogLinks {
    private DialogLinks() {}

    private static final String VISIT = "contribution ui visit ";
    private static final String MARK = VISIT + "/";
    private static final Pattern READ =
            Pattern.compile(
                    "contribution hub(?: results)?|monthly|chronicle (?:hall|timeline)|mail"
                        + " unread|task detail -?[0-9]+|stock (?:record"
                        + " detail|compare|events)|mail(?: view [0-9]+(?:"
                        + " (?:inbox|archive|letters|sent|unread|notices) [0-9]+)?)?|weekly(?: now|"
                        + " (?:view|highlights) [0-9]+)?|event(?: history| view [0-9]+)?|facility"
                        + " (?:view [0-9]+|ticket [0-9]+|todo|reported)|chronicle (?:view"
                        + " [0-9]+|challenge|tickets(?: [A-Za-z0-9_]{1,16})?)|task(?:"
                        + " challenge)?|stock (?:news|watch|album(?: [A-Za-z0-9_]{1,16}(?:"
                        + " [0-9]+)?)?|record|report [0-9]+)|shop (?:auction|preview"
                        + " [0-9]+)|honor(?: list)?|profile(?: view [A-Za-z0-9_]{1,16}| album(?:"
                        + " [A-Za-z0-9_]{1,16}(?: [a-zA-Z_0-9-]{1,40}(?: [0-9]+)?)?)?)?");
    private static final Map<UUID, Ticket> opened = new HashMap<>();
    private static final Map<UUID, Hop> pending = new HashMap<>();

    private record Ticket(long created, Map<String, Hop> choices) {}

    private record Hop(long started, String target, List<String> trail) {}

    static void forget(UUID id) {
        opened.remove(id);
        pending.remove(id);
    }

    static void clear() {
        opened.clear();
        pending.clear();
    }

    static boolean readable(String command) {
        return command.length() <= 112 && READ.matcher(command).matches();
    }

    private static String root(String command) {
        int space = command.indexOf(' ');
        return space < 0 ? command : command.substring(0, space);
    }

    /** Invoked by the view builder, possibly on a DB thread. No mutable session access here. */
    public static MultiActionDialog origin(String replay, Dialog dialog) {
        var page = (MultiActionDialog) dialog;
        if (!readable(replay)) return page;
        var buttons = new ArrayList<ActionButton>();
        for (var button : page.actions()) {
            var target = DialogStyle.command(button);
            boolean preview = replay.equals("shop auction") && target.startsWith("shop preview ");
            if (readable(target) && (preview || !root(target).equals(root(replay)))) {
                button = StockDialogSession.command(button.button(), MARK + replay + " /" + target);
            }
            buttons.add(button);
        }
        return new MultiActionDialog(page.common(), buttons, page.exitAction(), page.columns());
    }

    static boolean matches(Dialog page, String target) {
        if (!(page.common().title().getContents() instanceof TranslatableContents t)) return false;
        String key = t.getKey();
        String root = root(target);
        return key.equals(DialogStyle.DIALOG_MARKER + "." + root)
                || root.equals("contribution") && key.endsWith(".home")
                || root.equals("monthly")
                        && (key.endsWith(".weekly")
                                || key.endsWith(".profile")
                                || key.endsWith(".industries")
                                || key.endsWith(".tickets"))
                || target.equals("shop auction") && key.endsWith(".auction")
                || target.startsWith("shop preview ") && key.endsWith(".skin")
                || root.equals("task") && key.endsWith(".challenge");
    }

    private static String label(String origin) {
        return switch (root(origin)) {
            case "contribution" -> origin.endsWith("results") ? "返回结果" : "返回待办";
            case "mail" -> origin.equals("mail") ? "返回收件箱" : "返回邮件";
            case "stock" -> origin.startsWith("stock album") ? "返回纪念册" : "返回市场资讯";
            case "task" -> origin.equals("task") ? "返回任务大厅" : "返回全服挑战";
            case "shop" -> "返回拍卖场";
            case "weekly" -> "返回周报";
            case "event" -> "返回活动";
            case "chronicle" -> "返回大事记";
            case "profile" -> origin.startsWith("profile album") ? "返回图鉴" : "返回主页";
            default -> "返回上级";
        };
    }

    public static Dialog prepare(ServerPlayer player, Dialog dialog) {
        return prepare(player.getUUID(), dialog, System.nanoTime());
    }

    // Only commands from controls on the page actually sent to this player are callable.
    // Re-query each parent with the player's current permissions, even when using Escape.
    static Dialog prepare(UUID id, Dialog dialog, long now) {
        opened.remove(id);
        var hop = pending.remove(id);
        if (!(dialog instanceof MultiActionDialog page)) return dialog;
        var trail =
                hop != null
                                && now - hop.started < TimeUnit.SECONDS.toNanos(15)
                                && matches(page, hop.target)
                        ? hop.trail
                        : List.<String>of();
        var choices = new HashMap<String, Hop>();
        var actions = new ArrayList<ActionButton>();
        for (var button : page.actions()) {
            String raw = DialogStyle.command(button);
            if (raw.startsWith(MARK)) {
                int sep = raw.indexOf(" /", MARK.length());
                if (sep < 0) throw new IllegalStateException("Missing page destination");
                String origin = raw.substring(MARK.length(), sep), target = raw.substring(sep + 2);
                if (!readable(origin) || !readable(target))
                    throw new IllegalStateException("Unsafe destination");
                var path = new ArrayList<>(trail);
                if (path.size() >= 5) path.removeFirst();
                path.add(origin);
                var token = UUID.randomUUID().toString();
                choices.put(token, new Hop(now, target, List.copyOf(path)));
                button = StockDialogSession.command(button.button(), VISIT + token);
            }
            actions.add(button);
        }
        var exit = page.exitAction().orElse(null);
        if (!trail.isEmpty()) {
            String origin = trail.getLast();
            // Keep access to the target module's own directory when reassigning Escape.
            var previousExit = DialogStyle.command(exit);
            if (!previousExit.isEmpty()
                    && actions.stream()
                            .noneMatch(b -> DialogStyle.command(b).equals(previousExit))) {
                actions.add(exit);
            }
            if (trail.size() == 1) exit = CommunityDialogs.link(label(origin), origin);
            else {
                String token = UUID.randomUUID().toString();
                choices.put(
                        token,
                        new Hop(now, origin, List.copyOf(trail.subList(0, trail.size() - 1))));
                exit = CommunityDialogs.link(label(origin), VISIT + token);
            }
        }
        if (!choices.isEmpty()) opened.put(id, new Ticket(now, Map.copyOf(choices)));
        if (choices.isEmpty() && trail.isEmpty()) return dialog;
        return DialogStyle.withExit(page.common(), actions, exit, page.columns());
    }

    static String select(UUID id, String token, long now) {
        Ticket ticket = opened.get(id);
        if (ticket == null || now - ticket.created >= TimeUnit.MINUTES.toNanos(10)) {
            opened.remove(id);
            return null;
        }
        Hop hop = ticket.choices.get(token);
        if (hop == null) return null;
        opened.remove(id);
        pending.put(id, new Hop(now, hop.target, hop.trail));
        return hop.target;
    }

    static int visit(CommandSourceStack src, String token) {
        var player = src.getPlayer();
        String target = select(player.getUUID(), token, System.nanoTime());
        if (target == null) return CommunityDialogs.fail(src, "页面已更新，请重新打开原页面。");
        src.getServer()
                .getCommands()
                .performPrefixedCommand(player.createCommandSourceStack(), target);
        return 1;
    }
}
