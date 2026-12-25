package cn.contribution.runtime;

import cn.contribution.industry.CompletedCombat;
import cn.contribution.stock.StockUiNetwork;

import java.util.Set;
import java.util.UUID;

public final class PlayerSessionsChecks {
    private PlayerSessionsChecks() {}

    public static void run() throws ReflectiveOperationException {
        UUID leaving = UUID.randomUUID(), staying = UUID.randomUUID();
        var field = StockUiNetwork.class.getDeclaredField("FORCE_VANILLA");
        field.setAccessible(true);
        var vanilla = (Set<?>) field.get(null);
        for (UUID id : Set.of(leaving, staying)) {
            StockUiNetwork.useVanilla(id);
            if (!CompletedCombat.treatmentAllowed(id, 1))
                throw new AssertionError("unexpected treatment state");
        }
        PlayerSessions.forget(leaving);
        if (vanilla.contains(leaving)
                || !vanilla.contains(staying)
                || !CompletedCombat.treatmentAllowed(leaving, 2)
                || CompletedCombat.treatmentAllowed(staying, 2))
            throw new AssertionError("disconnect must only dispose the departing session");
        PlayerSessions.clear();
        PlayerSessions.clear();
        if (!vanilla.isEmpty() || !CompletedCombat.treatmentAllowed(staying, 3))
            throw new AssertionError("old session leaked across worlds");
        PlayerSessions.forget(staying);
        System.out.println("PLAYER_SESSIONS_PASS");
    }
}
