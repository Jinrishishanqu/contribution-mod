package cn.contribution.raid;

import java.util.HashSet;
import java.util.List;
import java.util.UUID;

/**
 * All visible text and slot identifiers are supplied by the server. No executable action crosses
 * the wire.
 */
public record RaidFrame(UUID token, String title, String note, String balance, List<Cell> cells) {
    public enum Tone {
        NORMAL,
        GOLD,
        JADE,
        WARN,
        QUIET
    }

    public record Cell(
            int slot,
            String icon,
            String name,
            String caption,
            List<String> lines,
            Tone tone,
            boolean action,
            boolean selected) {
        public Cell {
            lines = List.copyOf(lines);
            if (slot < 0
                    || slot >= 54
                    || icon.isBlank()
                    || icon.length() > 80
                    || name.length() > 72
                    || caption.length() > 156
                    || lines.size() > 10
                    || lines.stream().anyMatch(s -> s.length() > 256))
                throw new IllegalArgumentException("Invalid raid card");
        }
    }

    public RaidFrame {
        cells = List.copyOf(cells);
        var used = new HashSet<Integer>();
        if (token == null
                || cells.size() > 54
                || title.length() > 64
                || balance.length() > 100
                || note.length() > 256
                || cells.stream().anyMatch(c -> !used.add(c.slot())))
            throw new IllegalArgumentException("Invalid raid page");
    }
}
