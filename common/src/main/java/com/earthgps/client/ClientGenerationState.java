package com.earthgps.client;

import com.earthgps.net.GenerationHudPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;

import java.util.List;

public final class ClientGenerationState {
    private static ClientPacketListener connection;
    private static List<GenerationHudPayload.JobEntry> activeJobs = List.of();

    private ClientGenerationState() {}

    public static void receive(GenerationHudPayload payload) {
        connection = Minecraft.getInstance().getConnection();
        activeJobs = payload != null && payload.jobs() != null ? List.copyOf(payload.jobs()) : List.of();
    }

    public static List<GenerationHudPayload.JobEntry> activeJobs() {
        var current = Minecraft.getInstance().getConnection();
        if (current == null || current != connection) {
            connection = null;
            activeJobs = List.of();
            return List.of();
        }
        return activeJobs;
    }

    public static boolean hasActiveJobs() {
        return !activeJobs().isEmpty();
    }

    public static void reset() {
        connection = null;
        activeJobs = List.of();
    }
}
