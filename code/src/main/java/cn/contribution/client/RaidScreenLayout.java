package cn.contribution.client;

import cn.contribution.raid.RaidFrame;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pixel grid in Minecraft GUI coordinates. Header, navigation and actions do not move between
 * views.
 */
record RaidScreenLayout(int x, int y, int w, int h, Map<Integer, Box> boxes) {
    record Box(int x, int y, int w, int h) {}

    static RaidScreenLayout place(int width, int height, List<RaidFrame.Cell> cells) {
        int w = Math.min(626, width - 12), h = Math.min(368, height - 12);
        int x = (width - w) / 2, y = (height - h) / 2;
        int gap = 4, left = x + 10, right = x + w - 10, inner = right - left;
        var boxes = new LinkedHashMap<Integer, Box>();
        int n = 0, detailed = 0;
        for (var c : cells) {
            if (c.slot() < 9 || c.slot() >= 45) continue;
            n++;
            if (c.lines().size() >= 4) detailed++;
        }
        int cols = n <= 3 ? Math.max(n, 1) : n == 4 ? 2 : n <= 9 && w >= 400 ? 3 : 4;
        int rows = Math.max(1, (n + cols - 1) / cols);
        int top = y + 74, room = h - 112;
        // A single row of dossiers needs room for move counters and distances.
        // No change to navigation, action buttons, dense grids or simple prompts.
        boolean expanded = n == 3 && detailed == n && w >= 404 && room >= 125;
        int rowHeight = Math.min(expanded ? 230 : 82, (room - gap * (rows - 1)) / rows);
        int footer = y + h - 32;
        int primary = w < 405 ? 82 : 102, secondary = w < 405 ? 70 : 90;
        int k = 0;
        for (var c : cells) {
            int slot = c.slot();
            Box box;
            if (slot == 8) box = new Box(right - 23, y + 6, 23, 20);
            else if (slot < 8) {
                int a = slot * (inner + gap) / 8, b = (slot + 1) * (inner + gap) / 8;
                box = new Box(left + a, y + 31, b - a - gap, 22);
            } else if (slot < 45) {
                int col = k % cols, row = k / cols;
                int a = col * (inner + gap) / cols, b = (col + 1) * (inner + gap) / cols;
                box = new Box(left + a, top + row * (rowHeight + gap), b - a - gap, rowHeight);
                k++;
            } else {
                box =
                        switch (slot) {
                            case 45 -> new Box(left, footer, 49, 23);
                            case 46 -> new Box(left + 53, footer, 34, 23);
                            case 52 -> new Box(left + 91, footer, 34, 23);
                            case 49 -> new Box(right - primary, footer, primary, 23);
                            case 51 ->
                                    new Box(
                                            right - primary - secondary - gap,
                                            footer,
                                            secondary,
                                            23);
                            default ->
                                    throw new IllegalArgumentException("Unknown terminal action");
                        };
            }
            boxes.put(slot, box);
        }
        return new RaidScreenLayout(x, y, w, h, Map.copyOf(boxes));
    }
}
