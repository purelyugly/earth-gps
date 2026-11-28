package com.earthgps.arnis;

import com.earthgps.config.WorldGeoConfig;

import java.util.List;

/** Immutable placement shared by the hover preview and the confirmed request. */
public record AreaPreviewModel(
        String token, double x, double z, int offsetX, int offsetZ, int gridOriginX, int gridOriginZ, int tileSize,
        boolean regenerate, List<WorldGeoConfig.BlockBounds> existing
) {
    public static final int MAX_VIEW_SPAN = 16;

    public AreaPreviewModel { existing = List.copyOf(existing); }

    public WorldTileGrid.TileRect area(int span) {
        return WorldTileGrid.areaOnGrid(x - offsetX, z - offsetZ, tileSize, span, gridOriginX, gridOriginZ)
                .offsetBy(offsetX, offsetZ);
    }

    public AreaPreviewModel shifted(int dx, int dz) {
        if (Math.abs(dx) + Math.abs(dz) != 1) throw new IllegalArgumentException("Move one segment at a time");
        return new AreaPreviewModel(token, x + dx * tileSize, z + dz * tileSize,
                offsetX, offsetZ, gridOriginX, gridOriginZ, tileSize, regenerate, existing);
    }

    public AreaPreviewModel at(double nx, double nz) {
        return new AreaPreviewModel(token, nx, nz, offsetX, offsetZ, gridOriginX, gridOriginZ, tileSize, regenerate, existing);
    }

    public AreaPreviewModel withCoverage(List<WorldGeoConfig.BlockBounds> bounds) {
        return new AreaPreviewModel(token, x, z, offsetX, offsetZ, gridOriginX, gridOriginZ, tileSize, regenerate, bounds);
    }

    public WorldTileGrid.TileRect view(int span) {
        return view(span, span);
    }

    public WorldTileGrid.TileRect view(int areaSpan, int viewSpan) {
        var area = area(areaSpan);
        int effectiveSpan = Math.clamp(viewSpan, 1, MAX_VIEW_SPAN);
        int spanWidth = effectiveSpan * tileSize;
        int padding = Math.max(64, spanWidth / 4);
        int totalWidth = spanWidth + padding * 2;
        int halfBefore = (totalWidth - area.width()) / 2;
        int halfAfter = totalWidth - area.width() - halfBefore;
        return new WorldTileGrid.TileRect(
                area.minX() - halfBefore, area.maxX() + halfAfter,
                area.minZ() - halfBefore, area.maxZ() + halfAfter);
    }

    public static boolean validSpan(int span) { return span == 1 || span == 3 || span == 6 || span == 9; }

    public static String sizeKey(int span) {
        return span == 9 ? "huge" : span == 6 ? "large" : span == 3 ? "medium" : "small";
    }
}
