package com.earthgps.geo;

public record MapResultFrame(double centerX, double centerY, double worldPixels, boolean wraps) {
    public static MapResultFrame fit(int width, int height, double answerLat, double answerLon,
                                     boolean guessed, double guessLat, double guessLon) {
        double x = WebMercatorMap.x(answerLon);
        double y = WebMercatorMap.y(answerLat);
        if (!guessed) return new MapResultFrame(x, y, 256 << 8, false);

        double dx = WebMercatorMap.x(guessLon) - x;
        boolean wraps = Math.abs(dx) > 0.5;
        if (wraps) dx -= Math.copySign(1, dx);
        double dy = WebMercatorMap.y(guessLat) - y;
        double innerWidth = width - 2 * Math.min(56, width / 6.0);
        double innerHeight = height - 2 * Math.min(32, height / 5.0);
        double scale = Math.min(innerWidth / Math.abs(dx), innerHeight / Math.abs(dy));
        return new MapResultFrame(x + dx / 2, y + dy / 2, Math.min(256 << 16, scale), wraps);
    }
}
