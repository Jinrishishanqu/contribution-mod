package cn.contribution.raid;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Detached database snapshot. The client selects an action, never the resulting balance or loot.
 */
public record RaidAccount(
        int balance,
        int credits,
        long revision,
        boolean exchanged,
        UUID activeRun,
        int departures,
        int escapes,
        Kit kit,
        Map<Goods, Integer> stock,
        Set<Goods> collected,
        List<Log> history) {
    public record Log(
            String theme, RaidRun.Outcome outcome, String report, int credits, String cargo) {}

    public RaidAccount {
        stock = Map.copyOf(stock);
        collected = Set.copyOf(collected);
        history = List.copyOf(history);
    }

    public int count(Goods item) {
        return stock.getOrDefault(item, 0);
    }

    public int resale() {
        return stock.entrySet().stream()
                .filter(e -> e.getKey().type == Goods.Type.SALVAGE)
                .mapToInt(e -> Math.multiplyExact(e.getValue(), e.getKey().sale))
                .reduce(0, Math::addExact);
    }

    public record Kit(List<Goods> items) {
        public static final Kit FREE = new Kit(List.of());

        public Kit {
            items = List.copyOf(items);
            if (items.stream().distinct().count() != items.size()
                    || items.stream().anyMatch(g -> g.price <= 0)
                    || items.stream().filter(g -> g.type == Goods.Type.WEAPON).count() > 1
                    || items.stream().filter(g -> g.type == Goods.Type.ARMOR).count() > 1
                    || items.stream().filter(g -> g.type == Goods.Type.TOOL).count() > 2)
                throw new IllegalArgumentException("Invalid deployment kit");
        }

        public String encode() {
            return items.stream().map(Goods::key).collect(Collectors.joining(","));
        }

        public static Kit decode(String text) {
            return text.isEmpty()
                    ? FREE
                    : new Kit(Arrays.stream(text.split(",")).map(Goods::from).toList());
        }

        public Goods weapon() {
            return first(Goods.Type.WEAPON);
        }

        public Goods armor() {
            return first(Goods.Type.ARMOR);
        }

        private Goods first(Goods.Type type) {
            return items.stream().filter(g -> g.type == type).findFirst().orElse(null);
        }

        int replacementCost() {
            int cost = 0;
            for (var item : items) cost += item.price;
            return cost;
        }

        String risk() {
            return items.isEmpty() ? "免费配装 · 不损失库存" : "配装重购需 " + replacementCost() + " 战备点";
        }

        public int capacity() {
            return armor() == Goods.SCOUT ? 14 : 10;
        }

        public Kit toggle(Goods item) {
            var selected = new ArrayList<>(items);
            if (!selected.remove(item)) {
                if (item.type != Goods.Type.TOOL) selected.removeIf(g -> g.type == item.type);
                else if (items.stream().filter(g -> g.type == Goods.Type.TOOL).count() >= 2)
                    return this;
                selected.add(item);
            }
            return new Kit(selected);
        }

        public String title() {
            return items.isEmpty()
                    ? "免费巡检包"
                    : items.stream().map(g -> g.title).collect(Collectors.joining("、"));
        }
    }
}
