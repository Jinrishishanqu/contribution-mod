package cn.contribution.title;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Server-thread projection of the public title card. Never modifies a server scoreboard. */
public final class TitleNameplates {
    private static final int RECHECK_TICKS = 20 * 60;
    private final MinecraftServer server;
    private final TitleService titles;
    private final Map<UUID, Session> online = new HashMap<>();

    private static final class Session {
        final ServerGamePacketListenerImpl connection;
        final boolean nativeLabels;
        final UUID id;
        final String name;
        final String teamId;
        String label = "";
        PlayerTeam vanilla;
        int nextCheck;
        boolean pending, dirty;

        Session(ServerPlayer player) {
            connection = player.connection;
            nativeLabels = ServerPlayNetworking.canSend(player, TitleLabelPayload.TYPE);
            id = player.getUUID();
            name = player.getGameProfile().name();
            teamId = teamId(id);
        }

        void showTo(Session viewer) {
            if (viewer.nativeLabels) {
                if (!label.isEmpty()) viewer.send(new TitleLabelPayload(id, label));
            } else if (vanilla != null) {
                viewer.connection.send(
                        ClientboundSetPlayerTeamPacket.createAddOrModifyPacket(vanilla, true));
            }
        }

        void send(TitleLabelPayload value) {
            ServerPlayNetworking.send(connection.player, value);
        }
    }

    public TitleNameplates(MinecraftServer server, TitleService titles) {
        this.server = server;
        this.titles = titles;
    }

    public void joined(ServerPlayer player) {
        Session current = online.get(player.getUUID());
        if (current == null || current.connection != player.connection) {
            if (current != null) remove(current);
            current = new Session(player);
            if (current.nativeLabels) current.send(TitleLabelPayload.RESET);
            for (var existing : online.values()) existing.showTo(current);
            online.put(current.id, current);
        }
        request(current);
    }

    public void left(ServerPlayer player) {
        var session = online.get(player.getUUID());
        if (session != null && session.connection == player.connection) remove(session);
    }

    private void remove(Session session) {
        online.remove(session.id);
        update(session, "");
    }

    public void clear() {
        online.clear();
    }

    public void changed(ServerPlayer player) {
        var session = online.get(player.getUUID());
        if (session != null && session.connection == player.connection) request(session);
    }

    // Runs once a second. Spread cross-server changes and rank revalidation over time.
    public void tick(int tick) {
        boolean issued = false;
        for (var s : online.values()) {
            if (s.connection.player.hasDisconnected()) continue;
            if (!s.label.isEmpty() && (s.vanilla != null) != canUsePrefix(s)) syncVanilla(s);
            if (!issued && !s.pending && tick - s.nextCheck >= 0) {
                request(s);
                issued = true;
            }
        }
    }

    // Coalesce changes during a read. An old completion cannot replace newer equipment or
    // attach to the next connection for the same UUID.
    private void request(Session s) {
        if (s.pending) {
            s.dirty = true;
            return;
        }
        s.pending = true;
        titles.card(s.id)
                .whenComplete(
                        (card, error) ->
                                server.execute(
                                        () -> {
                                            if (online.get(s.id) != s
                                                    || s.connection.player.hasDisconnected())
                                                return;
                                            s.pending = false;
                                            if (s.dirty) {
                                                s.dirty = false;
                                                request(s);
                                                return;
                                            }
                                            s.nextCheck =
                                                    server.getTickCount()
                                                            + (error == null ? RECHECK_TICKS : 200);
                                            update(
                                                    s,
                                                    error != null || card == null
                                                            ? ""
                                                            : card.name());
                                        }));
    }

    private void update(Session s, String label) {
        if (s.label.equals(label)) return;
        s.label = label;
        var payload = new TitleLabelPayload(s.id, label);
        for (var viewer : online.values()) if (viewer.nativeLabels) viewer.send(payload);
        syncVanilla(s);
    }

    private static boolean canUsePrefix(Session s) {
        return !s.label.isEmpty()
                && s.connection.player.getTeam() == null
                && s.connection.player.level().getScoreboard().getPlayerTeam(s.teamId) == null;
    }

    // Vanilla name tags take their prefix from a team. Use a private, packet-only team for
    // each unteamed wearer. The server and modded viewers never join these teams.
    private static String teamId(UUID id) {
        return "ct_" + id.toString().replace("-", "").substring(0, 13);
    }

    static PlayerTeam temporaryTeam(UUID id, String name, String label) {
        var team = new PlayerTeam(new Scoreboard(), teamId(id));
        team.setSeeFriendlyInvisibles(false);
        team.setPlayerPrefix(new TitleLabelPayload(id, label).prefix());
        team.getPlayers().add(name);
        return team;
    }

    private void syncVanilla(Session s) {
        ClientboundSetPlayerTeamPacket packet;
        if (canUsePrefix(s)) {
            boolean add = s.vanilla == null;
            s.vanilla = temporaryTeam(s.id, s.name, s.label);
            packet = ClientboundSetPlayerTeamPacket.createAddOrModifyPacket(s.vanilla, add);
        } else {
            if (s.vanilla == null) return;
            var previous = s.vanilla;
            s.vanilla = null;
            // A newly created real team with this identifier must not be removed.
            if (s.connection.player.level().getScoreboard().getPlayerTeam(s.teamId) != null) return;
            packet = ClientboundSetPlayerTeamPacket.createRemovePacket(previous);
        }
        for (var viewer : online.values()) if (!viewer.nativeLabels) viewer.connection.send(packet);
    }
}
