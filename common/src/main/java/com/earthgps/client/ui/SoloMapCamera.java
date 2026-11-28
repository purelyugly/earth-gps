package com.earthgps.client.ui;

import com.earthgps.geo.MapResultFrame;
import com.mojang.blaze3d.platform.InputConstants;
import com.earthgps.geo.WebMercatorMap;

/**
 * Smoothly interpolated Web Mercator map camera supporting left/right drag panning with inertia,
 * cursor-anchored scroll zooming, double-click zoom, and animated route framing.
 */
final class SoloMapCamera {
    enum UpAction { NONE, CLICK, DOUBLE_CLICK }

    private static final double DRAG_THRESHOLD_PX = 3.5;
    private static final long DOUBLE_CLICK_NS = 320_000_000L;

    private double zoom = 1.0;
    private double targetZoom = 1.0;
    private double panX;
    private double targetPanX;
    private double panY;
    private double targetPanY;
    private double velX;
    private double velY;
    private boolean wraps = true;
    private boolean initialized;

    private double anchorMapU = 0.5;
    private double anchorMapV = 0.5;
    private double anchorRelX = 0.5;
    private double anchorRelY = 0.5;
    private boolean hasZoomAnchor;

    private boolean trackingPress;
    private int pressedButton = -1;
    private double dragDist;
    private long lastClickNs;
    private double lastClickX;
    private double lastClickY;

    void reset() {
        zoom = 1.0;
        targetZoom = 1.0;
        panX = 0.0;
        targetPanX = 0.0;
        panY = 0.0;
        targetPanY = 0.0;
        velX = 0.0;
        velY = 0.0;
        wraps = true;
        initialized = false;
        hasZoomAnchor = false;
        trackingPress = false;
        pressedButton = -1;
    }

    boolean initialized() { return initialized; }
    boolean wraps() { return wraps; }
    double zoom() { return zoom; }
    double worldPixels(int mapW) { return mapW * zoom; }
    double imageLeft(int mapX, int mapW) { return mapX + (mapW - worldPixels(mapW)) / 2.0 + panX; }
    double imageTop(int mapY, int mapW, int mapH) { return mapY + (mapH - worldPixels(mapW)) / 2.0 + panY; }
    double viewCenterX(int mapW) { return 0.5 - panX / Math.max(1.0, worldPixels(mapW)); }

    void frameWorld(int mapW, int mapH, double maxLatSpread) {
        double minZ = Math.min(1.0, (double) mapH / Math.max(1, mapW));
        double fit = (mapH - 24.0) / (Math.max(1, mapW) * Math.max(0.25, 2.0 * maxLatSpread));
        zoom = targetZoom = Math.clamp(fit, minZ, 1.0);
        panX = targetPanX = 0.0;
        panY = targetPanY = 0.0;
        velX = 0.0;
        velY = 0.0;
        wraps = true;
        initialized = true;
        hasZoomAnchor = false;
    }

    void flyTo(MapResultFrame frame, int mapW, int mapH, boolean instant) {
        wraps = true;
        double minZ = minZoom(mapW, mapH, false);
        double maxZ = maxZoom(mapW);
        double endZoom = Math.clamp(frame.worldPixels() / Math.max(1, mapW), minZ, maxZ);
        double endWorld = mapW * endZoom;
        double endPanX = (0.5 - frame.centerX()) * endWorld;
        double endPanY = (0.5 - frame.centerY()) * endWorld;

        targetZoom = endZoom;
        targetPanX = endPanX;
        targetPanY = endPanY;
        velX = 0.0;
        velY = 0.0;
        hasZoomAnchor = false;

        if (instant) {
            zoom = targetZoom;
            panX = targetPanX;
            panY = targetPanY;
        } else if (!initialized) {
            zoom = Math.max(minZ, endZoom * 0.72);
            double startWorld = mapW * zoom;
            panX = (0.5 - frame.centerX()) * startWorld;
            panY = (0.5 - frame.centerY()) * startWorld;
        }
        clampTargets(mapW, mapH);
        clampCurrent(mapW, mapH);
        initialized = true;
    }

