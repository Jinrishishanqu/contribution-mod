package cn.contribution.profile;

import static cn.contribution.account.AccountService.uuidBytes;

import cn.contribution.profile.ProfileService.Member;
import cn.contribution.shop.Cosmetic;
import cn.contribution.task.WeeklyChallenge;
import cn.contribution.title.TitleService;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The catalog counts unlocks and currently eligible titles, never physical items in inventories.
 */
public record ProfileAlbum(
        Member owner, boolean self, String section, List<Item> entries, List<String> medals) {
    public record Item(String section, Cosmetic display, boolean available, String hint) {}

    static final Map<String, String> SECTIONS = sections();

    private static Map<String, String> sections() {
        var names = new LinkedHashMap<String, String>();
        for (var item : Cosmetic.catalog().values())
            if (item.skin()) names.put(item.family(), item.category());
        names.put("vanity", "展柜小物");
        names.put("titles", "称号");
        return Collections.unmodifiableMap(names);
    }

    static ProfileAlbum load(Connection c, Member owner, UUID viewer, String section)
            throws SQLException {
        boolean self = owner.id().equals(viewer);
        if ("medals".equals(section))
            return new ProfileAlbum(
                    owner, self, section, List.of(), WeeklyChallenge.medals(c, owner.id()));
        if (!SECTIONS.containsKey(section)
                && !"owned".equals(section)
                && !"missing".equals(section)) section = "all";
        var keys = new HashSet<String>();
        try (var q =
                c.prepareStatement(
                        "SELECT cosmetic_key FROM player_cosmetic WHERE player_uuid=?")) {
            q.setBytes(1, uuidBytes(owner.id()));
            try (var r = q.executeQuery()) {
                while (r.next()) keys.add(r.getString(1));
            }
        }
        var entries = new ArrayList<Item>();
        for (var cosmetic : Cosmetic.catalog().values()) {
            if (cosmetic.category().equals("称号")) continue; // shop titles appear once under titles
            entries.add(
                    new Item(
                            cosmetic.skin() ? cosmetic.family() : "vanity",
                            cosmetic,
                            keys.contains(cosmetic.key()),
                            cosmetic.category()));
        }
        return new ProfileAlbum(owner, self, section, List.copyOf(entries), List.of());
    }

    boolean includesTitles() {
        return switch (section) {
            case "all", "titles", "owned", "missing" -> true;
            default -> false;
        };
    }

    ProfileAlbum withTitles(TitleService.Board board) {
        var all = new ArrayList<>(entries);
        for (var status : board.entries()) {
            var e = status.title();
            all.add(new Item("titles", e.display(), status.available(), e.hint()));
        }
        return new ProfileAlbum(owner, self, section, List.copyOf(all), medals);
    }

    public List<Item> visible() {
        return switch (section) {
            case "owned" -> entries.stream().filter(Item::available).toList();
            case "missing" -> entries.stream().filter(e -> !e.available()).toList();
            case "all" -> entries;
            default -> entries.stream().filter(e -> e.section().equals(section)).toList();
        };
    }
}
