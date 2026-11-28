package com.earthgps.arnis;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CoopSessionRegistryTest {
    private static ArnisJobQueue.AreaRequest areaReq(UUID requester, int span) {
        return new ArnisJobQueue.AreaRequest(requester, "Host", "ru_ru", 0, 0, 0, span, false, false, "test");
    }

    @Test
    void twoPlayerAcceptStartsImmediatelyAndDeclineCancels() {
        CoopSessionRegistry reg = new CoopSessionRegistry();
        UUID hostId = UUID.randomUUID();
        UUID friendId = UUID.randomUUID();
        var host = new CoopSessionRegistry.Participant(RemoteWorkerRegistry.HOST_WORKER_ID, "Host", true);
        var friend = new CoopSessionRegistry.Participant(friendId, "Friend", false);

        var session = reg.create(hostId, "Host", areaReq(hostId, 6), host, List.of(friend), 1000L);
        assertNotNull(session);
        assertEquals(2, session.totalCount());

        var accepted = reg.accept(session.id(), friendId, false, 2000L);
        assertEquals(CoopSessionRegistry.ResponseOutcome.READY_TO_START, accepted.outcome());
        assertEquals(2, accepted.session().accepted().size());

        var second = reg.create(hostId, "Host", areaReq(hostId, 9), host, List.of(friend), 3000L);
        var declined = reg.decline(second.id(), friendId, false, 4000L);
        assertEquals(CoopSessionRegistry.ResponseOutcome.CANCELLED_NOT_ENOUGH, declined.outcome());
    }

    @Test
    void threePlayerSessionAllowsEarlyStartAfterFirstJoin() {
        CoopSessionRegistry reg = new CoopSessionRegistry();
        UUID hostId = UUID.randomUUID();
        UUID friend1 = UUID.randomUUID();
        UUID friend2 = UUID.randomUUID();
        var host = new CoopSessionRegistry.Participant(RemoteWorkerRegistry.HOST_WORKER_ID, "Host", true);
        var p1 = new CoopSessionRegistry.Participant(friend1, "Alice", false);
        var p2 = new CoopSessionRegistry.Participant(friend2, "Bob", false);

        var session = reg.create(hostId, "Host", areaReq(hostId, 9), host, List.of(p1, p2), 1000L);
        assertNotNull(session);
        assertNull(reg.consumeForStart(session.id(), hostId, 1500L));

        var firstJoin = reg.accept(session.id(), friend1, false, 2000L);
        assertEquals(CoopSessionRegistry.ResponseOutcome.JOINED_WAIT, firstJoin.outcome());
        assertTrue(firstJoin.session().canStartNow());

        assertNull(reg.consumeForStart(session.id(), friend1, 2500L));
        var started = reg.consumeForStart(session.id(), hostId, 2600L);
        assertNotNull(started);
        assertEquals(2, started.accepted().size());
    }

    @Test
    void declineOfThirdStartsWithRemainingTwo() {
        CoopSessionRegistry reg = new CoopSessionRegistry();
        UUID hostId = UUID.randomUUID();
        UUID friend1 = UUID.randomUUID();
        UUID friend2 = UUID.randomUUID();
        var host = new CoopSessionRegistry.Participant(RemoteWorkerRegistry.HOST_WORKER_ID, "Host", true);
        var p1 = new CoopSessionRegistry.Participant(friend1, "Alice", false);
        var p2 = new CoopSessionRegistry.Participant(friend2, "Bob", false);

        var session = reg.create(hostId, "Host", areaReq(hostId, 9), host, List.of(p1, p2), 1000L);
        reg.accept(session.id(), friend1, false, 2000L);
        var secondDecline = reg.decline(session.id(), friend2, false, 3000L);
        assertEquals(CoopSessionRegistry.ResponseOutcome.READY_TO_START, secondDecline.outcome());
        assertEquals(2, secondDecline.session().accepted().size());
    }

    @Test
    void expiredSessionRejectsResponses() {
        CoopSessionRegistry reg = new CoopSessionRegistry();
        UUID hostId = UUID.randomUUID();
        UUID friendId = UUID.randomUUID();
        var host = new CoopSessionRegistry.Participant(RemoteWorkerRegistry.HOST_WORKER_ID, "Host", true);
        var friend = new CoopSessionRegistry.Participant(friendId, "Friend", false);

        var session = reg.create(hostId, "Host", areaReq(hostId, 6), host, List.of(friend), 1000L);
        var late = reg.accept(session.id(), friendId, false, 1000L + CoopSessionRegistry.SESSION_TTL_MS);
        assertEquals(CoopSessionRegistry.ResponseOutcome.IGNORED, late.outcome());
    }
}
