package cn.contribution.landmark;

import java.sql.*;
import java.util.*;
import java.util.regex.Pattern;

/** Search projection only. The original free-form manual remains authoritative. */
public final class MaterialIndex {
    private MaterialIndex() {}

    private static final Pattern SEPARATORS = Pattern.compile("[、,，;；\\s]+");
    private static final String SOURCE =
            """
            SELECT l.landmark_id,m.products,m.byproducts,m.stored_goods,m.product_aliases,l.name
            FROM landmark l LEFT JOIN facility_manual m ON m.landmark_id=l.landmark_id
            """;

    /** The caller already holds the landmark lock, including for a manual update. */
    static void refresh(Connection c, long id) throws SQLException {
        try (var q = c.prepareStatement(SOURCE + " WHERE l.landmark_id=?")) {
            q.setLong(1, id);
            try (var r = q.executeQuery()) {
                if (!r.next()) throw new SQLException("Missing facility for material index");
                try (var clear =
                                c.prepareStatement(
                                        "DELETE FROM facility_search_token WHERE landmark_id=?");
                        var insert = writer(c)) {
                    clear.setLong(1, id);
                    clear.executeUpdate();
                    add(insert, r);
                    insert.executeBatch();
                }
            }
        }
    }

    private static PreparedStatement writer(Connection c) throws SQLException {
        return c.prepareStatement(
                "INSERT INTO facility_search_token(landmark_id,field_kind,term) VALUES(?,?,?)");
    }

    private static void add(PreparedStatement insert, ResultSet row) throws SQLException {
        for (int field = 0; field < 5; field++) {
            String value = row.getString(field + 2);
            if (value == null || value.isBlank()) continue;
            String text = value.strip().toLowerCase(Locale.ROOT);
            // Keep the complete text for phrases as well as individual list members.
            var words = new LinkedHashSet<String>();
            words.add(text);
            Collections.addAll(words, SEPARATORS.split(text));
            for (String word : words) {
                if (word.isEmpty()) continue;
                insert.setLong(1, row.getLong(1));
                insert.setInt(2, field);
                insert.setString(3, word);
                insert.addBatch();
            }
        }
    }

    /**
     * Migration marks pre-existing IDs. Complete bounded transactions before enabling requests.
     * Committed batches remove their markers, so a restart continues at the next batch.
     */
    public static void initialize(Connection c, boolean primary) throws SQLException {
        String pending =
                "SELECT landmark_id FROM facility_search_token WHERE field_kind=-1 AND term=''"
                        + " LIMIT 128";
        c.setAutoCommit(false);
        try {
            while (true) {
                var ids = new ArrayList<Long>();
                try (var q = c.prepareStatement(pending + " FOR UPDATE");
                        var r = q.executeQuery()) {
                    while (r.next()) ids.add(r.getLong(1));
                }
                if (ids.isEmpty()) {
                    c.commit();
                    return;
                }
                if (!primary)
                    throw new SQLException("Start the primary to complete the facility index");
                String in = "(" + String.join(",", Collections.nCopies(ids.size(), "?")) + ")";
                try (var select = c.prepareStatement(SOURCE + " WHERE l.landmark_id IN " + in);
                        var clear =
                                c.prepareStatement(
                                        "DELETE FROM facility_search_token WHERE field_kind=-1 AND"
                                                + " landmark_id IN "
                                                + in);
                        var insert = writer(c)) {
                    for (int i = 0; i < ids.size(); i++) {
                        select.setLong(i + 1, ids.get(i));
                        clear.setLong(i + 1, ids.get(i));
                    }
                    try (var rows = select.executeQuery()) {
                        while (rows.next()) add(insert, rows);
                    }
                    insert.executeBatch();
                    clear.executeUpdate();
                }
                c.commit();
            }
        } catch (SQLException | RuntimeException failure) {
            c.rollback();
            throw failure;
        } finally {
            c.setAutoCommit(true);
        }
    }
}