    void focusPoint(double lat, double lon, int mapW, int mapH, double minTargetZoom) {
        wraps = true;
        double minZ = minZoom(mapW, mapH, true);
        double maxZ = maxZoom(mapW);
        targetZoom = Math.clamp(Math.max(targetZoom, minTargetZoom), minZ, maxZ);
        double tw = mapW * targetZoom;
        targetPanX = (0.5 - WebMercatorMap.x(lon)) * tw;
        targetPanY = (0.5 - WebMercatorMap.y(lat)) * tw;
        velX = 0.0;
        velY = 0.0;
        hasZoomAnchor = false;
        clampTargets(mapW, mapH);
    }

    void onMouseDown(int button) {
        if (button == InputConstants.MOUSE_BUTTON_LEFT || button == InputConstants.MOUSE_BUTTON_RIGHT) {
            trackingPress = true;
            pressedButton = button;
            dragDist = 0.0;
            velX = 0.0;
            velY = 0.0;
            hasZoomAnchor = false;
        }
    }

    boolean isDraggingGesture() {
        return trackingPress && (pressedButton == InputConstants.MOUSE_BUTTON_RIGHT || dragDist >= DRAG_THRESHOLD_PX);
    }

    boolean onMouseDrag(int button, double dx, double dy, int mapW, int mapH) {
        if (!trackingPress || button != pressedButton) return false;
        dragDist += Math.hypot(dx, dy);
        if (pressedButton == InputConstants.MOUSE_BUTTON_LEFT && dragDist < DRAG_THRESHOLD_PX) {
            return false;
        }
        hasZoomAnchor = false;
        panX += dx;
        panY += dy;
        targetPanX = panX;
        targetPanY = panY;
        velX = dx * 24.0;
        velY = dy * 24.0;
        clampTargets(mapW, mapH);
        clampCurrent(mapW, mapH);
        return true;
    }

    UpAction onMouseUp(double x, double y, int button, boolean insideMap, long nowNs) {
        boolean wasTracking = trackingPress && button == pressedButton;
        double moved = dragDist;
        trackingPress = false;
        pressedButton = -1;
        if (!wasTracking || button != InputConstants.MOUSE_BUTTON_LEFT || !insideMap || moved >= DRAG_THRESHOLD_PX) {
            return UpAction.NONE;
        }
        if (nowNs - lastClickNs <= DOUBLE_CLICK_NS && Math.hypot(x - lastClickX, y - lastClickY) <= 6.0) {
            lastClickNs = 0L;
            return UpAction.DOUBLE_CLICK;
        }
        lastClickNs = nowNs;
        lastClickX = x;
        lastClickY = y;
        return UpAction.CLICK;
    }

    void zoomStep(double factor, double anchorX, double anchorY, int mapX, int mapY,
                  int mapW, int mapH, boolean exploring) {
        double curW = worldPixels(mapW);
        double curLeft = imageLeft(mapX, mapW);
        double curTop = imageTop(mapY, mapW, mapH);
        double u = (anchorX - curLeft) / Math.max(1.0, curW);
        double v = (anchorY - curTop) / Math.max(1.0, curW);

        double minZ = minZoom(mapW, mapH, exploring);
        double maxZ = maxZoom(mapW);
        targetZoom = Math.clamp(targetZoom * factor, minZ, maxZ);

        double nextW = mapW * targetZoom;
        double relX = anchorX - mapX;
        double relY = anchorY - mapY;
        targetPanX = relX - u * nextW - (mapW - nextW) / 2.0;
        targetPanY = relY - v * nextW - (mapH - nextW) / 2.0;

        anchorMapU = u;
        anchorMapV = v;
        anchorRelX = relX;
        anchorRelY = relY;
        hasZoomAnchor = true;
        velX = 0.0;
        velY = 0.0;
        clampTargets(mapW, mapH);
    }

