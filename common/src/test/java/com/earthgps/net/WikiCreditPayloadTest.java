package com.earthgps.net;

import com.earthgps.http.WikiImageCredit;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class WikiCreditPayloadTest {
    private static final WikiImageCredit CREDIT = new WikiImageCredit("Original Author", "Required credit", "CC BY-SA 4.0",
            "https://creativecommons.org/licenses/by-sa/4.0/", "https://commons.wikimedia.org/wiki/File:Image.jpg");

    @Test
    void inspectionPacketPreservesImageCredit() {
        var result = new InspectResultPayload(1, true, "", 1, 2, 3, 48, 2, 10, "Place", "Address", true,
                "Article", "Description", "Excerpt", "https://en.wikipedia.org/wiki/Article", "https://upload.wikimedia.org/wikipedia/commons/a/ab/Image.jpg", CREDIT);
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            InspectResultPayload.CODEC.encode(buffer, result);
            assertEquals(result, InspectResultPayload.CODEC.decode(buffer));
            assertEquals(0, buffer.readableBytes());
        } finally { buffer.release(); }
    }

    @Test
    void roundStatePreservesCreditAlongsideExistingGameFields() {
        var result = new SoloRoundPayloads.RoundResult("paris", "Paris", "France", "FR", true,
                48.8, 2.3, 48.85, 2.29, 100, 4500, "France", true, false, 30, false, 0,
                "Article", "Excerpt", "https://en.wikipedia.org/wiki/Article", "https://upload.wikimedia.org/wikipedia/commons/a/ab/Image.jpg", CREDIT);
        var state = new SoloRoundPayloads.State(SoloRoundPayloads.Phase.RESULT, 1, List.of(result),
                SoloRoundPayloads.Preparation.READY, false, List.of(), false);
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            SoloRoundPayloads.State.CODEC.encode(buffer, state);
            assertEquals(state, SoloRoundPayloads.State.CODEC.decode(buffer));
            assertEquals(0, buffer.readableBytes());
        } finally { buffer.release(); }
    }
}
