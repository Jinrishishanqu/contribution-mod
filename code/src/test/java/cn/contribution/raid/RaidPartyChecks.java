package cn.contribution.raid;

import cn.contribution.raid.world.RaidLayout.Theme;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class RaidPartyChecks {
    static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }

    public static void main(String[] args) {
        for (var contested : List.of(true, false)) {
            for (int start : new int[] {0, Integer.MAX_VALUE - 50}) {
                var rooms = new RaidParties();
                var p = UUID.randomUUID();
                var q = UUID.randomUUID();
                var r = UUID.randomUUID();
                check(rooms.create(p, Theme.FROST, contested, start));
                var first = rooms.find(p);
                check(
                        first.host().equals(p)
                                && first.theme() == Theme.FROST
                                && first.contested() == contested);
                check(!rooms.create(p, null, false, start) && !first.canStart());
                check(rooms.join(q, first, start) && !rooms.join(r, first, start));
                check(!rooms.ready(q, first, 12, start));
                check(!rooms.ready(p, rooms.find(q), 33, start));
                check(rooms.ready(q, rooms.find(q), 12, start));
                var two = rooms.find(p);
                check(!rooms.ready(q, two, 13, start));
                check(rooms.deployment(p, two, 33, start).equals(Map.of(q, 12L, p, 33L)));
                check(rooms.deployment(q, two, 33, start).isEmpty());
                check(rooms.deployment(p, two, 33, start + RaidParties.CONSENT_TICKS).isEmpty());
                check(rooms.expire(start + RaidParties.CONSENT_TICKS - 1).isEmpty());
                check(rooms.expire(start + RaidParties.CONSENT_TICKS).equals(List.of(two)));
                check(!rooms.find(p).canStart() && rooms.deployment(p, two, 33, start).isEmpty());
                check(rooms.ready(q, two, 14, start));
                check(rooms.deployment(p, two, 33, start).isEmpty());
                check(rooms.unready(q) && !rooms.unready(q));
                check(rooms.ready(q, two, 13, start) && rooms.join(r, two, start));
                check(rooms.find(q).ready().isEmpty());
                check(!rooms.ready(q, two, 13, start));
                var three = rooms.find(p);
                check(rooms.ready(q, three, 13, start) && rooms.ready(r, three, 123, start));
                check(rooms.find(p).canStart());
                rooms.leave(r, start);
                check(!rooms.find(q).canStart() && rooms.find(q).ready().isEmpty());
                check(rooms.find(r) == null && !rooms.ready(q, two, 13, start));
                for (int i = 2; i < 6; i++)
                    check(rooms.join(UUID.randomUUID(), rooms.find(p), start));
                check(rooms.open().isEmpty() && !rooms.join(r, rooms.find(p), start));
                var ids = rooms.find(p).members();
                rooms.leave(p, start);
                for (var id : ids) check(rooms.find(id) == null);
                check(rooms.create(p, null, !contested, start) && !rooms.join(q, first, start));
                check(
                        rooms.expire(start + RaidParties.IDLE_TICKS).size() == 1
                                && rooms.open().isEmpty());
            }
        }
        for (var spawn :
                List.of(
                        cn.contribution.raid.world.RaidLayout.COOPERATIVE,
                        cn.contribution.raid.world.RaidLayout.ENTRIES))
            check(new HashSet<>(spawn).size() == RaidParties.MAX);
        System.out.println(
                "RAID_PARTY_PASS: fixed modes, stale roster, ready revision, timeouts, disband and"
                        + " 6-member limit");
    }
}