    void update(float dt, int mapW, int mapH, boolean exploring) {
        if (!initialized) {
            double minZ = minZoom(mapW, mapH, exploring);
            zoom = Math.max(zoom, minZ);
            targetZoom = Math.max(targetZoom, minZ);
            clampTargets(mapW, mapH);
            clampCurrent(mapW, mapH);
            initialized = true;
        }

        if (!trackingPress && (Math.abs(velX) > 0.5 || Math.abs(velY) > 0.5)) {
            targetPanX += velX * dt;
            targetPanY += velY * dt;
            float decay = (float) Math.exp(-8.5f * dt);
            velX *= decay;
            velY *= decay;
            clampTargets(mapW, mapH);
        } else if (!trackingPress) {
            velX = 0.0;
            velY = 0.0;
        }

        float speed = 15.0f;
        double factor = 1.0 - Math.exp(-speed * dt);
        zoom += (targetZoom - zoom) * factor;
        if (Math.abs(targetZoom - zoom) < 1e-4) {
            zoom = targetZoom;
        }

        if (hasZoomAnchor) {
            double curW = worldPixels(mapW);
            panX = anchorRelX - anchorMapU * curW - (mapW - curW) / 2.0;
            panY = anchorRelY - anchorMapV * curW - (mapH - curW) / 2.0;
            if (Math.abs(targetZoom - zoom) < 1e-4) {
                hasZoomAnchor = false;
                targetPanX = panX;
                targetPanY = panY;
                clampTargets(mapW, mapH);
            }
        } else {
            double dx = targetPanX - panX;
            if (wraps && Math.abs(dx) > worldPixels(mapW) * 0.5) {
                dx -= Math.copySign(worldPixels(mapW), dx);
            }
            panX += dx * factor;
            panY += (targetPanY - panY) * factor;
            if (Math.abs(targetPanX - panX) < 0.05) panX = targetPanX;
            if (Math.abs(targetPanY - panY) < 0.05) panY = targetPanY;
        }
        clampCurrent(mapW, mapH);
    }

    int mapX(double lon, int mapX, int mapW) {
        double u = WebMercatorMap.x(lon);
        if (wraps) u += Math.rint(viewCenterX(mapW) - u);
        return (int) Math.round(imageLeft(mapX, mapW) + u * worldPixels(mapW));
    }

    int mapY(double lat, int mapY, int mapW, int mapH) {
        return (int) Math.round(imageTop(mapY, mapW, mapH) + WebMercatorMap.y(lat) * worldPixels(mapW));
    }

    double[] screenToLatLon(double sx, double sy, int mapX, int mapY, int mapW, int mapH) {
        double w = worldPixels(mapW);
        double u = (sx - imageLeft(mapX, mapW)) / w;
        double v = (sy - imageTop(mapY, mapW, mapH)) / w;
        if (wraps) u = u - Math.floor(u);
        if (u < 0.0 || u > 1.0 || v < 0.0 || v > 1.0) return null;
        return new double[]{WebMercatorMap.latitude(v), WebMercatorMap.longitude(u)};
    }

    double metersPerPixel(int mapW, int mapH) {
        double vCenter = Math.clamp(0.5 - panY / Math.max(1.0, worldPixels(mapW)), 0.05, 0.95);
        double centerLat = WebMercatorMap.latitude(vCenter);
        double cosLat = Math.max(0.15, Math.cos(Math.toRadians(centerLat)));
        double zoomScale = Math.max(1.0, worldPixels(mapW) / 256.0);
        return (156543.03392 * cosLat) / zoomScale;
    }

    private double minZoom(int mapW, int mapH, boolean exploring) {
        return exploring ? 1.0 : Math.min(1.0, (double) mapH / Math.max(1, mapW));
    }

    private double maxZoom(int mapW) {
        return (256.0 * (1 << OsmMapTiles.MAX_ZOOM)) / Math.max(1, mapW);
    }

    private void clampTargets(int mapW, int mapH) {
        double tw = mapW * targetZoom;
        double maxX = Math.max(0.0, (tw - mapW) / 2.0);
        double maxY = Math.max(0.0, (tw - mapH) / 2.0);
        if (wraps) targetPanX = Math.IEEEremainder(targetPanX, Math.max(1.0, tw));
        else targetPanX = Math.clamp(targetPanX, -maxX, maxX);
        targetPanY = Math.clamp(targetPanY, -maxY, maxY);
    }

    private void clampCurrent(int mapW, int mapH) {
        double cw = worldPixels(mapW);
        double maxX = Math.max(0.0, (cw - mapW) / 2.0);
        double maxY = Math.max(0.0, (cw - mapH) / 2.0);
        if (wraps) panX = Math.IEEEremainder(panX, Math.max(1.0, cw));
        else panX = Math.clamp(panX, -maxX, maxX);
        panY = Math.clamp(panY, -maxY, maxY);
    }
}
