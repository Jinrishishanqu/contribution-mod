package cn.contribution.client;

import cn.contribution.ui.ContributionUiNetwork.Action;

import java.util.ArrayList;
import java.util.List;

/** Place by function, independent of the order in which a server sends the controls. */
record AccountFooter(int top, List<Slot> slots, int rangeX, int rangeWidth) {
    record Slot(Action action, int x, int y, int width) {}

    private static final int GAP = UiKit.NAV_GAP, BUTTON = UiKit.NAV_WIDTH, STEP = BUTTON + GAP;

    static AccountFooter layout(
            String view, List<Action> actions, int left, int right, int height) {
        var slots = new ArrayList<Slot>();
        var tools = new ArrayList<Action>();
        Action refresh = null, first = null, previous = null, next = null;
        for (var action : actions) {
            switch (action.label()) {
                case "刷新" -> refresh = action;
                case "第一页" -> first = action;
                case "上一页" -> previous = action;
                case "下一页" -> next = action;
                default -> tools.add(action);
            }
        }
        int y = height - UiKit.NAV_BOTTOM - UiKit.NAV_HEIGHT;
        int start = left, end = right;
        if (refresh != null) {
            slots.add(new Slot(refresh, left, y, BUTTON));
            start += STEP;
        }
        var pager = new ArrayList<Slot>();
        if (previous != null || next != null) {
            if (first != null || view.equals("history")) {
                pager.add(slot(first, "第一页", right - BUTTON - STEP * 2, y));
                end -= STEP;
            }
            pager.add(slot(previous, "上一页", right - BUTTON - STEP, y));
            pager.add(slot(next, "下一页", right - BUTTON, y));
            end -= STEP * 2;
        } else if (first != null) tools.add(first);

        // Leave space for a local scroll counter. Additional server actions wrap above the footer.
        int perRow = Math.max(1, (end - start + GAP) / 68);
        int rows = Math.max(1, Math.ceilDiv(tools.size(), perRow));
        int rangeStart = start;
        for (int i = 0; i < tools.size(); i++) {
            int row = i / perRow;
            int count = Math.min(perRow, tools.size() - row * perRow);
            int w = Math.min(86, (end - start + GAP) / count - GAP);
            int x = start + (i % perRow) * (w + GAP);
            slots.add(new Slot(tools.get(i), x, y - (rows - 1 - row) * 25, w));
            if (row == rows - 1) rangeStart = x + w + GAP;
        }
        slots.addAll(pager);
        return new AccountFooter(
                height - 9 - rows * 25,
                List.copyOf(slots),
                rangeStart,
                Math.max(0, end - rangeStart));
    }

    private static Slot slot(Action action, String label, int x, int y) {
        return new Slot(action == null ? new Action(label, "") : action, x, y, BUTTON);
    }
}
