package cn.contribution.shop;

import static cn.contribution.account.AccountService.uuidBytes;

import cn.contribution.database.DatabaseService;
import cn.contribution.runtime.ContributionRuntime;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** The three cosmetic award paths share one insert. Publish new skins only after JDBC commits. */
public final class CosmeticGrants {
    @FunctionalInterface
    public interface Operation<T> {
        T run(Connection connection, CosmeticGrants grants) throws Exception;
    }

    private record Unlock(UUID player, String key) {}

    private final List<Unlock> skins = new ArrayList<>();

    public static <T> CompletableFuture<T> transaction(DatabaseService db, Operation<T> work) {
        var grants = new CosmeticGrants();
        var result = db.transaction(c -> work.run(c, grants));
        result.thenAccept(
                unused -> {
                    for (var skin : grants.skins)
                        ContributionRuntime.skinUnlocked(db, skin.player(), skin.key());
                });
        return result;
    }

    public void insert(Connection c, UUID player, String key, UUID receipt) throws SQLException {
        try (var statement =
                c.prepareStatement(
                        "INSERT INTO player_cosmetic"
                                + " (player_uuid,cosmetic_key,receipt_id,unlocked_at) VALUES"
                                + " (?,?,?,CURRENT_TIMESTAMP(6))")) {
            statement.setBytes(1, uuidBytes(player));
            statement.setString(2, key);
            statement.setBytes(3, uuidBytes(receipt));
            statement.executeUpdate();
        }
        var cosmetic = Cosmetic.catalog().get(key);
        if (cosmetic != null && cosmetic.skin()) skins.add(new Unlock(player, key));
    }
}
