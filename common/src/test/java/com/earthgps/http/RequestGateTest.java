package com.earthgps.http;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.*;

class RequestGateTest {
    @Test
    void concurrentRequestsAreSpacedAndThrottledRequestsFailPromptly() throws Exception {
        var gate = new RequestGate(Duration.ofMillis(60));
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = executor.submit(() -> { gate.awaitTurn(); return System.nanoTime(); });
            var second = executor.submit(() -> { gate.awaitTurn(); return System.nanoTime(); });
            assertTrue(Math.abs(first.get() - second.get()) >= Duration.ofMillis(50).toNanos());
        }
        gate.defer(Duration.ofHours(1));
        assertThrows(IOException.class, gate::awaitTurn);
    }
}
