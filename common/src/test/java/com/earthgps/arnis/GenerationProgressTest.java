package com.earthgps.arnis;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicLong;

import static com.earthgps.arnis.GenerationProgress.Stage.*;
import static org.junit.jupiter.api.Assertions.*;

class GenerationProgressTest {
    @Test
    void reportsActualElapsedTimeWithoutInventingProgress() {
        AtomicLong clock = new AtomicLong();
        GenerationProgress progress = new GenerationProgress(clock::get);
        clock.set(65_000_000_000L);
        assertNull(progress.percent());
        assertEquals("1:05", GenerationProgress.time(progress.elapsedSeconds()));
        assertEquals(65, progress.secondsIn(PREPARING));
    }

    @Test
    void delayedUploadPacketsCannotReplaceLoadingOrResetTheClock() {
        AtomicLong clock = new AtomicLong();
        GenerationProgress progress = new GenerationProgress(clock::get);
        clock.set(2_000_000_000L);
        progress.update(GENERATING, 20);
        clock.set(12_000_000_000L);
        progress.update(TRANSFERRING, 80);
        clock.set(15_000_000_000L);
        progress.update(WAITING, null);
        clock.set(20_000_000_000L);
        progress.update(APPLYING, 30);
        progress.update(TRANSFERRING, 100);
        assertEquals(APPLYING, progress.stage());
        assertEquals(30, progress.percent());
        assertEquals(10, progress.secondsIn(GENERATING));
        assertEquals(3, progress.secondsIn(TRANSFERRING));
        assertEquals(5, progress.secondsIn(WAITING));
        assertEquals(20, progress.elapsedSeconds());
    }

    @Test
    void completionFreezesTimingsAndRejectsLateCallbacks() {
        AtomicLong clock = new AtomicLong();
        GenerationProgress progress = new GenerationProgress(clock::get);
        progress.update(GENERATING, 50);
        clock.set(6_000_000_000L);
        progress.update(SYNCING, null);
        clock.set(9_000_000_000L);
        progress.finish();
        clock.set(120_000_000_000L);
        progress.update(SYNCING, 100);
        progress.finish();
        assertEquals(9, progress.elapsedSeconds());
        assertEquals(6, progress.secondsIn(GENERATING));
        assertEquals(3, progress.secondsIn(SYNCING));
        assertNull(progress.percent());
    }

    @Test
    void eachStageHasItsOwnPercentage() {
        GenerationProgress progress = new GenerationProgress();
        progress.update(GENERATING, 100);
        progress.update(TRANSFERRING, 4);
        assertEquals(4, progress.percent());
        progress.update(TRANSFERRING, 1);
        assertEquals(4, progress.percent());
        progress.update(WAITING, null);
        assertNull(progress.percent());
    }
}
