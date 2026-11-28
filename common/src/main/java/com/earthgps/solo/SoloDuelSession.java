package com.earthgps.solo;

import com.earthgps.net.MpPayloads.DuelState;
import com.earthgps.net.SoloRoundPayloads.RoundResult;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Encapsulates per-match Duels HP, damage, multiplier, side metadata, and round resolution.
 */
final class SoloDuelSession {
    record TeamResolution(UUID bestTeamAId, UUID bestTeamBId, boolean matchWon) {}

    private int startHp;
    private int hpA;
    private int hpB;
    private int prevHpA;
    private int prevHpB;
    private int lastDmgA;
    private int lastDmgB;
    private double lastMultiplier = 1.0;
    private int winningTeam;
    private String labelA = "";
    private String labelB = "";
    private UUID primaryIdA;
    private UUID primaryIdB;

    void clear() {
        startHp = 0;
        hpA = hpB = prevHpA = prevHpB = 0;
        lastDmgA = lastDmgB = 0;
        lastMultiplier = 1.0;
        winningTeam = 0;
        labelA = labelB = "";
        primaryIdA = primaryIdB = null;
    }

    void start(Collection<PlayerMatchState> participants, int configuredStartHp) {
        long countA = participants.stream().filter(p -> p.team == 1).count();
        long countB = participants.stream().filter(p -> p.team == 2).count();
        if (countA == 0 || countB == 0) {
            int i = 0;
            for (PlayerMatchState ps : participants) {
                ps.team = (i % 2 == 0) ? 1 : 2;
                i++;
            }
        }
        startHp = DuelRules.clampStartHp(configuredStartHp);
        hpA = prevHpA = startHp;
        hpB = prevHpB = startHp;
        lastDmgA = lastDmgB = 0;
        lastMultiplier = 1.0;
        winningTeam = 0;
        List<PlayerMatchState> sideA = participants.stream().filter(p -> p.team == 1).toList();
        List<PlayerMatchState> sideB = participants.stream().filter(p -> p.team == 2).toList();
        labelA = sideA.size() == 1 ? sideA.getFirst().name : "";
        labelB = sideB.size() == 1 ? sideB.getFirst().name : "";
        primaryIdA = sideA.isEmpty() ? null : sideA.getFirst().id;
        primaryIdB = sideB.isEmpty() ? null : sideB.getFirst().id;
    }

    TeamResolution resolveRound(Collection<PlayerMatchState> participants,
                                Map<UUID, RoundResult> perPlayer,
                                int completedRounds,
                                boolean teamDuel) {
        UUID bestA = null;
        int scoreA = -1;
        double distA = Double.POSITIVE_INFINITY;
        UUID bestB = null;
        int scoreB = -1;
        double distB = Double.POSITIVE_INFINITY;

        for (PlayerMatchState ps : participants) {
            RoundResult res = perPlayer.get(ps.id);
            if (res == null) continue;
            double dist = res.hasGuess() ? res.meters() : 20_000_000.0;
            if (ps.team == 1 && (res.points() > scoreA || (res.points() == scoreA && dist < distA))) {
                scoreA = res.points();
                distA = dist;
                bestA = ps.id;
            } else if (ps.team == 2 && (res.points() > scoreB || (res.points() == scoreB && dist < distB))) {
                scoreB = res.points();
                distB = dist;
                bestB = ps.id;
            }
        }

        DuelRules.RoundOutcome outcome = DuelRules.resolveRound(
                Math.max(0, scoreA),
                Math.max(0, scoreB),
                Double.isFinite(distA) ? distA : 20_000_000.0,
                Double.isFinite(distB) ? distB : 20_000_000.0,
                hpA, hpB, completedRounds, teamDuel);

        prevHpA = hpA;
        prevHpB = hpB;
        hpA = outcome.newHpA();
        hpB = outcome.newHpB();
        lastDmgA = outcome.damageToA();
        lastDmgB = outcome.damageToB();
        lastMultiplier = outcome.multiplier();
        winningTeam = outcome.winningTeam();
        return new TeamResolution(bestA, bestB, winningTeam != 0);
    }

    boolean hasWinner() {
        return winningTeam != 0;
    }

    int winningTeam() {
        return winningTeam;
    }

    DuelState toState(int selfTeam, boolean useNextMultiplier, int nextRoundNum, boolean teamDuel,
                      boolean lockedA, boolean lockedB) {
        double mult = useNextMultiplier
                ? DuelRules.multiplierForRound(nextRoundNum, teamDuel)
                : lastMultiplier;
        return new DuelState(
                true, startHp,
                hpA, hpB,
                prevHpA, prevHpB,
                lastDmgA, lastDmgB,
                mult, selfTeam, winningTeam,
                lockedA, lockedB,
                labelA, labelB,
                primaryIdA, primaryIdB);
    }
}
