package cn.contribution.shop;

import cn.contribution.config.RewardConfig;
import cn.contribution.items.FunItems;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/** Shared authoritative metadata, independent of UI and purchase accounting. */
public final class ShopCatalog {
    private static final int MAX_CUSTOM_PRODUCTS = 256;
    public static final int MAX_PRODUCTS =
            MAX_CUSTOM_PRODUCTS + Cosmetic.catalog().size() + FunItems.catalog().size();
    private static final String COLUMNS =
            "o.offer_id, o.name, o.item_id, o.item_count, o.price, o.description,"
                    + " o.listed, o.sort_order, o.revision, o.item_spec, o.cosmetic_key";

    private ShopCatalog() {}

    public record Change(
            String name,
            String itemId,
            Integer itemCount,
            Integer price,
            String description,
            Boolean listed,
            Integer sortOrder,
            String itemSpec) {
        public Change(
                String name,
                String itemId,
                Integer itemCount,
                Integer price,
                String description,
                Boolean listed,
                Integer sortOrder) {
            this(name, itemId, itemCount, price, description, listed, sortOrder, null);
        }
    }

    public record Result(boolean success, String message, long id) {}

    public static void seed(Connection connection, RewardConfig.ShopOffer[] defaults)
            throws SQLException {
        try (var query =
                        connection.prepareStatement(
                                "SELECT seeded FROM shop_catalog_state WHERE singleton_id = 1 FOR"
                                        + " UPDATE");
                var row = query.executeQuery()) {
            if (!row.next()) throw new SQLException("Shop catalog state is missing");
            if (row.getBoolean(1)) return;
        }
        try (var insert =
                connection.prepareStatement(
                        "INSERT INTO shop_offer (legacy_id, name, item_id, item_count, price,"
                            + " description, listed, sort_order, updated_at) VALUES (?, ?, ?, ?, ?,"
                            + " '', TRUE, ?, CURRENT_TIMESTAMP(6))")) {
            for (int index = 0; index < defaults.length; index++) {
                var offer = defaults[index];
                insert.setString(1, offer.id);
                insert.setString(2, offer.name);
                insert.setString(3, offer.itemId);
                insert.setInt(4, offer.itemCount);
                insert.setInt(5, offer.price);
                insert.setInt(6, index);
                insert.addBatch();
            }
            if (defaults.length > 0) insert.executeBatch();
        }
        try (var update =
                connection.prepareStatement(
                        "UPDATE shop_catalog_state SET seeded = TRUE, updated_at ="
                                + " CURRENT_TIMESTAMP(6) WHERE singleton_id = 1")) {
            update.executeUpdate();
        }
    }

