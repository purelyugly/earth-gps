package com.earthgps.arnis;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ArnisJobQueueTest {
    @Test
    void preservesFifoOrderAndCancelsOnlyMatchingPlayer() {
        ArnisJobQueue queue = new ArnisJobQueue();
        UUID alice = UUID.randomUUID();
        UUID bob = UUID.randomUUID();

        var r1 = queue.enqueue(new ArnisJobQueue.AreaRequest(alice, "Alice", "en_us", 0, 0, 0f, 1, true, false, "384x384"));
        var r2 = queue.enqueue(new ArnisJobQueue.TpGenRequest(bob, "Bob", "ru_ru", 40.7, -74.0, "NY", 1, "NY (384x384)"));
        var r3 = queue.enqueue(new ArnisJobQueue.AreaRequest(alice, "Alice", "en_us", 500, 0, 0f, 3, false, false, "1152x1152"));

        assertEquals(ArnisJobQueue.EnqueueStatus.QUEUED, r1.status());
        assertEquals(1, r1.position());
        assertEquals(2, r2.position());
        assertEquals(3, r3.position());

        int cancelled = queue.cancelForPlayer(alice);
        assertEquals(2, cancelled);
        assertEquals(1, queue.size());

        ArnisJobQueue.Request next = queue.pollNext();
        assertEquals(bob, next.requesterId());
        assertNull(queue.pollNext());
    }

    @Test
    void enforcesPerPlayerAndTotalLimits() {
        ArnisJobQueue queue = new ArnisJobQueue();
        UUID alice = UUID.randomUUID();

        for (int i = 0; i < ArnisJobQueue.MAX_PER_PLAYER; i++) {
            var res = queue.enqueue(new ArnisJobQueue.AreaRequest(alice, "Alice", "en_us", i * 400, 0, 0f, 1, true, false, "384x384"));
            assertEquals(ArnisJobQueue.EnqueueStatus.QUEUED, res.status());
        }
        var overPlayer = queue.enqueue(new ArnisJobQueue.AreaRequest(alice, "Alice", "en_us", 9999, 0, 0f, 1, true, false, "384x384"));
        assertEquals(ArnisJobQueue.EnqueueStatus.PLAYER_LIMIT, overPlayer.status());

        for (int i = 0; i < ArnisJobQueue.MAX_TOTAL_QUEUED - ArnisJobQueue.MAX_PER_PLAYER; i++) {
            UUID other = UUID.randomUUID();
            var res = queue.enqueue(new ArnisJobQueue.AreaRequest(other, "P" + i, "en_us", 0, 0, 0f, 1, true, false, "384x384"));
            assertEquals(ArnisJobQueue.EnqueueStatus.QUEUED, res.status());
        }
        var full = queue.enqueue(new ArnisJobQueue.AreaRequest(UUID.randomUUID(), "Extra", "en_us", 0, 0, 0f, 1, true, false, "384x384"));
        assertEquals(ArnisJobQueue.EnqueueStatus.QUEUE_FULL, full.status());
    }
}
