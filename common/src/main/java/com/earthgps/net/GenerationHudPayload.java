package com.earthgps.net;

import com.earthgps.platform.EarthGpsServices;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public record GenerationHudPayload(List<JobEntry> jobs) implements CustomPacketPayload {
    public static final int MAX_JOBS = 16;

    public record JobEntry(
            UUID jobId,
            String label,
            String stageKey,
            int percent,
            int elapsedSeconds,
            boolean hasBounds,
            int minX,
            int maxX,
            int minZ,
            int maxZ
    ) {}

    public static final Type<GenerationHudPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(EarthGpsServices.MOD_ID, "generation_hud_v1"));

    public static final StreamCodec<FriendlyByteBuf, GenerationHudPayload> CODEC = StreamCodec.of(
            (buf, p) -> {
                List<JobEntry> list = p.jobs() != null ? p.jobs() : List.of();
                int count = Math.min(list.size(), MAX_JOBS);
                buf.writeVarInt(count);
                for (int i = 0; i < count; i++) {
                    JobEntry j = list.get(i);
                    buf.writeUUID(j.jobId());
                    buf.writeUtf(safe(j.label(), 96), 96);
                    buf.writeUtf(safe(j.stageKey(), 32), 32);
                    buf.writeVarInt(j.percent());
                    buf.writeVarInt(j.elapsedSeconds());
                    buf.writeBoolean(j.hasBounds());
                    if (j.hasBounds()) {
                        buf.writeInt(j.minX());
                        buf.writeInt(j.maxX());
                        buf.writeInt(j.minZ());
                        buf.writeInt(j.maxZ());
                    }
                }
            },
            buf -> {
                int count = buf.readVarInt();
                if (count < 0 || count > MAX_JOBS) {
                    throw new IllegalArgumentException("Invalid generation job count: " + count);
                }
                List<JobEntry> list = new ArrayList<>(count);
                for (int i = 0; i < count; i++) {
                    UUID id = buf.readUUID();
                    String label = buf.readUtf(96);
                    String stageKey = buf.readUtf(32);
                    int percent = buf.readVarInt();
                    int elapsed = buf.readVarInt();
                    boolean hasBounds = buf.readBoolean();
                    int minX = 0, maxX = 0, minZ = 0, maxZ = 0;
                    if (hasBounds) {
                        minX = buf.readInt();
                        maxX = buf.readInt();
                        minZ = buf.readInt();
                        maxZ = buf.readInt();
                    }
                    list.add(new JobEntry(id, label, stageKey, percent, elapsed, hasBounds, minX, maxX, minZ, maxZ));
                }
                return new GenerationHudPayload(List.copyOf(list));
            }
    );

    @Override
    public Type<GenerationHudPayload> type() {
        return TYPE;
    }

    private static String safe(String s, int maxLen) {
        if (s == null) return "";
        return s.length() <= maxLen ? s : s.substring(0, maxLen);
    }
}
