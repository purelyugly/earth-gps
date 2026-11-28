package com.earthgps.http;

import java.time.Duration;

final class RequestGate {
    private final long intervalNanos;
    private long nextStart;

    RequestGate(Duration interval) {
        intervalNanos = interval.toNanos();
    }

    synchronized void awaitTurn() throws InterruptedException, java.io.IOException {
        long remaining = nextStart - System.nanoTime();
        if (remaining > Duration.ofSeconds(30).toNanos()) throw new java.io.IOException("Service is temporarily throttled; retry later");
        if (remaining > 0) java.util.concurrent.TimeUnit.NANOSECONDS.sleep(remaining);
        nextStart = System.nanoTime() + intervalNanos;
    }

    synchronized void defer(Duration duration) {
        nextStart = Math.max(nextStart, System.nanoTime() + duration.toNanos());
    }
}
