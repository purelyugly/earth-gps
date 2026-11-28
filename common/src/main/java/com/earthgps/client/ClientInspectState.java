package com.earthgps.client;

import com.earthgps.net.InspectResultPayload;

public final class ClientInspectState {
    private static int nextRequestId = 1;
    private static int activeRequestId = 0;
    private static boolean visible = false;
    private static boolean loading = false;
    private static boolean hasBlockTarget = false;
    private static int targetX = 0;
    private static int targetY = 0;
    private static int targetZ = 0;
    private static InspectResultPayload result = null;
    private static boolean bookmarked = false;
    private static boolean routeStarted = false;
    private static float scrollPx = 0.0f;

    private ClientInspectState() {}

    public static synchronized int beginRequest(int bx, int by, int bz, boolean isSelf) {
        int id = nextRequestId++;
        activeRequestId = id;
        visible = true;
        loading = true;
        hasBlockTarget = !isSelf;
        targetX = bx;
        targetY = by;
        targetZ = bz;
        result = null;
        bookmarked = false;
        routeStarted = false;
        scrollPx = 0.0f;
        return id;
    }

    public static synchronized void receive(InspectResultPayload payload) {
        if (!visible || payload.requestId() != activeRequestId) return;
        loading = false;
        result = payload;
        scrollPx = 0.0f;
    }

    public static synchronized void close() {
        visible = false;
        loading = false;
        hasBlockTarget = false;
        activeRequestId++;
    }

    public static synchronized void reset() {
        close();
        result = null;
        bookmarked = false;
        routeStarted = false;
        scrollPx = 0.0f;
    }

    public static synchronized boolean isVisible() { return visible; }
    public static synchronized boolean isLoading() { return loading; }
    public static synchronized boolean hasBlockTarget() { return visible && hasBlockTarget; }
    public static synchronized int targetX() { return targetX; }
    public static synchronized int targetY() { return targetY; }
    public static synchronized int targetZ() { return targetZ; }
    public static synchronized InspectResultPayload result() { return result; }
    public static synchronized boolean isBookmarked() { return bookmarked; }
    public static synchronized boolean isRouteStarted() { return routeStarted; }
    public static synchronized float scrollPx() { return scrollPx; }

    public static synchronized void markBookmarked() { bookmarked = true; }
    public static synchronized void markRouteStarted() { routeStarted = true; }

    public static synchronized void setScrollPx(float value) {
        scrollPx = Math.max(0.0f, value);
    }
}