    /** Add missing built-ins on main-server startup; never reset administrator edits. */
    public static void seedWeaponSkins(Connection connection) throws SQLException {
        // Lock before the first consistent read so a concurrent seed is visible on MySQL.
        try (var query =
                        connection.prepareStatement(
                                "SELECT seeded FROM shop_catalog_state WHERE singleton_id = 1 FOR"
                                        + " UPDATE");
                var lock = query.executeQuery()) {
            if (!lock.next() || !lock.getBoolean(1))
                throw new SQLException("Shop catalog not ready");
        }
        retireDefaults(connection);
        refreshBuiltIns(connection);
        java.util.Set<String> existing = new java.util.HashSet<>();
        try (var query =
                        connection.prepareStatement(
                                "SELECT cosmetic_key, legacy_id FROM shop_offer WHERE cosmetic_key"
                                        + " IS NOT NULL OR legacy_id LIKE 'fun:%'");
                var rows = query.executeQuery()) {
            while (rows.next()) {
                String cosmetic = rows.getString(1);
                existing.add(cosmetic == null ? rows.getString(2) : cosmetic);
            }
        }
        try (var insert =
                connection.prepareStatement(
                        "INSERT INTO shop_offer (cosmetic_key, legacy_id, name, item_id,"
                                + " item_count, price, description, listed, sort_order, item_spec,"
                                + " updated_at) VALUES"
                                + " (?,?,?,?,1,?,?,TRUE,?,?,CURRENT_TIMESTAMP(6))")) {
            int order = 1000;
            boolean pending = false;
            for (Cosmetic item : Cosmetic.catalog().values()) {
                int position = order++;
                if (existing.contains(item.key())) continue;
                addDefault(
                        insert,
                        item.key(),
                        null,
                        item.name(),
                        item.icon(),
                        item.price(),
                        item.description(),
                        position,
                        item.previewSpec());
                pending = true;
            }
            // The colon is outside the old configurable alias grammar. Never take over
            // a user's existing fun_<key> product, even when its name or model is edited.
            order = 2000;
            for (var item : FunItems.catalog()) {
                int position = order++;
                String legacy = "fun:" + item.key();
                if (existing.contains(legacy)) continue;
                addDefault(
                        insert,
                        null,
                        legacy,
                        item.name(),
                        item.itemId(),
                        item.price(),
                        item.description(),
                        position,
                        item.spec());
                pending = true;
            }
            if (pending) insert.executeBatch();
        }
    }

    /**
     * Keep order snapshots, offer IDs and administrator fields intact. Run under the catalog seed
     * lock. A changed revision also invalidates previews of the old physical product.
     */
    private static void refreshBuiltIns(Connection connection) throws SQLException {
        try (var update =
                connection.prepareStatement(
                        "UPDATE shop_offer SET item_id=?, item_spec=?, revision=revision+1,"
                            + " updated_at=CURRENT_TIMESTAMP(6) WHERE legacy_id=? AND cosmetic_key"
                            + " IS NULL AND item_id=? AND item_spec=?")) {
            for (var item : FunItems.catalog()) {
                String previous = item.previousItemId();
                if (previous == null) continue;
                update.setString(1, item.itemId());
                update.setString(2, item.spec());
                update.setString(3, "fun:" + item.key());
                update.setString(4, previous);
                update.setString(5, previous + item.spec().substring(item.itemId().length()));
                update.addBatch();
            }
            update.executeBatch();
        }
        // Only the original bundled text should change. Leave custom descriptions alone.
        try (var update =
                connection.prepareStatement(
                        "UPDATE shop_offer SET description=?, revision=revision+1,"
                                + " updated_at=CURRENT_TIMESTAMP(6) WHERE cosmetic_key=? AND"
                                + " description=?")) {
            for (var item : Cosmetic.catalog().values()) {
                if (!item.armor() || !item.description().contains("穿好盔甲，一次应用到兼容部位")) continue;
                update.setString(1, item.description());
                update.setString(2, item.key());
                update.setString(3, item.description().replace("穿好盔甲，一次应用到兼容部位", "自备盔甲，逐件拿在主手应用"));
                update.addBatch();
            }
            update.executeBatch();
        }
    }

    private static void addDefault(
            PreparedStatement insert,
            String cosmetic,
            String legacy,
            String name,
            String itemId,
            int price,
            String description,
            int position,
            String spec)
            throws SQLException {
        String invalid =
                validate(new Change(name, itemId, 1, price, description, true, position, spec));
        if (invalid != null) throw new SQLException("Invalid built-in shop item: " + invalid);
        insert.setString(1, cosmetic);
        insert.setString(2, legacy);
        insert.setString(3, name);
        insert.setString(4, itemId);
        insert.setInt(5, price);
        insert.setString(6, description);
        insert.setInt(7, position);
        insert.setString(8, spec);
        insert.addBatch();
    }

