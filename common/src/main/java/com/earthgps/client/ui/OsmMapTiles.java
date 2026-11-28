package com.earthgps.client.ui;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

/**
 * Hybrid world map tile layer:
 * - Overview zoom (worldSize < 2048 px, i.e., world & continent scale): renders the bundled
 *   high-resolution Natural Earth cartographic basemap in 0 ms with zero network requests,
 *   paired with crisp live vector labels & capitals from {@link WorldMapLabels}.
 * - Detailed zoom (worldSize >= 2048 px, zoom 4..18): seamlessly streams live OpenStreetMap
 *   raster tiles where OSM renders country borders, highways, cities, and street detail.
 */
final class OsmMapTiles {
    static final int MAX_ZOOM = 18;
    static final int MIN_OSM_ZOOM = 4;
    static final double OVERVIEW_SWITCH_WORLD_PX = 2048.0;

    private static final int TILE_SIZE = 256;
    private static final int FALLBACK_SIZE = 2048;

    private OsmMapTiles() {}

    /**
     * Renders the basemap or OSM tiles and returns true when the local overview basemap is visible
     * (indicating {@link WorldMapLabels} should draw crisp vector country/capital labels on top).
     */
    static boolean draw(GuiGraphicsExtractor g, int x, int y, int w, int h, double left, double top,
                        double worldSize, boolean wraps) {
        boolean dark = ClientUiConfig.darkMap();
        OsmTileCache.syncTheme(dark);
        int tint = UiAnim.scaleAlpha(0xFFFFFFFF, UiTheme.renderOpacity());

        // Instant 0ms local overview basemap for world & continent scales (zoom 0..3)
        if (worldSize < OVERVIEW_SWITCH_WORLD_PX) {
            drawOverviewWorld(g, OsmTileCache.fallbackWorldTexture(dark), x, y, w, h, left, top, worldSize, wraps, tint);
            return true;
        }

        int zoom = Math.clamp((int) Math.floor(Math.log(Math.max(1.0, worldSize) / 160.0) / Math.log(2)),
                MIN_OSM_ZOOM, MAX_ZOOM);
        int tiles = 1 << zoom;
        double size = worldSize / tiles;
        int firstX = (int) Math.floor((x - left) / size);
        int firstY = Math.max(0, (int) Math.floor((y - top) / size));
        int lastX = (int) Math.ceil((x + w - left) / size);
        if (!wraps) {
            firstX = Math.max(0, firstX);
            lastX = Math.min(tiles, lastX);
        }
        int lastY = Math.min(tiles, (int) Math.ceil((y + h - top) / size));
        boolean usedWorldFallback = false;
        Identifier worldFallback = null;

        for (int row = firstY; row < lastY; row++) {
            int y0 = (int) Math.round(top + row * size);
            int y1 = (int) Math.round(top + (row + 1) * size);
            for (int col = firstX; col < lastX; col++) {
                int x0 = (int) Math.round(left + col * size);
                int x1 = (int) Math.round(left + (col + 1) * size);
                int tileX = Math.floorMod(col, tiles);
                Identifier texture = OsmTileCache.texture(new OsmTileCache.Tile(zoom, tileX, row));
                if (texture != null) {
                    g.blit(RenderPipelines.GUI_TEXTURED, texture, x0, y0, 0.0f, 0.0f,
                            x1 - x0, y1 - y0, TILE_SIZE, TILE_SIZE, TILE_SIZE, TILE_SIZE, tint);
                    continue;
                }
                if (drawParentTile(g, zoom, tileX, row, x0, y0, x1 - x0, y1 - y0, tint)) {
                    continue;
                }
                usedWorldFallback = true;
                if (worldFallback == null) {
                    worldFallback = OsmTileCache.fallbackWorldTexture(dark);
                }
                drawFallback(g, worldFallback, x0, y0, x1, y1,
                        left + Math.floorDiv(col, tiles) * worldSize, top, worldSize, tint);
            }
        }
        return usedWorldFallback;
    }

    private static void drawOverviewWorld(GuiGraphicsExtractor g, Identifier tex, int x, int y, int w, int h,
                                          double left, double top, double worldSize, boolean wraps, int tint) {
        int firstCopy = wraps ? (int) Math.floor((x - left) / worldSize) : 0;
        int lastCopy = wraps ? (int) Math.ceil((x + w - left) / worldSize) : 1;
        int y0 = Math.max(y, (int) Math.round(top));
        int y1 = Math.min(y + h, (int) Math.round(top + worldSize));
        if (y1 <= y0) return;

        for (int copy = firstCopy; copy < lastCopy; copy++) {
            double copyLeft = left + copy * worldSize;
            int x0 = Math.max(x, (int) Math.round(copyLeft));
            int x1 = Math.min(x + w, (int) Math.round(copyLeft + worldSize));
            if (x1 <= x0) continue;
            drawFallback(g, tex, x0, y0, x1, y1, copyLeft, top, worldSize, tint);
        }
    }

    private static boolean drawParentTile(GuiGraphicsExtractor g, int zoom, int tileX, int row,
                                          int x0, int y0, int drawW, int drawH, int tint) {
        if (drawW <= 0 || drawH <= 0) return false;
        for (int shift = 1; shift <= 5 && zoom - shift >= MIN_OSM_ZOOM; shift++) {
            int subSpan = TILE_SIZE >> shift;
            if (subSpan < 1) break;
            var parent = new OsmTileCache.Tile(zoom - shift, tileX >> shift, row >> shift);
            Identifier pTex = OsmTileCache.cachedTexture(parent);
            if (pTex == null) continue;
            int mask = (1 << shift) - 1;
            int u = (tileX & mask) * subSpan;
            int v = (row & mask) * subSpan;
            g.blit(RenderPipelines.GUI_TEXTURED, pTex, x0, y0, u, v,
                    drawW, drawH, subSpan, subSpan, TILE_SIZE, TILE_SIZE, tint);
            return true;
        }
        return false;
    }

    private static void drawFallback(GuiGraphicsExtractor g, Identifier tex, int x0, int y0, int x1, int y1,
                                     double left, double top, double worldSize, int tint) {
        float u = (float) ((x0 - left) * FALLBACK_SIZE / worldSize);
        float v = (float) ((y0 - top) * FALLBACK_SIZE / worldSize);
        int w = Math.max(1, (int) Math.round((x1 - x0) * FALLBACK_SIZE / worldSize));
        int h = Math.max(1, (int) Math.round((y1 - y0) * FALLBACK_SIZE / worldSize));
        g.blit(RenderPipelines.GUI_TEXTURED, tex, x0, y0, u, v,
                x1 - x0, y1 - y0, w, h, FALLBACK_SIZE, FALLBACK_SIZE, tint);
    }
}
