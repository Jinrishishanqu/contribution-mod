package cn.contribution.ui;

import cn.contribution.stock.StockTrading;
import cn.contribution.stock.StockView;

import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.dialog.ActionButton;
import net.minecraft.server.dialog.CommonButtonData;
import net.minecraft.server.dialog.action.StaticAction;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

/** One bounded snapshot per browsing player. Commands only reference the current page. */
final class StockDialogSession {
    private static final AtomicLong NEXT = new AtomicLong();
    private final Set<String> actions = new HashSet<>();
    private final Set<String> fields = new HashSet<>();
    long version;
    boolean clientBrief;
    String sort = "name", filter = "";
    int page, portfolioPage;
    boolean holdings;
    int range = 360, quantity = 1;
    StockView.Dashboard dashboard;
    StockView.Detail detail;

    StockDialogSession() {
        advance();
    }

    long advance() {
        actions.clear();
        fields.clear();
        return version = NEXT.incrementAndGet();
    }

    ActionButton button(String label, String action) {
        return button(DialogStyle.action(label), action);
    }

    ActionButton button(CommonButtonData label, String action) {
        actions.add(action);
        return command(label, "stock ui " + version + " " + action);
    }

    static ActionButton command(CommonButtonData label, String command) {
        return new ActionButton(
                label, Optional.of(new StaticAction(new ClickEvent.RunCommand("/" + command))));
    }

    ActionButton field(String label, String action, String input) {
        fields.add(action);
        var template =
                ContributionDialogs.template(
                        label, "stock ui " + version + " " + action + " $(" + input + ")");
        if (!input.equals("quantity")) return template;
        return new ActionButton(side(label, action.equals("buy")), template.action());
    }

    static CommonButtonData side(String label, boolean buy) {
        return side(label, buy, DialogStyle.HALF);
    }

    static CommonButtonData side(String label, boolean buy, int width) {
        return new CommonButtonData(
                Component.literal(label).withColor(buy ? DialogStyle.GOLD : DialogStyle.RED),
                Optional.empty(),
                width);
    }

    record Request(String verb, String argument) {}

    /**
     * Fixed arguments come only from controls that were actually rendered. Never echo a search into
     * a command.
     */
    Request parse(String raw) {
        String prefix = version + " ";
        if (raw == null
                || raw.length() > 112
                || !raw.startsWith(prefix)
                || raw.codePoints().anyMatch(Character::isISOControl)) return null;
        String control = raw.substring(prefix.length());
        int space = control.indexOf(' ');
        String verb = space < 0 ? control : control.substring(0, space);
        String argument = space < 0 ? "" : control.substring(space + 1).strip();
        if (!actions.contains(control) && !fields.contains(verb)) return null;
        if (argument.length() > 64) return null;
        return new Request(verb, argument);
    }

    static int shares(String value) {
        if (value.isEmpty() || value.length() > 5) return 0;
        int n = 0;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c < '0' || c > '9') return 0;
            n = n * 10 + c - '0';
        }
        return n > StockTrading.MAX_SHARES ? 0 : n;
    }

    void search(String filter) {
        this.filter = filter.strip().equalsIgnoreCase("all") ? "" : filter.strip();
        page = 0;
    }

    String parent() {
        return holdings ? "返回持仓" : "返回市场";
    }
}
