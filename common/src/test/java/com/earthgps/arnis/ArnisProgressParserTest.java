package com.earthgps.arnis;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;

class ArnisProgressParserTest {
    @Test
    void parsesAllNdjsonEventTypes() {
        var phase = assertInstanceOf(ArnisProgressParser.Phase.class,
                ArnisProgressParser.parseLine("{\"v\":1,\"type\":\"phase\",\"name\":\"downloading\",\"progress\":12.5}"));
        assertEquals("downloading", phase.name());
        assertEquals(12.5, phase.progress(), 1e-6);

        var progress = assertInstanceOf(ArnisProgressParser.Progress.class,
                ArnisProgressParser.parseLine("{\"v\":1,\"type\":\"progress\",\"progress\":67.0}"));
        assertEquals(67.0, progress.progress(), 1e-6);

        var done = assertInstanceOf(ArnisProgressParser.Done.class,
                ArnisProgressParser.parseLine("{\"v\":1,\"type\":\"done\",\"chunks\":576,\"wall_s\":14.2}"));
        assertEquals(576L, done.chunks());
        assertEquals(14.2, done.wallSeconds(), 1e-6);

        var err = assertInstanceOf(ArnisProgressParser.Error.class,
                ArnisProgressParser.parseLine("{\"v\":1,\"type\":\"error\",\"kind\":\"io\",\"message\":\"world locked\"}"));
        assertEquals("io", err.kind());
        assertEquals("world locked", err.message());
    }

    @Test
    void ignoresNonJsonAndMalformedLines() {
        assertNull(ArnisProgressParser.parseLine(null));
        assertNull(ArnisProgressParser.parseLine("Plain log output from arnis"));
        assertNull(ArnisProgressParser.parseLine("{\"v\":1, broken json"));
    }
}
