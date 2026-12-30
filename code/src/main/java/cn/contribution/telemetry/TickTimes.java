package cn.contribution.telemetry;

import java.util.Arrays;

/** Fixed-size, server-thread histogram. Values are upper bounds, including partial windows. */
final class TickTimes {
    private static final long[] LIMIT_US = {
        1, 2, 5, 10, 20, 50, 100, 200, 300, 500, 750, 1000, 1500, 2000, 3000, 4000, 5000, 7500,
        10000, 12500, 15000, 20000, 25000, 30000, 35000, 40000, 45000, 50000, 60000, 75000, 100000,
        150000, 200000, 250000, 500000, 1000000
    };
    private final long[] counts = new long[LIMIT_US.length + 1];
    private long samples, maxMicros;

    void record(long nanos) {
        long micros = Math.ceilDiv(nanos, 1000L);
        int i = Arrays.binarySearch(LIMIT_US, micros);
        counts[i < 0 ? ~i : i]++;
        samples++;
        maxMicros = Math.max(maxMicros, micros);
    }

    long p95UpperMicros() {
        long rank = samples - samples / 20;
        for (int i = 0; i < LIMIT_US.length; i++) {
            rank -= counts[i];
            if (rank <= 0) return Math.min(maxMicros, LIMIT_US[i]);
        }
        return maxMicros;
    }

    void clear() {
        Arrays.fill(counts, 0);
        samples = maxMicros = 0;
    }
}