    // Only untouched legacy entries match. Re-listing through the editor increases revision.
    private static void retireDefaults(Connection connection) throws SQLException {
        try (var retire =
                connection.prepareStatement(
                        "UPDATE shop_offer SET listed=FALSE, revision=revision+1,"
                            + " updated_at=CURRENT_TIMESTAMP(6) WHERE legacy_id=? AND revision=0"
                            + " AND listed=TRUE AND name=? AND item_id=? AND item_count=? AND"
                            + " price=? AND (item_spec=? OR (item_spec IS NULL AND ?=1)) AND"
                            + " description=?")) {
            retire(retire, "bread", "面包", "minecraft:bread", 4, 20, "minecraft:bread", "");
            retire(retire, "torch", "火把", "minecraft:torch", 16, 20, "minecraft:torch", "");
            retire(
                    retire,
                    "iron_pickaxe",
                    "铁镐",
                    "minecraft:iron_pickaxe",
                    1,
                    80,
                    "minecraft:iron_pickaxe",
                    "");
            retire.executeBatch();
        }
        // Retire only the discontinued blank offers, including repriced ones. Keep their
        // ledger references, existing weapons and any admin products reusing the aliases.
        try (var hide =
                connection.prepareStatement(
                        "UPDATE shop_offer SET listed=FALSE, revision=revision+1,"
                            + " updated_at=CURRENT_TIMESTAMP(6) WHERE listed=TRUE AND cosmetic_key"
                            + " IS NULL AND legacy_id=? AND item_id IN"
                            + " ('minecraft:firework_star','minecraft:wooden_sword') AND item_spec"
                            + " LIKE ?")) {
            for (String type : List.of("sword", "axe", "pickaxe", "hoe", "shovel", "spear")) {
                hide.setString(1, "weapon_skin_" + type);
                hide.setString(2, "%contribution:weapon_skin/" + type + "%");
                hide.addBatch();
            }
            hide.executeBatch();
        }
    }

    private static void retire(
            PreparedStatement stmt,
            String id,
            String name,
            String item,
            int count,
            int price,
            String spec,
            String description)
            throws SQLException {
        stmt.setString(1, id);
        stmt.setString(2, name);
        stmt.setString(3, item);
        stmt.setInt(4, count);
        stmt.setInt(5, price);
        stmt.setString(6, spec);
        // The ID column is ASCII. Only plain legacy items may lack a component specification.
        stmt.setInt(7, item.equals(spec) ? 1 : 0);
        stmt.setString(8, description);
        stmt.addBatch();
    }

    public static List<ShopOffer> list(Connection connection, boolean includeUnlisted)
            throws SQLException {
        return list(connection, includeUnlisted, null);
    }

    static List<ShopOffer> list(
            Connection connection, boolean includeUnlisted, java.util.UUID player)
            throws SQLException {
        requireReady(connection);
        List<ShopOffer> result = new ArrayList<>();
        String sql =
                "SELECT "
                        + COLUMNS
                        + (player == null
                                ? " FROM shop_offer o "
                                        + (includeUnlisted ? "" : "WHERE o.listed = TRUE ")
                                : ", p.equipped FROM shop_offer o LEFT JOIN player_cosmetic p ON"
                                        + " o.cosmetic_key = p.cosmetic_key AND p.player_uuid = ?"
                                        + " WHERE o.listed=TRUE OR p.cosmetic_key IS NOT NULL ")
                        + "ORDER BY o.sort_order, o.offer_id LIMIT "
                        + MAX_PRODUCTS;
        try (var query = connection.prepareStatement(sql)) {
            if (player != null)
                query.setBytes(1, cn.contribution.account.AccountService.uuidBytes(player));
            try (var rows = query.executeQuery()) {
                while (rows.next()) {
                    ShopOffer row = read(rows);
                    if (player != null && rows.getObject(12) != null)
                        row = row.withOwnership(rows.getBoolean(12));
                    result.add(row);
                }
            }
        }
        return List.copyOf(result);
    }

