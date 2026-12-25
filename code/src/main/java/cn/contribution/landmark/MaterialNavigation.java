package cn.contribution.landmark;

import com.google.gson.Gson;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.util.*;

/** Shared read model for hub and manual searches. SQL joins at most one manual per facility. */
public final class MaterialNavigation {
    private MaterialNavigation() {}

    private static final Map<String, String> NAMES = names();
    private static final Map<String, List<String>> KEYS = keys();

    private static Map<String, String> names() {
        try (var stream =
                MaterialNavigation.class.getResourceAsStream(
                        "/data/contribution/contribution/stock_item_names.json")) {
            var json =
                    new Gson()
                            .fromJson(
                                    new InputStreamReader(
                                            Objects.requireNonNull(stream), StandardCharsets.UTF_8),
                                    com.google.gson.JsonObject.class);
            var names = new TreeMap<String, String>();
            json.entrySet()
                    .forEach(
                            e ->
                                    names.put(
                                            e.getKey(),
                                            e.getValue().getAsString().toLowerCase(Locale.ROOT)));
            return Map.copyOf(names);
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Map<String, List<String>> keys() {
        var result = new HashMap<String, List<String>>();
        NAMES.forEach((id, name) -> result.computeIfAbsent(name, k -> new ArrayList<>()).add(id));
        return result;
    }

    private static final List<String> LABELS = List.of("主产物", "副产物", "仓储", "物资别名", "设施名称");
    private static final java.util.regex.Pattern ITEM_ID =
            java.util.regex.Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");

    static boolean exactLookup(String word) {
        return ITEM_ID.matcher(word.strip().toLowerCase(Locale.ROOT)).matches();
    }

    private static List<String> terms(String text) {
        var values = new LinkedHashSet<String>();
        values.add(text);
        String id = text.contains(":") ? text : "minecraft:" + text;
        String name = NAMES.get(id);
        if (name != null) values.add(id);
        if (name != null && KEYS.get(name).size() == 1) values.add(name);
        if (text.startsWith("minecraft:")) values.add(text.substring(10));
        for (String key : KEYS.getOrDefault(text, List.of())) {
            values.add(key);
            if (key.startsWith("minecraft:")) values.add(key.substring(10));
        }
        return List.copyOf(values);
    }

    public record Result(
            long id,
            String name,
            String status,
            String server,
            String dimension,
            String position,
            String products,
            String byproducts,
            String stored,
            String rate,
            String pickup,
            boolean moved,
            long verified,
            String match) {
        public String summary() {
            String where =
                    moved ? "坐标待复核" : pickup.isBlank() ? "设施位置 " + position : "取货点 " + pickup;
            return match
                    + " · "
                    + status
                    + " · "
                    + server
                    + " · "
                    + dimension
                    + "\n"
                    + where
                    + (rate.isBlank() ? "" : " · 参考效率 " + rate)
                    + (verified <= 0 || moved ? "" : "\n核实于 " + Landmark.date(verified));
        }
    }

    public static List<Result> search(
            Connection c, String keyword, boolean includeName, int offset, int limit)
            throws SQLException {
        String text = keyword.strip().toLowerCase(Locale.ROOT);
        if (text.isEmpty()) return List.of();
        var words = terms(text);
        if (exactLookup(text)) return page(c, words, false, true, offset, limit);
        // Known item translations often already fill the hub. Avoid a substring scan then.
        if (offset == 0 && words.size() > 1) {
            var precise = page(c, words, includeName, true, 0, limit);
            if (precise.size() == limit) return precise;
        }
        return page(c, words, includeName, false, offset, limit);
    }

    private static List<Result> page(
            Connection c,
            List<String> words,
            boolean includeName,
            boolean exact,
            int offset,
            int limit)
            throws SQLException {
        String equality =
                "term IN (" + String.join(",", Collections.nCopies(words.size(), "?")) + ")";
        String score =
                exact ? "field_kind" : "field_kind + CASE WHEN " + equality + " THEN 0 ELSE 5 END";
        String filter = equality;
        List<String> parameters = new ArrayList<>(words);
        if (!exact) {
            // Literal substring matching; no regular expressions or wildcard escaping required.
            // The short path subsumes the full minecraft ID for partial matching only.
            var fragments = new StringJoiner(" OR ", "(", ")");
            for (String word : words) {
                if (word.startsWith("minecraft:") && words.contains(word.substring(10))) continue;
                fragments.add("LOCATE(?,term)>0");
                parameters.add(word);
            }
            filter = fragments.toString();
        }
        String sql =
                """
                SELECT l.landmark_id,l.name,l.visit_status,l.server_id,l.dimension_id,
                  l.block_x,l.block_y,l.block_z,m.products,m.byproducts,m.stored_goods,
                  m.product_aliases,m.rate_text,m.pickup,m.place_server,m.place_dimension,
                  m.checked_at,m.place_review,h.hit_rank
                FROM (SELECT landmark_id,MIN(%s) AS hit_rank FROM facility_search_token
                  WHERE field_kind BETWEEN 0 AND %d AND %s GROUP BY landmark_id) h
                JOIN landmark l ON l.landmark_id=h.landmark_id
                LEFT JOIN facility_manual m ON m.landmark_id=h.landmark_id
                WHERE l.archived=0
                ORDER BY h.hit_rank,m.updated_at DESC,l.landmark_id DESC LIMIT ? OFFSET ?
                """
                        .formatted(score, includeName ? 4 : 3, filter);
        var results = new ArrayList<Result>();
        try (var q = c.prepareStatement(sql)) {
            int i = 1;
            for (var pattern : parameters) q.setString(i++, pattern);
            q.setInt(i++, limit);
            q.setInt(i, offset);
            try (var r = q.executeQuery()) {
                while (r.next()) {
                    String server = r.getString(4), dimension = r.getString(5);
                    String products = get(r, 9), byproducts = get(r, 10), stored = get(r, 11);
                    boolean moved =
                            r.getBoolean("place_review")
                                    || (!get(r, 15).isEmpty()
                                            && (!server.equals(get(r, 15))
                                                    || !dimension.equals(get(r, 16))));
                    int rank = r.getInt("hit_rank");
                    String match = LABELS.get(rank % LABELS.size());
                    if (rank >= LABELS.size() && rank % LABELS.size() != LABELS.size() - 1)
                        match += "·相关";
                    results.add(
                            new Result(
                                    r.getLong(1),
                                    r.getString(2),
                                    r.getString(3),
                                    server,
                                    dimension,
                                    r.getInt(6) + " " + r.getInt(7) + " " + r.getInt(8),
                                    products,
                                    byproducts,
                                    stored,
                                    get(r, 13),
                                    moved ? "" : get(r, 14),
                                    moved,
                                    moved ? 0 : r.getLong(17),
                                    match));
                }
            }
        }
        return List.copyOf(results);
    }

    private static String get(ResultSet row, int column) throws SQLException {
        return Objects.toString(row.getString(column), "");
    }
}
