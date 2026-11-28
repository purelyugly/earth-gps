package com.earthgps.client;

import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

public final class ClientRulerState {
    public static final int MAX_POINTS = 64;
    private static final long DOUBLE_TAP_LOCK_NS = 450_000_000L;

    public enum Mode { IDLE, AIMING, LOCKED }

    private static Mode mode = Mode.IDLE;
    private static final List<Vec3> placed = new ArrayList<>();
    private static Vec3 livePoint = null;
    private static long lastPlaceNs = 0L;

    private ClientRulerState() {}

    public static synchronized Mode mode() { return mode; }

    public static synchronized boolean isActive() { return mode != Mode.IDLE && !placed.isEmpty(); }

    public static synchronized int placedCount() { return placed.size(); }

    public static synchronized List<Vec3> placedPoints() {
        return List.copyOf(placed);
    }

    public static synchronized Vec3 livePoint() {
        return livePoint;
    }

    public static synchronized List<Vec3> activePolyline() {
        if (placed.isEmpty()) return List.of();
        if (mode == Mode.AIMING && livePoint != null) {
            List<Vec3> all = new ArrayList<>(placed.size() + 1);
            all.addAll(placed);
            all.add(livePoint);
            return all;
        }
        return List.copyOf(placed);
    }

    public static synchronized void addPointOrLock(Vec3 target) {
        if (target == null) return;
        long now = System.nanoTime();
        if (mode == Mode.IDLE || placed.isEmpty()) {
            placed.clear();
            placed.add(target);
            livePoint = target;
            lastPlaceNs = now;
            mode = Mode.AIMING;
            return;
        }
        if (mode == Mode.LOCKED) {
            reset();
            return;
        }
        Vec3 last = placed.get(placed.size() - 1);
        boolean doubleTap = (now - lastPlaceNs) <= DOUBLE_TAP_LOCK_NS;
        if (placed.size() >= 2 && (doubleTap || last.distanceToSqr(target) < 2.25 || placed.size() >= MAX_POINTS)) {
            livePoint = null;
            mode = Mode.LOCKED;
            return;
        }
        if (placed.size() < MAX_POINTS && last.distanceToSqr(target) >= 0.04) {
            placed.add(target);
            livePoint = target;
            lastPlaceNs = now;
        }
    }

    public static synchronized boolean lockIfReady() {
        if (mode == Mode.AIMING && placed.size() >= 2) {
            livePoint = null;
            mode = Mode.LOCKED;
            return true;
        }
        return false;
    }

    public static synchronized void updateLivePoint(Vec3 target) {
        if (mode == Mode.AIMING) {
            livePoint = target;
        }
    }

    public static synchronized void reset() {
        mode = Mode.IDLE;
        placed.clear();
        livePoint = null;
        lastPlaceNs = 0L;
    }
}