    public static ShopOffer find(Connection connection, String identifier, boolean lock)
            throws SQLException {
        Long numeric = number(identifier);
        boolean funAlias = numeric == null && identifier != null && identifier.startsWith("fun_");
        String lookup =
                funAlias
                        ? "legacy_id IN (?, ?) ORDER BY CASE WHEN legacy_id=? THEN 0 ELSE 1 END"
                                + " LIMIT 1"
                        : numeric == null ? "legacy_id = ?" : "offer_id = ?";
        try (var query =
                connection.prepareStatement(
                        "SELECT "
                                + COLUMNS
                                + " FROM shop_offer o WHERE "
                                + lookup
                                + (lock ? " FOR UPDATE" : ""))) {
            if (numeric == null) query.setString(1, identifier);
            else query.setLong(1, numeric);
            if (funAlias) {
                query.setString(2, "fun:" + identifier.substring(4));
                query.setString(3, identifier);
            }
            try (var rows = query.executeQuery()) {
                return rows.next() ? read(rows) : null;
            }
        }
    }

    public static Result create(Connection connection, Change change) throws SQLException {
        String invalid = validate(change);
        if (invalid != null) return new Result(false, invalid, 0);
        try (var lock =
                        connection.prepareStatement(
                                "SELECT seeded FROM shop_catalog_state WHERE singleton_id = 1 FOR"
                                        + " UPDATE");
                var state = lock.executeQuery()) {
            if (!state.next() || !state.getBoolean(1))
                throw new SQLException("Shop catalog is not ready");
        }
        try (var count =
                        connection.prepareStatement(
                                "SELECT COUNT(*) FROM shop_offer WHERE cosmetic_key IS NULL"
                                        + " AND (legacy_id IS NULL OR legacy_id NOT LIKE 'fun:%')");
                var row = count.executeQuery()) {
            row.next();
            if (row.getInt(1) >= MAX_CUSTOM_PRODUCTS)
                return new Result(false, "自定义商品数量已达到 " + MAX_CUSTOM_PRODUCTS + " 种", 0);
        }
        try (var insert =
                connection.prepareStatement(
                        "INSERT INTO shop_offer (name, item_id, item_count, price, description,"
                            + " listed, sort_order, item_spec, updated_at) VALUES (?, ?, ?, ?, ?,"
                            + " ?, ?, ?, CURRENT_TIMESTAMP(6))",
                        Statement.RETURN_GENERATED_KEYS)) {
            bind(insert, change);
            insert.executeUpdate();
            try (var keys = insert.getGeneratedKeys()) {
                if (!keys.next()) throw new SQLException("Shop product ID was not generated");
                long id = keys.getLong(1);
                return new Result(true, "已创建商品 #" + id + (change.listed() ? "，已上架" : "，未上架"), id);
            }
        }
    }

    public static Result modify(Connection connection, long id, Change patch, Long expectedRevision)
            throws SQLException {
        ShopOffer old = find(connection, Long.toString(id), true);
        if (old == null) return new Result(false, "商品 #" + id + " 不存在", id);
        if (expectedRevision != null && old.revision() != expectedRevision)
            return new Result(false, "商品已被其他管理员修改，请刷新后重新编辑", id);
        Change updated =
                new Change(
                        patch.name() == null ? old.name() : patch.name(),
                        patch.itemId() == null ? old.itemId() : patch.itemId(),
                        patch.itemCount() == null ? old.itemCount() : patch.itemCount(),
                        patch.price() == null ? old.price() : patch.price(),
                        patch.description() == null ? old.description() : patch.description(),
                        patch.listed() == null ? old.listed() : patch.listed(),
                        patch.sortOrder() == null ? old.sortOrder() : patch.sortOrder(),
                        patch.itemSpec() != null
                                ? patch.itemSpec()
                                : patch.itemId() == null ? old.itemSpec() : patch.itemId());
        if (old.cosmeticKey() != null
                && (!updated.itemId().equals(old.itemId())
                        || !updated.itemSpec().equals(old.itemSpec())
                        || updated.itemCount() != 1))
            return new Result(false, "外观商品的预览物品和每份数量不能修改", id);
        String invalid = validate(updated);
        if (invalid != null) return new Result(false, invalid, id);
        try (var update =
                connection.prepareStatement(
                        "UPDATE shop_offer SET name = ?, item_id = ?, item_count = ?, price = ?,"
                            + " description = ?, listed = ?, sort_order = ?, item_spec = ?,"
                            + " revision = revision + 1, updated_at = CURRENT_TIMESTAMP(6) WHERE"
                            + " offer_id = ?")) {
            bind(update, updated);
            update.setLong(9, id);
            update.executeUpdate();
        }
        return new Result(true, "已更新商品 #" + id + (updated.listed() ? "，已上架" : "，已下架"), id);
    }

