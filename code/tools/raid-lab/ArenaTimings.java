package smoke;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Test JVM only. No file writes during gameplay, no world/player references. Timers are inclusive.
 * Field printing and guard logic are children of engine.tick.
 */
public final class ArenaTimings {
    private static final int LIMIT = 36_000;
    private static final int WIDTH = 16;
    private static final String HEADER =
            "tick,end_ms,interval_ns,tick_ns,cpu_ns,engine_ns,print_ns,guards_ns,"
                + "autosave_ns,players_ns,chunks_ns,entities_ns,metadata_ns,leveldat_ns,casts,volleys";
    private static final long[] samples = new long[LIMIT * WIDTH];
    private static final ThreadMXBean threads = ManagementFactory.getThreadMXBean();
    private static final boolean cpuAvailable =
            threads.isCurrentThreadCpuTimeSupported() && threads.isThreadCpuTimeEnabled();
    private static int count;
    private static long begin, cpuStart, interval, engine, printing, guards;
    private static long startEngine, startPrinting, startGuards, startSave, autoSave;
    private static int casts, volleys;
    private static final long[] saveStart = new long[5], saveDuration = new long[5];

    public static void start() {
        long now = System.nanoTime();
        interval = begin == 0 ? 0 : now - begin;
        begin = now;
        cpuStart = cpuAvailable ? threads.getCurrentThreadCpuTime() : 0;
        java.util.Arrays.fill(saveDuration, 0);
        engine = printing = guards = autoSave = casts = volleys = 0;
    }

    public static void finish() {
        if (count >= LIMIT) return;
        int i = count * WIDTH;
        samples[i++] = ++count;
        samples[i++] = System.currentTimeMillis();
        samples[i++] = interval;
        samples[i++] = System.nanoTime() - begin;
        samples[i++] = cpuAvailable ? threads.getCurrentThreadCpuTime() - cpuStart : -1;
        samples[i++] = engine;
        samples[i++] = printing;
        samples[i++] = guards;
        samples[i++] = autoSave;
        for (long time : saveDuration) samples[i++] = time;
        samples[i++] = casts;
        samples[i] = volleys;
    }

    public static void engineIn() {
        startEngine = System.nanoTime();
    }

    public static void engineOut() {
        engine += System.nanoTime() - startEngine;
    }

    public static void printIn() {
        startPrinting = System.nanoTime();
    }

    public static void printOut() {
        printing += System.nanoTime() - startPrinting;
    }

    public static void guardsIn() {
        startGuards = System.nanoTime();
    }

    public static void guardsOut() {
        guards += System.nanoTime() - startGuards;
    }

    public static void saveIn() {
        startSave = System.nanoTime();
    }

    public static void saveOut() {
        autoSave += System.nanoTime() - startSave;
    }

    public static void saveStepIn(int phase) {
        saveStart[phase] = System.nanoTime();
    }

    public static void saveStepOut(int phase) {
        saveDuration[phase] += System.nanoTime() - saveStart[phase];
    }

    public static void charge() {
        casts++;
    }

    public static void release() {
        volleys++;
    }

    public static void save() throws java.io.IOException {
        try (var out = Files.newBufferedWriter(Path.of("tick-samples.csv"))) {
            out.write(HEADER);
            out.newLine();
            for (int n = 0; n < count * WIDTH; n++) {
                out.write(Long.toString(samples[n]));
                if (n % WIDTH == WIDTH - 1) out.newLine();
                else out.write(',');
            }
        }
    }
}
