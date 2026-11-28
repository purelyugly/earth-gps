package com.earthgps.arnis;

import java.util.EnumMap;
import java.util.Map;
import java.util.function.LongSupplier;

/** Server-owned timing. Percentages refer to a single stage, never an estimated total. */
public final class GenerationProgress {
    enum Stage { PREPARING, GENERATING, PACKING, TRANSFERRING, WAITING, APPLYING, SYNCING }

    private final LongSupplier clock;
    private final long started;
    private final Map<Stage, Long> durations = new EnumMap<>(Stage.class);
    private Stage stage = Stage.PREPARING;
    private long stageStarted;
    private Integer percent;
    private boolean finished;
    private long stopped;

    GenerationProgress() { this(System::nanoTime); }

    GenerationProgress(LongSupplier clock) {
        this.clock = clock;
        this.started = clock.getAsLong();
        this.stageStarted = started;
    }

    void update(Stage next, Integer value) {
        if (finished || next.ordinal() < stage.ordinal()) return;
        if (next != stage) {
            long now = clock.getAsLong();
            durations.merge(stage, Math.max(0L, now - stageStarted), Long::sum);
            stageStarted = now;
            stage = next;
            percent = null;
        }
        if (value != null) {
            int clamped = Math.clamp(value, 0, 100);
            percent = percent == null ? clamped : Math.max(percent, clamped);
        }
    }

    void finish() {
        if (finished) return;
        stopped = clock.getAsLong();
        durations.merge(stage, Math.max(0L, stopped - stageStarted), Long::sum);
        finished = true;
    }

    Stage stage() { return stage; }
    Integer percent() { return percent; }
    long elapsedSeconds() { return Math.max(0L, ((finished ? stopped : clock.getAsLong()) - started) / 1_000_000_000L); }

    long secondsIn(Stage... stages) {
        long total = 0;
        for (Stage item : stages) {
            total += durations.getOrDefault(item, 0L);
            if (!finished && item == stage) total += Math.max(0L, clock.getAsLong() - stageStarted);
        }
        return total / 1_000_000_000L;
    }

    public static String time(long seconds) {
        long value = Math.max(0L, seconds);
        return value / 60 + ":" + (value % 60 < 10 ? "0" : "") + value % 60;
    }
}