    private static String validate(Change change) {
        if (change.name() == null || change.name().isBlank() || length(change.name()) > 64)
            return "商品名称需要 1—64 个字符";
        if (change.itemId() == null
                || change.itemId().length() > 128
                || !change.itemId().matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) return "物品 ID 无效";
        if (change.itemSpec() != null && change.itemSpec().length() > 2048)
            return "物品组件定义最多 2048 个字符";
        if (change.itemSpec() != null
                && !change.itemSpec().equals(change.itemId())
                && !change.itemSpec().startsWith(change.itemId() + "[")) return "物品定义与物品 ID 不一致";
        if (Boolean.TRUE.equals(change.listed())
                && change.itemSpec() != null
                && change.itemSpec().contains("contribution:weapon_skin/")
                && (change.itemId().equals("minecraft:firework_star")
                        || (change.itemId().equals("minecraft:wooden_sword")
                                && (change.itemSpec().contains("未定型")
                                        || change.itemSpec().contains("原初")))))
            return "原初武器已停用，请直接上架或购买具体款式";
        if (change.itemCount() == null || change.itemCount() < 1 || change.itemCount() > 64)
            return "每份数量需要 1—64 个";
        if (change.price() == null || change.price() < 1) return "售价需要 1—2147483647 贡献值";
        if (change.description() == null || length(change.description()) > 512)
            return "描述最多 512 个字符";
        if (change.listed() == null || change.sortOrder() == null) return "商品状态或排序无效";
        return null;
    }

    private static int length(String value) {
        return value.codePointCount(0, value.length());
    }

    private static void bind(PreparedStatement statement, Change change) throws SQLException {
        statement.setString(1, change.name());
        statement.setString(2, change.itemId());
        statement.setInt(3, change.itemCount());
        statement.setInt(4, change.price());
        statement.setString(5, change.description());
        statement.setBoolean(6, change.listed());
        statement.setInt(7, change.sortOrder());
        statement.setString(8, change.itemSpec() == null ? change.itemId() : change.itemSpec());
    }

    private static ShopOffer read(ResultSet rows) throws SQLException {
        return new ShopOffer(
                rows.getLong(1),
                rows.getString(2),
                rows.getString(3),
                rows.getInt(4),
                rows.getInt(5),
                rows.getString(6),
                rows.getBoolean(7),
                rows.getInt(8),
                rows.getLong(9),
                rows.getString(10),
                rows.getString(11),
                false,
                false);
    }

    private static void requireReady(Connection connection) throws SQLException {
        try (var query =
                        connection.prepareStatement(
                                "SELECT seeded FROM shop_catalog_state WHERE singleton_id = 1");
                var rows = query.executeQuery()) {
            if (!rows.next() || !rows.getBoolean(1))
                throw new SQLException("Shop catalog is waiting for the main server");
        }
    }

    private static Long number(String value) {
        try {
            long id = Long.parseLong(value);
            return id > 0 ? id : null;
        } catch (NumberFormatException invalid) {
            return null;
        }
    }
}
