package cn.contribution.ui;

import com.google.gson.Gson;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;

/** Sends already-queried account views to clients that opted into the richer UI. */
public final class ContributionUiNetwork {
    private static final Gson JSON = new Gson();

    private ContributionUiNetwork() {}

    public static boolean available(ServerPlayer player) {
        return ServerPlayNetworking.canSend(player, ContributionSnapshotPayload.TYPE);
    }

    public static void send(ServerPlayer player, Snapshot snapshot) {
        var payload =
                new ContributionSnapshotPayload(
                        JSON.toJson(
                                withNavigation(
                                        snapshot,
                                        ContributionDialogs.currentRequest(player.getUUID()))));
        if (!payload.fits()) {
            player.sendSystemMessage(
                    net.minecraft.network.chat.Component.literal("页面内容过多，请缩小查询范围后重试。"));
            return;
        }
        ServerPlayNetworking.send(player, payload);
        UiPage.contribution(snapshot.view()).sent(player.getUUID(), true);
    }

    static Snapshot withNavigation(Snapshot snapshot) {
        return withNavigation(snapshot, snapshot.view());
    }

    static Snapshot withNavigation(Snapshot snapshot, String request) {
        var actions = new java.util.ArrayList<Action>();
        for (var action : snapshot.actions()) {
            if (!action.command().equals("contribution ui back")
                    && !action.command().equals("contribution ui home")) actions.add(action);
        }
        if (!snapshot.view().equals("home")) {
            actions.add(new Action("返回上级", "contribution ui back"));
            actions.add(new Action("首页", "contribution ui home"));
        }
        actions.add(new Action("关闭", "contribution ui close"));
        return new Snapshot(
                snapshot.title(),
                snapshot.view(),
                snapshot.headers(),
                snapshot.rows(),
                actions,
                snapshot.note(),
                snapshot.fields(),
                snapshot.rowCommands());
    }

    public record Action(String label, String command) {}

    public record Field(String key, String label, String value, int maxLength) {}

    public record Snapshot(
            String title,
            String view,
            List<String> headers,
            List<List<String>> rows,
            List<Action> actions,
            String note,
            List<Field> fields,
            List<String> rowCommands) {
        public Snapshot(
                String title,
                String view,
                List<String> headers,
                List<List<String>> rows,
                List<Action> actions,
                String note) {
            this(title, view, headers, rows, actions, note, List.of(), List.of());
        }
    }
}
