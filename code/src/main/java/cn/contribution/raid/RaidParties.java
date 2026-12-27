package cn.contribution.raid;

import cn.contribution.raid.world.RaidLayout.Theme;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Ephemeral, server-thread only. Consent belongs to a fixed roster and a specific loadout. */
final class RaidParties {
    static final int MAX = 6;
    static final int CONSENT_TICKS = 20 * 120;
    static final int IDLE_TICKS = 20 * 60 * 10;

    record Room(
            long id, Theme theme, boolean contested, List<UUID> members, Map<UUID, Long> ready) {
        UUID host() {
            return members.getFirst();
        }

        boolean canStart() {
            return members.size() >= 2 && ready.size() == members.size() - 1;
        }

        boolean ledBy(UUID p) {
            return host().equals(p);
        }

        String mode() {
            return contested ? "争夺" : "合作";
        }

        String mapName() {
            return theme == null ? "随机地图" : theme.title;
        }
    }

    private record Vote(long revision, int expires) {}

    private static final class Group {
        final UUID host;
        final Theme theme;
        final boolean contested;
        final Map<UUID, Vote> votes = new LinkedHashMap<>();
        int deadline;
        long id;

        Group(UUID host, Theme theme, boolean contested) {
            this.host = host;
            this.theme = theme;
            this.contested = contested;
            votes.put(host, null);
        }

        Room snapshot() {
            Map<UUID, Long> ready = new HashMap<>();
            votes.forEach(
                    (id, v) -> {
                        if (v != null) ready.put(id, v.revision());
                    });
            return new Room(id, theme, contested, List.copyOf(votes.keySet()), Map.copyOf(ready));
        }
    }

    private final Map<UUID, Group> membership = new HashMap<>();
    private final Map<UUID, Group> groups = new LinkedHashMap<>();
    private long serial;

    private void composition(Group g, int now) {
        g.id = ++serial;
        g.votes.replaceAll((p, v) -> null);
        g.deadline = now + IDLE_TICKS;
    }

    Room find(UUID p) {
        var g = membership.get(p);
        return g == null ? null : g.snapshot();
    }

    List<Room> open() {
        return groups.values().stream()
                .filter(g -> g.votes.size() < MAX)
                .map(Group::snapshot)
                .toList();
    }

    boolean create(UUID host, Theme theme, boolean contested, int now) {
        if (membership.containsKey(host)) return false;
        var g = new Group(host, theme, contested);
        composition(g, now);
        groups.put(host, g);
        membership.put(host, g);
        return true;
    }

    boolean join(UUID p, Room advertised, int now) {
        var g = groups.get(advertised.host());
        if (g == null
                || g.id != advertised.id()
                || membership.containsKey(p)
                || g.votes.size() >= MAX) return false;
        g.votes.put(p, null);
        membership.put(p, g);
        composition(g, now);
        return true;
    }

    boolean ready(UUID p, Room seen, long revision, int now) {
        var g = membership.get(p);
        if (g == null || g.id != seen.id() || g.host.equals(p) || g.votes.get(p) != null)
            return false;
        g.votes.put(p, new Vote(revision, now + CONSENT_TICKS));
        g.deadline = now + IDLE_TICKS;
        return true;
    }

    boolean unready(UUID p) {
        var g = membership.get(p);
        return g != null && g.votes.put(p, null) != null;
    }

    Map<UUID, Long> deployment(UUID p, Room seen, long revision, int now) {
        var g = groups.get(p);
        if (g == null || g.id != seen.id() || !seen.canStart() || !g.snapshot().equals(seen))
            return Map.of();
        for (var vote : g.votes.values())
            if (vote != null && now - vote.expires() >= 0) return Map.of();
        Map<UUID, Long> result = new HashMap<>(seen.ready());
        result.put(p, revision);
        return Map.copyOf(result);
    }

    void leave(UUID p, int now) {
        var g = membership.remove(p);
        if (g == null) return;
        if (g.host.equals(p)) {
            groups.remove(p);
            g.votes.keySet().forEach(membership::remove);
        } else {
            g.votes.remove(p);
            composition(g, now);
        }
    }

    /** Old participant lists are returned so that even users in expired rooms can refresh. */
    List<Room> expire(int now) {
        var changed = new java.util.ArrayList<Room>();
        for (var g : List.copyOf(groups.values())) {
            if (now - g.deadline >= 0) {
                changed.add(g.snapshot());
                leave(g.host, now);
                continue;
            }
            if (g.votes.values().stream().anyMatch(v -> v != null && now - v.expires() >= 0)) {
                changed.add(g.snapshot());
                g.votes.replaceAll((p, v) -> v != null && now - v.expires() >= 0 ? null : v);
            }
        }
        return changed;
    }
}
