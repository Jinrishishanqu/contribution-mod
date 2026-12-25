package cn.contribution.client;

import cn.contribution.ui.UiPage;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;

/** Deterministic clock, no graphics context and no files. */
public final class ClientUiObservationChecks {
    private ClientUiObservationChecks() {}

    public static void run() {
        run((kind, fields) -> {});
    }

    public static void run(BiConsumer<String, Object[]> sink) {
        var gate = new ClientUiObservation.ExportGate();
        check(
                gate.acquire(0) == 0
                        && gate.acquire(1) == 30
                        && gate.acquire(29_999_999_999L) == 1
                        && gate.acquire(30_000_000_000L) == 0,
                "cooldown uses elapsed real time and admits exactly at 30s");
        var logged = new ArrayList<Map<String, Object>>();
        var data =
                new ClientUiObservation(
                        (kind, fields) -> {
                            Map<String, Object> event = new HashMap<>();
                            event.put("kind", kind);
                            if (fields.length > 48 || fields.length % 2 != 0)
                                throw new AssertionError("Invalid UI event field count");
                            for (int index = 0; index < fields.length; index += 2) {
                                String key = (String) fields[index];
                                Object value = fields[index + 1];
                                if (!key.matches("[a-z][a-z0-9_]*")
                                        || !(value instanceof Long
                                                || value instanceof String str
                                                        && str.matches("[a-z_]+"))
                                        || event.put(key, value) != null)
                                    throw new AssertionError("Unexpected UI diagnostic field");
                            }
                            logged.add(event);
                            sink.accept(kind, fields);
                        });
        data.open(UiPage.MARKET, 0);
        data.frame(0, 3_000_000L, true);
        data.open(UiPage.MARKET, 10_000_000L);
        data.frame(100_000_000L, 150_000_000L, true);
        data.frame(170_000_000L, 260_000_000L, false);
        data.frame(1_000_000_000L, 1_003_000_000L, true);
        data.request(1_010_000_000L);
        data.request(1_020_000_000L);
        data.response(UiPage.CATALOG, 1_025_000_000L);
        check(logged.isEmpty(), "frames, resizes and unrelated events must not emit rows");
        data.close(1_100_000_000L);
        data.open(UiPage.DETAIL, 1_100_000_000L);
        data.response(UiPage.DETAIL, 1_101_000_000L);
        data.response(UiPage.DETAIL, 1_102_000_000L);
        check(logged.size() == 2, "one visit and one observed wait");
        var visit = logged.getFirst();
        check(
                "client_ui_visit".equals(visit.get("kind"))
                        && "market".equals(visit.get("page"))
                        && visit.get("duration_ms").equals(1100L)
                        && visit.get("frames").equals(3L)
                        && visit.get("gaps_100ms").equals(1L)
                        && visit.get("longest_gap_ms").equals(100L)
                        && visit.get("slow_extracts").equals(1L)
                        && visit.get("max_extract_ms").equals(50L)
                        && visit.get("requests").equals(2L)
                        && visit.get("responses").equals(0L),
                "ignore background frames and reset the interval after loss of focus");
        var wait = logged.getLast();
        check(
                wait.equals(
                        Map.of(
                                "kind",
                                "client_ui_wait",
                                "surface",
                                "stock",
                                "from_page",
                                "market",
                                "to_page",
                                "detail",
                                "wait_ms",
                                81L)),
                "only the most recent UI request may generate a wait");
        data.request(2_000_000_000L);
        data.response(UiPage.DETAIL, 33_000_000_000L);
        data.request(34_000_000_000L);
        data.cancel();
        data.response(UiPage.DETAIL, 34_010_000_000L);
        data.close(35_000_000_000L);
        data.close(36_000_000_000L);
        check(
                logged.size() == 3 && logged.getLast().get("responses").equals(4L),
                "timeout, cancelled wait and idempotent close");
        var transitions = new java.util.ArrayList<String>();
        var probe = new ClientUiObservation((kind, fields) -> transitions.add(kind));
        probe.open(UiPage.MAIL, 0);
        probe.dialogRequest(20);
        probe.close(21);
        probe.open(UiPage.HUB, 30);
        probe.dialogResponse(UiPage.HUB, 31);
        probe.dialogRequest(32);
        probe.close(33);
        probe.expire(16_000_000_000L);
        check(
                transitions.equals(
                                java.util.List.of(
                                        "client_ui_visit",
                                        "client_ui_transition",
                                        "client_ui_visit",
                                        "client_ui_unconfirmed"))
                        && !probe.waitingForDialog(),
                "dialog transitions and unconfirmed requests");
        check(
                UiPage.dialog("mail") == UiPage.MAIL
                        && UiPage.dialog("facility") == UiPage.FACILITY
                        && UiPage.dialog("task") == UiPage.TASK
                        && UiPage.dialog("mail private") == UiPage.MESSAGE,
                "only known server page keys");
        for (var page : UiPage.values()) {
            check(
                    Set.of("stock", "shop", "contribution", "skin", "community")
                                    .contains(page.surface)
                            && page.page.matches("[a-z_]+"),
                    "closed page vocabulary");
        }
        check(
                UiPage.contribution("history private") == UiPage.MESSAGE
                        && UiPage.shop("arbitrary input") == UiPage.NOTICE
                        && UiPage.stock("clock") == null
                        && UiPage.stock("anything") == null,
                "reject raw payload labels and stock heartbeats");
    }

    private static void check(boolean condition, String what) {
        if (!condition) throw new AssertionError(what);
    }
}
