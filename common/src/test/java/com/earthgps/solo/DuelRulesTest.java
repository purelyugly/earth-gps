package com.earthgps.solo;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DuelRulesTest {

    @Test
    void escalatesMultiplierRapidlyFromRound4In1v1AndRound3InTeams() {
        assertEquals(1.0, DuelRules.multiplierForRound(1, false), 0.001);
        assertEquals(1.0, DuelRules.multiplierForRound(3, false), 0.001);
        assertEquals(1.5, DuelRules.multiplierForRound(4, false), 0.001);
        assertEquals(2.0, DuelRules.multiplierForRound(5, false), 0.001);
        assertEquals(2.5, DuelRules.multiplierForRound(6, false), 0.001);
        assertEquals(3.0, DuelRules.multiplierForRound(7, false), 0.001);
        assertEquals(4.0, DuelRules.multiplierForRound(8, false), 0.001);
        assertEquals(5.0, DuelRules.multiplierForRound(9, false), 0.001);

        assertEquals(1.0, DuelRules.multiplierForRound(2, true), 0.001);
        assertEquals(1.5, DuelRules.multiplierForRound(3, true), 0.001);
        assertEquals(2.0, DuelRules.multiplierForRound(4, true), 0.001);
    }

    @Test
    void appliesScoreDiffWinnerBonusDistanceEdgeAndKnockout() {
        // R1 (1.0x): 1300 score diff + 250 winner bonus = 1550 dmg
        var r1 = DuelRules.resolveRound(4500, 3200, 6000, 6000, 1, false);
        assertEquals(0, r1.damageToA());
        assertEquals(1550, r1.damageToB());
        assertEquals(6000, r1.newHpA());
        assertEquals(4450, r1.newHpB());
        assertEquals(0, r1.winningTeam());

        // R4 (1.5x): 2000 diff + 250 bonus = 2250 * 1.5 = 3375 dmg
        var r4 = DuelRules.resolveRound(2000, 4000, 6000, 4450, 4, false);
        assertEquals(3375, r4.damageToA());
        assertEquals(0, r4.damageToB());
        assertEquals(2625, r4.newHpA());
        assertEquals(0, r4.winningTeam());

        // Blind round tie-break by distance (0 pts vs 0 pts, 500km closer at R5 2.0x -> 250 * 2.0 = 500 dmg)
        var blind = DuelRules.resolveRound(0, 0, 8_000_000.0, 11_000_000.0, 2625, 4450, 5, false);
        assertEquals(0, blind.damageToA());
        assertEquals(500, blind.damageToB());
        assertEquals(3950, blind.newHpB());

        // Knockout on R6 (2.5x): 1500 diff + 250 bonus = 1750 * 2.5 = 4375 -> KO
        var r6 = DuelRules.resolveRound(4000, 2500, 2625, 3950, 6, false);
        assertEquals(4375, r6.damageToB());
        assertEquals(0, r6.newHpB());
        assertEquals(1, r6.winningTeam());

        // Exact tie with no distance edge deals 0 damage
        var tie = DuelRules.resolveRound(3500, 3500, 3000, 3000, 5, false);
        assertEquals(0, tie.damageToA());
        assertEquals(0, tie.damageToB());
        assertEquals(0, tie.winningTeam());
    }
}
