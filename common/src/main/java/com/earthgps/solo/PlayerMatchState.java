package com.earthgps.solo;

import com.earthgps.config.WorldGeoConfig;
import com.earthgps.geo.MercatorProjection.GpsCoords;
import com.earthgps.net.SoloRoundPayloads.ExpandDir;
import com.earthgps.net.SoloRoundPayloads.ExpandStatus;
import com.earthgps.net.SoloRoundPayloads.RoundResult;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Per-participant runtime state inside a Solo or Multiplayer GeoGuessing session.
 */
final class PlayerMatchState {
    final UUID id;
    String name;
    final int color;
    int team; // 0 = none, 1 = Team A, 2 = Team B

    int remainingPearls;
    double pearlsAnchorX;
    double pearlsAnchorZ;

    GpsCoords guess;
    int bullseyeTier = BullseyeRules.DEFAULT_TIER;
    int bullseyeState; // 0 = pending/normal, 1 = confirmed hit, -1 = confirmed miss
    long lastTpTeammateMs;
    boolean confirmed;
    int confirmElapsedSeconds;
    boolean inspecting;
    boolean readyNext;

    final Set<ExpandDir> unlockedDirs = EnumSet.noneOf(ExpandDir.class);
    double playMinX;
    double playMaxX;
    double playMinZ;
    double playMaxZ;
    boolean hasPlayBounds;
    ExpandStatus expandStatus = ExpandStatus.IDLE;
    ExpandDir expandDir = ExpandDir.NONE;
    int purchasedShopMask;
    int freeShopTokens;

    final List<RoundResult> results = new ArrayList<>();
    int totalPoints;
    int streak;
    boolean streakBroken;
    boolean newRecord;

    PlayerMatchState(UUID id, String name, int color, int startingPearls) {
        this.id = id;
        this.name = name == null ? "" : name;
        this.color = color;
        this.remainingPearls = startingPearls;
    }

    void resetForNewRound(double spawnX, double spawnZ, WorldGeoConfig.BlockBounds baseWorldBounds) {
        resetForNewRound(spawnX, spawnZ, baseWorldBounds, 0);
    }

    void resetForNewRound(double spawnX, double spawnZ, WorldGeoConfig.BlockBounds baseWorldBounds, int startTokens) {
        guess = null;
        bullseyeTier = BullseyeRules.DEFAULT_TIER;
        bullseyeState = 0;
        confirmed = false;
        confirmElapsedSeconds = 0;
        inspecting = false;
        readyNext = false;
        pearlsAnchorX = spawnX;
        pearlsAnchorZ = spawnZ;
        unlockedDirs.clear();
        expandStatus = ExpandStatus.IDLE;
        expandDir = ExpandDir.NONE;
        purchasedShopMask = 0;
        freeShopTokens = Math.max(0, startTokens);
        recomputePlayBounds(baseWorldBounds, Map.of());
    }

    void recomputePlayBounds(WorldGeoConfig.BlockBounds baseWorldBounds, Map<ExpandDir, WorldGeoConfig.BlockBounds> expandedWorldBounds) {
        if (baseWorldBounds == null) {
            hasPlayBounds = false;
            return;
        }
        int minX = baseWorldBounds.minX();
        int maxX = baseWorldBounds.maxX();
        int minZ = baseWorldBounds.minZ();
        int maxZ = baseWorldBounds.maxZ();
        if (expandedWorldBounds != null) {
            for (ExpandDir dir : unlockedDirs) {
                WorldGeoConfig.BlockBounds extra = expandedWorldBounds.get(dir);
                if (extra != null) {
                    minX = Math.min(minX, extra.minX());
                    maxX = Math.max(maxX, extra.maxX());
                    minZ = Math.min(minZ, extra.minZ());
                    maxZ = Math.max(maxZ, extra.maxZ());
                }
            }
        }
        playMinX = minX + 1.0;
        playMaxX = maxX;
        playMinZ = minZ + 1.0;
        playMaxZ = maxZ;
        hasPlayBounds = playMaxX > playMinX + 4.0 && playMaxZ > playMinZ + 4.0;
    }

    boolean isWithinPlayBounds(double x, double z) {
        if (!hasPlayBounds) return true;
        return x >= playMinX + 0.35 && x <= playMaxX - 0.35
                && z >= playMinZ + 0.35 && z <= playMaxZ - 0.35;
    }
}
