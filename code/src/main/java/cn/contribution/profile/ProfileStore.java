package cn.contribution.profile;

import static cn.contribution.account.AccountService.bytesUuid;
import static cn.contribution.account.AccountService.uuidBytes;

import cn.contribution.account.AccountIdentityService;
import cn.contribution.profile.ProfileService.Member;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.UUID;

/** Reads never create profile rows. All writers serialize with account recovery. */
final class ProfileStore {
    private ProfileStore() {}

    record Settings(String tagline, boolean shared, boolean open, boolean muted, long lastPost) {}

    static boolean validName(String name) {
        return name != null
                && name.matches("[A-Za-z0-9_]{1,16}")
                && !AccountIdentityService.isBotName(name);
    }

    static long now(Connection c) throws SQLException {
        try (var q = c.prepareStatement("SELECT CURRENT_TIMESTAMP(6)");
                var r = q.executeQuery()) {
            r.next();
            return r.getTimestamp(1, Calendar.getInstance(TimeZone.getTimeZone("UTC")))
                    .toInstant()
                    .getEpochSecond();
        }
    }

    static Member find(Connection c, UUID id, String name, boolean lock) throws SQLException {
        if (id == null && !validName(name)) return null;
        String key = id == null ? "player_name_normalized" : "player_uuid";
        try (var q =
                c.prepareStatement(
                        "SELECT player_uuid,player_name FROM contribution_account WHERE "
                                + key
                                + "=?"
                                + (lock ? " FOR UPDATE" : ""))) {
            if (id == null) q.setString(1, name.toLowerCase(Locale.ROOT));
            else q.setBytes(1, uuidBytes(id));
            try (var r = q.executeQuery()) {
                if (!r.next() || !validName(r.getString(2))) return null;
                return new Member(bytesUuid(r.getBytes(1)), r.getString(2));
            }
        }
    }

    // Lock in the same UUID order as AccountIdentityService. Revalidate the name after waiting.
    static Member lockPair(Connection c, UUID visitor, String name) throws SQLException {
        Member seen = find(c, null, name, false);
        if (seen == null || visitor.equals(seen.id())) return null;
        int order = visitor.compareTo(seen.id());
        if (order < 0 && find(c, visitor, null, true) == null) return null;
        Member owner = find(c, seen.id(), null, true);
        if (owner == null || !owner.name().equalsIgnoreCase(name)) return null;
        if (order > 0 && find(c, visitor, null, true) == null) return null;
        return owner;
    }

    static Settings settings(Connection c, UUID player, boolean lock) throws SQLException {
        // The surrounding account row is already locked in every write path. Locking reads see
        // the most recent committed values even if a name lookup established an older snapshot.
        // Materialize before FOR UPDATE to avoid locking the same empty InnoDB index gap when
        // unrelated visitors publish their first posts concurrently. Accounts are already locked.
        if (lock)
            try (var q =
                    c.prepareStatement(
                            "INSERT INTO profile_settings(player_uuid) VALUES(?) ON DUPLICATE KEY"
                                    + " UPDATE player_uuid=VALUES(player_uuid)")) {
                q.setBytes(1, uuidBytes(player));
                q.executeUpdate();
            }
        try (var q =
                c.prepareStatement(
                        "SELECT tagline,public_collection,accept_posts,muted,last_post FROM"
                                + " profile_settings WHERE player_uuid=?"
                                + (lock ? " FOR UPDATE" : ""))) {
            q.setBytes(1, uuidBytes(player));
            try (var r = q.executeQuery()) {
                if (!r.next()) return new Settings("", false, true, false, 0);
                return new Settings(
                        r.getString(1),
                        r.getBoolean(2),
                        r.getBoolean(3),
                        r.getBoolean(4),
                        r.getLong(5));
            }
        }
    }

    static void save(Connection c, UUID player, Settings s) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "INSERT INTO"
                            + " profile_settings(player_uuid,tagline,public_collection,accept_posts,muted,last_post)"
                            + " VALUES(?,?,?,?,?,?) ON DUPLICATE KEY UPDATE"
                            + " tagline=VALUES(tagline),public_collection=VALUES(public_collection),accept_posts=VALUES(accept_posts),muted=VALUES(muted),last_post=VALUES(last_post)")) {
            q.setBytes(1, uuidBytes(player));
            q.setString(2, s.tagline());
            q.setBoolean(3, s.shared());
            q.setBoolean(4, s.open());
            q.setBoolean(5, s.muted());
            q.setLong(6, s.lastPost());
            q.executeUpdate();
        }
    }

    private static final List<String> COLUMNS =
            List.of(
                    "profile_settings.player_uuid",
                    "profile_reaction.owner_uuid",
                    "profile_reaction.visitor_uuid",
                    "profile_post.owner_uuid",
                    "profile_post.author_uuid");

    static boolean associated(Connection c, UUID player) throws SQLException {
        for (String field : COLUMNS) {
            int dot = field.indexOf('.');
            try (var q =
                    c.prepareStatement(
                            "SELECT 1 FROM "
                                    + field.substring(0, dot)
                                    + " WHERE "
                                    + field.substring(dot + 1)
                                    + "=? LIMIT 1")) {
                q.setBytes(1, uuidBytes(player));
                try (var r = q.executeQuery()) {
                    if (r.next()) return true;
                }
            }
        }
        return false;
    }

    static void migrate(Connection c, UUID from, UUID to) throws SQLException {
        for (String field : COLUMNS) {
            int dot = field.indexOf('.');
            String column = field.substring(dot + 1);
            try (var q =
                    c.prepareStatement(
                            "UPDATE "
                                    + field.substring(0, dot)
                                    + " SET "
                                    + column
                                    + "=? WHERE "
                                    + column
                                    + "=?")) {
                q.setBytes(1, uuidBytes(to));
                q.setBytes(2, uuidBytes(from));
                q.executeUpdate();
            }
        }
    }
}
