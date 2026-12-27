package cn.contribution.raid;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** The receipt id is also the session id. Reconciliation never trusts player-held stacks. */
public record RaidRun(UUID id, String theme, long seed, boolean contested) {
    public RaidRun {
        if (id == null || theme == null || !theme.matches("[a-z_]{1,32}"))
            throw new IllegalArgumentException("Invalid session");
    }

    public enum Outcome {
        EXTRACTED("已撤离"),
        DEAD("阵亡"),
        ABANDONED("放弃"),
        TIMEOUT("超时"),
        INTERRUPTED("中断退回");
        public final String text;

        Outcome(String text) {
            this.text = text;
        }
    }

    public record Report(
            Outcome outcome, List<Goods> cargo, Set<Goods> used, int reward, String note) {
        public Report {
            cargo = List.copyOf(cargo);
            used = Set.copyOf(used);
            if (outcome == null
                    || reward < 0
                    || reward > 1000
                    || note == null
                    || note.length() > 250
                    || used.stream().anyMatch(g -> g.type != Goods.Type.TOOL)
                    || cargo.size() > 14
                    || (outcome != Outcome.EXTRACTED && (!cargo.isEmpty() || reward != 0)))
                throw new IllegalArgumentException("Invalid settlement");
        }

        public static Report lost(Outcome cause, String why) {
            if (cause == Outcome.EXTRACTED) throw new IllegalArgumentException();
            return new Report(cause, List.of(), Set.of(), 0, why);
        }

        public String encode() {
            return cargo.stream().map(Goods::key).collect(Collectors.joining(","));
        }

        public int value() {
            return cargo.stream().mapToInt(item -> item.sale).sum();
        }
    }
}
