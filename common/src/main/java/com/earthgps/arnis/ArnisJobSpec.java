package com.earthgps.arnis;

import com.earthgps.config.GeoZone;
import com.earthgps.config.WorldGeoConfig;
import com.earthgps.config.ZoneManifestStore;
import com.earthgps.geo.MercatorProjection;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.UUID;

record ArnisJobSpec(
        UUID requesterId,
        String requesterName,
        String lang,
        String description,
        GeoZone existingZone,
        int targetZoneId,
        String newZoneName,
        int offsetX,
        int offsetZ,
        WorldTileGrid.GeoBBox bbox,
        int timeoutSeconds,
        Double tpLat,
        Double tpLon,
        String tpLabel,
        boolean regenerate,
        WorldTileGrid.TileRect localRect,
        String barLabel,
        boolean fallbackToHost,
        Integer mapIdOverride,
        ArnisGenSettings settingsOverride
) {
    String displayLabel() {
        return (barLabel != null && !barLabel.isBlank()) ? barLabel : requesterName;
    }

    ArnisJobSpec withCoopOptions(String customBarLabel, boolean allowHostFallback) {
        return new ArnisJobSpec(
                requesterId, requesterName, lang, description, existingZone, targetZoneId, newZoneName,
                offsetX, offsetZ, bbox, timeoutSeconds, tpLat, tpLon, tpLabel, regenerate,
                localRect, customBarLabel, allowHostFallback, mapIdOverride, settingsOverride
        );
    }

    ArnisJobSpec withMapIdOverride(Integer customMapId) {
        return new ArnisJobSpec(
                requesterId, requesterName, lang, description, existingZone, targetZoneId, newZoneName,
                offsetX, offsetZ, bbox, timeoutSeconds, tpLat, tpLon, tpLabel, regenerate,
                localRect, barLabel, fallbackToHost, customMapId, settingsOverride
        );
    }

    ArnisJobQueue.RectRequest toFallbackRequest(String hostBarLabel) {
        if (localRect == null) return null;
        return new ArnisJobQueue.RectRequest(
                requesterId, requesterName, lang, targetZoneId, localRect, regenerate, description, hostBarLabel
        );
    }

    java.util.List<WorldGeoConfig.BlockBounds> protectedBounds(WorldGeoConfig.WorldInfo info) {
        if (regenerate || info == null) return java.util.List.of();
        return info.zones().stream().filter(zone -> zone.id() == targetZoneId)
                .findFirst().map(GeoZone::localBounds).orElse(java.util.List.of());
    }

    static ArnisJobSpec fromRequest(
            ArnisJobQueue.Request request,
            WorldGeoConfig worldConfig,
            WorldGeoConfig.WorldInfo info,
            Path worldDir,
            HostGenConfig hostConfig
    ) {
        if (request instanceof ArnisJobQueue.AreaRequest area) {
            if (info == null) return null;
            return planArea(area, info, worldDir, hostConfig);
        }
        if (request instanceof ArnisJobQueue.RectRequest rect) {
            if (info == null) return null;
            return planRect(rect, info, worldDir, hostConfig);
        }
        if (request instanceof ArnisJobQueue.TpGenRequest tp) {
            return planGenerateAndTeleport(tp, worldConfig, info, worldDir, hostConfig);
        }
        return null;
    }

    private static ArnisJobSpec planArea(
            ArnisJobQueue.AreaRequest req,
            WorldGeoConfig.WorldInfo info,
            Path worldDir,
            HostGenConfig hostConfig
    ) {
        GeoZone zone = info.zoneForBlock(req.x(), req.z());
        int tileSize = hostConfig.defaultTileSize();
        double localX = req.x() - zone.offsetX();
        double localZ = req.z() - zone.offsetZ();

        WorldTileGrid.TileRect rect = WorldTileGrid.areaOnGrid(
                localX, localZ, tileSize, req.gridSpan(), zone.gridOriginX(tileSize), zone.gridOriginZ(tileSize));
        return buildZoneRectSpec(req.requesterId(), req.requesterName(), req.lang(), zone, rect,
                req.forceRegenerate(), null, false, worldDir, hostConfig);
    }

    private static ArnisJobSpec planRect(
            ArnisJobQueue.RectRequest req,
            WorldGeoConfig.WorldInfo info,
            Path worldDir,
            HostGenConfig hostConfig
    ) {
        GeoZone zone = info.zones().stream().filter(z -> z.id() == req.zoneId()).findFirst().orElse(null);
        if (zone == null) return null;
        return buildZoneRectSpec(req.requesterId(), req.requesterName(), req.lang(), zone, req.localRect(),
                req.forceRegenerate(), req.barLabel(), false, worldDir, hostConfig);
    }

    static ArnisJobSpec buildZoneRectSpec(
            UUID requesterId,
            String requesterName,
            String lang,
            GeoZone zone,
            WorldTileGrid.TileRect rect,
            boolean forceRegenerate,
            String barLabel,
            boolean fallbackToHost,
            Path worldDir,
            HostGenConfig hostConfig
    ) {
        if (!forceRegenerate && zone.hasBounds()
                && zone.isLocalRectCovered(rect.minX(), rect.maxX(), rect.minZ(), rect.maxZ())) {
            return null;
        }
        int tileSize = hostConfig.defaultTileSize();
        WorldTileGrid.GeoBBox bbox = WorldTileGrid.toGeoBBox(rect, zone.projection());
        int timeout = timeoutForRect(hostConfig.timeoutSeconds(), rect, tileSize);
        String desc = rect.width() + "x" + rect.depth();
        GeoZone extendZone = Files.isRegularFile(ZoneManifestStore.manifestPathForZone(worldDir, zone.id())) ? zone : null;

        return new ArnisJobSpec(
                requesterId, requesterName, lang, desc, extendZone, zone.id(), zone.name(),
                zone.offsetX(), zone.offsetZ(), bbox, timeout, null, null, null, forceRegenerate,
                rect, barLabel, fallbackToHost, null, null);
    }

    private static ArnisJobSpec planGenerateAndTeleport(
            ArnisJobQueue.TpGenRequest req,
            WorldGeoConfig worldConfig,
            WorldGeoConfig.WorldInfo info,
            Path worldDir,
            HostGenConfig hostConfig
    ) {
        int tileSize = hostConfig.defaultTileSize();
        int span = Math.clamp(req.gridSpan() > 0 ? req.gridSpan() : 1, 1, 9);
        int areaSize = tileSize * span;
        String cleanLabel = (req.label() != null && !req.label().isBlank())
                ? req.label().trim()
                : String.format(Locale.US, "%.4f, %.4f", req.lat(), req.lon());

        GeoZone extendZone = null;
        int targetZoneId;
        int offsetX;
        int offsetZ = 0;
        WorldTileGrid.GeoBBox bbox;

        if (info == null) {
            targetZoneId = worldConfig.allocateNextZoneId(null);
            offsetX = targetZoneId * GeoZone.ZONE_STRIDE_BLOCKS;
            bbox = WorldTileGrid.bboxAroundPoint(req.lat(), req.lon(), areaSize);
        } else {
            GeoZone matched = info.zoneForGps(req.lat(), req.lon());
            if (matched != null && Files.isRegularFile(ZoneManifestStore.manifestPathForZone(worldDir, matched.id()))) {
                extendZone = matched;
                targetZoneId = matched.id();
                offsetX = matched.offsetX();
                offsetZ = matched.offsetZ();
                MercatorProjection.BlockPos2D local = matched.toLocalBlock(req.lat(), req.lon());
                WorldTileGrid.TileRect area = WorldTileGrid.areaOnGrid(
                        local.x(), local.z(), tileSize, span, matched.gridOriginX(tileSize), matched.gridOriginZ(tileSize));
                bbox = WorldTileGrid.toGeoBBox(area, matched.projection());
            } else {
                targetZoneId = worldConfig.allocateNextZoneId(info);
                offsetX = targetZoneId * GeoZone.ZONE_STRIDE_BLOCKS;
                bbox = WorldTileGrid.bboxAroundPoint(req.lat(), req.lon(), areaSize);
            }
        }

        int timeout = span >= 6 ? Math.max(hostConfig.timeoutSeconds() * 6, 1800)
                : span >= 3 ? Math.max(hostConfig.timeoutSeconds() * 3, 600)
                : hostConfig.timeoutSeconds();
        String desc = cleanLabel + " (" + areaSize + "x" + areaSize + ")";
        return new ArnisJobSpec(
                req.requesterId(), req.requesterName(), req.lang(), desc, extendZone, targetZoneId, cleanLabel,
                offsetX, offsetZ, bbox, timeout, req.lat(), req.lon(), cleanLabel, false,
                null, null, false, null, null);
    }

    private static int timeoutForRect(int baseSeconds, WorldTileGrid.TileRect rect, int tileSize) {
        int tiles = Math.max(1, (int) Math.ceil(((double) rect.width() * rect.depth()) / ((double) tileSize * tileSize)));
        if (tiles >= 36) return Math.max(baseSeconds * 6, 1800);
        if (tiles >= 9) return Math.max(baseSeconds * 3, 600);
        if (tiles >= 4) return Math.max(baseSeconds * 2, 360);
        return baseSeconds;
    }
}
