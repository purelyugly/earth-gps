package com.earthgps.client;

import com.earthgps.net.HudSyncPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;

public final class ClientHudState {
    private static ClientPacketListener connection;
    private static boolean streetsEnabled = false;
    private static boolean lineEnabled = true;
    private static double worldScale = 1.0;
    private static String streetPrimary = "";
    private static String streetSecondary = "";
    private static boolean hasRoute = false;
    private static String routeDest = "";
    private static double routeRemainingMeters = 0.0;
    private static int currentWaypointIndex = 0;
    private static int[] pathXZ = new int[0];

    private ClientHudState() {}

    public static void receive(HudSyncPayload p) {
        connection = Minecraft.getInstance().getConnection();
        streetsEnabled = p.streetsEnabled();
        lineEnabled = p.lineEnabled();
        worldScale = (Double.isFinite(p.worldScale()) && p.worldScale() > 0.0) ? p.worldScale() : 1.0;
        streetPrimary = p.streetPrimary();
        streetSecondary = p.streetSecondary();
        hasRoute = p.hasRoute();
        routeDest = p.routeDest();
        routeRemainingMeters = p.routeRemainingMeters();
        currentWaypointIndex = p.currentWaypointIndex();
        if (!p.hasRoute()) {
            pathXZ = new int[0];
        } else if (p.pathIncluded()) {
            pathXZ = p.pathXZ();
        }
    }

    public static boolean isConnected() {
        var current = Minecraft.getInstance().getConnection();
        if (current == null || current != connection) {
            reset();
            return false;
        }
        return true;
    }

    private static void reset() {
        connection = null;
        streetsEnabled = false;
        lineEnabled = true;
        worldScale = 1.0;
        streetPrimary = "";
        streetSecondary = "";
        hasRoute = false;
        routeDest = "";
        routeRemainingMeters = 0.0;
        currentWaypointIndex = 0;
        pathXZ = new int[0];
    }

    public static boolean streetsEnabled() { return streetsEnabled; }
    public static boolean lineEnabled() { return lineEnabled; }
    public static double worldScale() { return worldScale; }
    public static String streetPrimary() { return streetPrimary; }
    public static String streetSecondary() { return streetSecondary; }
    public static boolean hasRoute() { return hasRoute; }
    public static String routeDest() { return routeDest; }
    public static double routeRemainingMeters() { return routeRemainingMeters; }
    public static int currentWaypointIndex() { return currentWaypointIndex; }
    public static int[] pathXZ() { return pathXZ; }
}
