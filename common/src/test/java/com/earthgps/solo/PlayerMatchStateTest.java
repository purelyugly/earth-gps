package com.earthgps.solo;

import com.earthgps.config.WorldGeoConfig.BlockBounds;
import com.earthgps.net.SoloRoundPayloads.ExpandDir;
import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlayerMatchStateTest {

    @Test
    void keepsPlayBoundsIndependentPerPlayerOnSmallArenaExpansion() {
        BlockBounds base = new BlockBounds(1000, 1383, 2000, 2383);
        BlockBounds north = new BlockBounds(1000, 1383, 1616, 1999);
        BlockBounds east = new BlockBounds(1384, 1767, 2000, 2383);
        Map<ExpandDir, BlockBounds> generated = new EnumMap<>(ExpandDir.class);
        generated.put(ExpandDir.NORTH, north);
        generated.put(ExpandDir.EAST, east);

        PlayerMatchState alice = new PlayerMatchState(UUID.randomUUID(), "Alice", 0xFFA78BFA, 8);
        PlayerMatchState bob = new PlayerMatchState(UUID.randomUUID(), "Bob", 0xFF4ADE80, 8);
        alice.resetForNewRound(1190.5, 2190.5, base);
        bob.resetForNewRound(1190.5, 2190.5, base);

        // Alice expands NORTH; Bob stays restricted to base
        alice.unlockedDirs.add(ExpandDir.NORTH);
        alice.recomputePlayBounds(base, generated);

        assertTrue(alice.isWithinPlayBounds(1190.0, 1700.0));
        assertFalse(bob.isWithinPlayBounds(1190.0, 1700.0));
        assertFalse(alice.isWithinPlayBounds(1500.0, 2190.0));

        // Bob expands EAST; Alice stays locked out of EAST
        bob.unlockedDirs.add(ExpandDir.EAST);
        bob.recomputePlayBounds(base, generated);

        assertTrue(bob.isWithinPlayBounds(1500.0, 2190.0));
        assertFalse(alice.isWithinPlayBounds(1500.0, 2190.0));
        assertFalse(bob.isWithinPlayBounds(1190.0, 1700.0));
    }
}
