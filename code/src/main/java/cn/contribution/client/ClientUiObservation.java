package cn.contribution.client;

import cn.contribution.ui.UiPage;

import java.util.concurrent.TimeUnit;

/** Client-thread state for one visible mod page and one outstanding UI action. */
final class ClientUiObservation {
    @FunctionalInterface
    interface Sink {
        void event(String kind, Object... fields);
    }

    static final class ExportGate {
        private boolean started;
        private long last;

        long acquire(long now) {
            if (started) {
                long left = TimeUnit.SECONDS.toNanos(30) - (now - last);
                if (left > 0) return Math.ceilDiv(left, 1_000_000_000L);
            }
            last = now;
            started = true;
            return 0;
        }
    }

    private final Sink sink;
    private UiPage page;
    private long opened;
    private long frames, gaps, maxGap, slow, maxExtract, requests, responses;
    private long previous;
    private boolean consecutive;
    private UiPage pending;
    private long sent;

    ClientUiObservation(Sink sink) {
        this.sink = sink;
    }

    void open(UiPage next, long now) {
        if (next == page) return;
        close(now);
        page = next;
        opened = now;
        frames = gaps = maxGap = slow = maxExtract = requests = responses = 0;
    }

    void close(long now) {
        if (page == null) return;
        sink.event(
                "client_ui_visit",
                "surface",
                page.surface,
                "page",
                page.page,
                "duration_ms",
                millis(now - opened),
                "frames",
                frames,
                "gaps_100ms",
                gaps,
                "longest_gap_ms",
                millis(maxGap),
                "slow_extracts",
                slow,
                "max_extract_ms",
                millis(maxExtract),
                "requests",
                requests,
                "responses",
                responses);
        page = null;
        consecutive = false;
    }

    // Only primitive counters are touched during rendering. No log entry is made per frame.
    void frame(long start, long end, boolean focused) {
        if (page == null) return;
        if (!focused) {
            consecutive = false;
            return;
        }
        frames++;
        if (consecutive) {
            long elapsed = start - previous;
            if (elapsed >= 100_000_000L) gaps++;
            maxGap = Math.max(maxGap, elapsed);
        }
        previous = start;
        consecutive = true;
        long extract = end - start;
        if (extract >= 50_000_000L) slow++;
        maxExtract = Math.max(maxExtract, extract);
    }

    private boolean fromDialog;

    void dialogRequest(long now) {
        request(now);
        fromDialog = pending != null;
    }

    boolean waitingForDialog() {
        return pending != null && fromDialog;
    }

    void expire(long now) {
        if (waitingForDialog() && now - sent >= TimeUnit.SECONDS.toNanos(15)) {
            sink.event("client_ui_unconfirmed", "surface", pending.surface, "page", pending.page);
            cancel();
        }
    }

    void dialogResponse(UiPage next, long now) {
        expire(now);
        if (pending != null && page == next && !pending.surface.equals(next.surface)) {
            responses++;
            if (now >= sent && now - sent <= TimeUnit.SECONDS.toNanos(15))
                sink.event(
                        "client_ui_transition",
                        "surface",
                        next.surface,
                        "from_surface",
                        pending.surface,
                        "from_page",
                        pending.page,
                        "to_page",
                        next.page,
                        "wait_ms",
                        millis(now - sent));
            cancel();
        } else response(next, now);
    }

    void request(long now) {
        fromDialog = false;
        if (page == null) return;
        requests++;
        pending = page;
        sent = now;
    }

    void response(UiPage next, long now) {
        if (page == null || !page.surface.equals(next.surface)) return;
        responses++;
        if (pending == null || !pending.surface.equals(next.surface)) return;
        long elapsed = now - sent;
        var from = pending;
        cancel();
        if (elapsed < 0 || elapsed > TimeUnit.SECONDS.toNanos(30)) return;
        sink.event(
                "client_ui_wait",
                "surface",
                next.surface,
                "from_page",
                from.page,
                "to_page",
                next.page,
                "wait_ms",
                millis(elapsed));
    }

    void cancel() {
        pending = null;
    }

    private static long millis(long nanos) {
        return TimeUnit.NANOSECONDS.toMillis(Math.max(0, nanos));
    }
}
