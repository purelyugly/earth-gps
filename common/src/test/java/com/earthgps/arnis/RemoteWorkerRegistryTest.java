package com.earthgps.arnis;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RemoteWorkerRegistryTest {
    @Test
    void tracksWorkerLifecycleAndChoiceToOfferFlow() {
        RemoteWorkerRegistry reg = new RemoteWorkerRegistry();
        UUID host = UUID.randomUUID();
        UUID friend = UUID.randomUUID();

        reg.register(friend, "Alex", true, "arnis 3.5.0");
        assertTrue(reg.hasRemoteWorker(friend));
        assertEquals("arnis 3.5.0", reg.getRemoteWorker(friend).version());

        ArnisJobQueue.Request req = new ArnisJobQueue.AreaRequest(host, "Host", "ru_ru", 0, 0, 0f, 3, false, false, "1152x1152");
        var choice = reg.createChoice(host, "Host", req);
        assertNull(reg.consumeChoice(choice.id(), friend));
        var consumedChoice = reg.consumeChoice(choice.id(), host);
        assertNotNull(consumedChoice);
        assertNull(reg.consumeChoice(choice.id(), host));

        var offer = reg.createOffer(consumedChoice, friend, "Alex");
        assertNull(reg.consumeOffer(offer.id(), host, true));
        var consumedOffer = reg.consumeOffer(offer.id(), friend, false);
        assertNotNull(consumedOffer);
        assertEquals("1152x1152", consumedOffer.request().previewLabel());

        reg.unregister(friend);
        assertFalse(reg.hasRemoteWorker(friend));
    }
}
