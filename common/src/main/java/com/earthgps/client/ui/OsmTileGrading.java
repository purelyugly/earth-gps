package com.earthgps.client.ui;

import com.mojang.blaze3d.platform.NativeImage;

/**
 * Client-side cartographic color grading for OpenStreetMap raster tiles.
 * Light Atlas keeps crisp natural OSM colors untouched, while Dark Atlas converts
 * tiles into sleek monochrome slate-navy cartography with clear roads, water, and labels.
 */
final class OsmTileGrading {
    private OsmTileGrading() {}

    static void applyInPlace(NativeImage image, boolean dark) {
        if (!dark) return;
        int w = image.getWidth();
        int h = image.getHeight();
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int argb = image.getPixel(x, y);
                int abgr = (argb & 0xFF00FF00) | ((argb & 0xFF) << 16) | ((argb >>> 16) & 0xFF);
                int graded = gradeAbgr(abgr, true);
                if (graded != abgr) {
                    image.setPixelABGR(x, y, graded);
                }
            }
        }
    }

    static int gradeAbgr(int abgr, boolean dark) {
        int a = (abgr >>> 24) & 0xFF;
        if (a == 0 || !dark) return abgr;
        int b = (abgr >>> 16) & 0xFF;
        int g = (abgr >>> 8) & 0xFF;
        int r = abgr & 0xFF;

        double rf = r / 255.0;
        double gf = g / 255.0;
        double bf = b / 255.0;
        double max = Math.max(rf, Math.max(gf, bf));
        double min = Math.min(rf, Math.min(gf, bf));
        double l = (max + min) * 0.5;
        double d = max - min;
        double h = 0.0;
        double s = 0.0;
        if (d > 1e-6) {
            s = l > 0.5 ? d / (2.0 - max - min) : d / (max + min);
            if (max == rf) {
                h = ((gf - bf) / d + (gf < bf ? 6.0 : 0.0)) * 60.0;
            } else if (max == gf) {
                h = ((bf - rf) / d + 2.0) * 60.0;
            } else {
                h = ((rf - gf) / d + 4.0) * 60.0;
            }
        }

        // Deep twilight navy for oceans, rivers, and lakes
        if (h >= 180.0 && h <= 235.0 && s >= 0.14 && l >= 0.45) {
            double depth = Math.clamp(1.0 - l, 0.0, 0.55);
            int wr = Math.clamp((int) Math.round(18 + depth * 18), 0, 255);
            int wg = Math.clamp((int) Math.round(30 + depth * 25), 0, 255);
            int wb = Math.clamp((int) Math.round(46 + depth * 36), 0, 255);
            return (a << 24) | (wb << 16) | (wg << 8) | wr;
        }

        double luma = (0.299 * r + 0.587 * g + 0.114 * b) / 255.0;
        if (luma > 0.96 && s < 0.08) {
            // Crisp dark text halos so inverted labels remain razor-sharp
            return (a << 24) | (0x20 << 16) | (0x1A << 8) | 0x17;
        }

        double v = Math.clamp(0.11 + 0.78 * Math.pow(1.0 - luma, 1.25), 0.0, 1.0);
        double nr = v * 224.0 + 8.0;
        double ng = v * 230.0 + 11.0;
        double nb = v * 242.0 + 17.0;

        if (s > 0.42 && (h < 52.0 || h > 335.0)) {
            nr += 18.0;
            ng += 16.0;
            nb += 14.0;
        }

        int ri = Math.clamp((int) Math.round(nr), 0, 255);
        int gi = Math.clamp((int) Math.round(ng), 0, 255);
        int bi = Math.clamp((int) Math.round(nb), 0, 255);
        return (a << 24) | (bi << 16) | (gi << 8) | ri;
    }
}
