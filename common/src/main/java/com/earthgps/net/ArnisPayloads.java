package com.earthgps.net;

import com.earthgps.arnis.ArnisGenSettings;
import com.earthgps.platform.EarthGpsServices;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.util.UUID;

public final class ArnisPayloads {
    public static final int MAX_C2S_CHUNK_BYTES = 30_720;
    public static final int MAX_S2C_STAGING_BYTES = 768 * 1024;

    private ArnisPayloads() {}

    public record WorkerProbe() implements CustomPacketPayload {
        public static final Type<WorkerProbe> TYPE = payloadType("worker_probe");
        public static final StreamCodec<FriendlyByteBuf, WorkerProbe> CODEC = StreamCodec.unit(new WorkerProbe());

        @Override
        public Type<WorkerProbe> type() { return TYPE; }
    }

    public record WorkerHello(boolean available, String version) implements CustomPacketPayload {
        public static final Type<WorkerHello> TYPE = payloadType("worker_hello");
        public static final StreamCodec<FriendlyByteBuf, WorkerHello> CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeBoolean(p.available);
                    buf.writeUtf(p.version != null ? p.version : "", 128);
                },
                buf -> new WorkerHello(buf.readBoolean(), buf.readUtf(128))
        );

        @Override
        public Type<WorkerHello> type() { return TYPE; }
    }

    public record StartRemoteJob(
            UUID jobId,
            String bboxArg,
            ArnisGenSettings settings,
            int timeoutSeconds,
            int uploadLimitKBps,
            byte[] stagingZip
    ) implements CustomPacketPayload {
        public static final Type<StartRemoteJob> TYPE = payloadType("start_remote_job_v2");
        public static final StreamCodec<FriendlyByteBuf, StartRemoteJob> CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeUUID(p.jobId);
                    buf.writeUtf(p.bboxArg, 128);
                    (p.settings != null ? p.settings : ArnisGenSettings.DEFAULT).writeToBuf(buf);
                    buf.writeVarInt(p.timeoutSeconds);
                    buf.writeVarInt(p.uploadLimitKBps);
                    buf.writeByteArray(p.stagingZip != null ? p.stagingZip : new byte[0]);
                },
                buf -> new StartRemoteJob(
                        buf.readUUID(),
                        buf.readUtf(128),
                        ArnisGenSettings.readFromBuf(buf),
                        buf.readVarInt(),
                        buf.readVarInt(),
                        buf.readByteArray(MAX_S2C_STAGING_BYTES)
                )
        );

        @Override
        public Type<StartRemoteJob> type() { return TYPE; }
    }

    public record CancelRemoteJob(UUID jobId) implements CustomPacketPayload {
        public static final Type<CancelRemoteJob> TYPE = payloadType("cancel_remote_job");
        public static final StreamCodec<FriendlyByteBuf, CancelRemoteJob> CODEC = StreamCodec.of(
                (buf, p) -> buf.writeUUID(p.jobId),
                buf -> new CancelRemoteJob(buf.readUUID())
        );

        @Override
        public Type<CancelRemoteJob> type() { return TYPE; }
    }

    public record RemoteJobProgress(UUID jobId, String phase, int percent) implements CustomPacketPayload {
        public static final Type<RemoteJobProgress> TYPE = payloadType("remote_job_progress");
        public static final StreamCodec<FriendlyByteBuf, RemoteJobProgress> CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeUUID(p.jobId);
                    buf.writeUtf(p.phase != null ? p.phase : "", 64);
                    buf.writeVarInt(p.percent);
                },
                buf -> new RemoteJobProgress(buf.readUUID(), buf.readUtf(64), buf.readVarInt())
        );

        @Override
        public Type<RemoteJobProgress> type() { return TYPE; }
    }

    public record RemoteJobChunk(UUID jobId, int seq, int totalChunks, byte[] data) implements CustomPacketPayload {
        public static final Type<RemoteJobChunk> TYPE = payloadType("remote_job_chunk");
        public static final StreamCodec<FriendlyByteBuf, RemoteJobChunk> CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeUUID(p.jobId);
                    buf.writeVarInt(p.seq);
                    buf.writeVarInt(p.totalChunks);
                    buf.writeByteArray(p.data != null ? p.data : new byte[0]);
                },
                buf -> new RemoteJobChunk(
                        buf.readUUID(),
                        buf.readVarInt(),
                        buf.readVarInt(),
                        buf.readByteArray(MAX_C2S_CHUNK_BYTES)
                )
        );

        @Override
        public Type<RemoteJobChunk> type() { return TYPE; }
    }

    public record RemoteJobError(UUID jobId, String message) implements CustomPacketPayload {
        public static final Type<RemoteJobError> TYPE = payloadType("remote_job_error");
        public static final StreamCodec<FriendlyByteBuf, RemoteJobError> CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeUUID(p.jobId);
                    buf.writeUtf(p.message != null ? p.message : "", 256);
                },
                buf -> new RemoteJobError(buf.readUUID(), buf.readUtf(256))
        );

        @Override
        public Type<RemoteJobError> type() { return TYPE; }
    }

    public record EdgePrompt() implements CustomPacketPayload {
        public static final Type<EdgePrompt> TYPE = payloadType("edge_prompt");
        public static final StreamCodec<FriendlyByteBuf, EdgePrompt> CODEC = StreamCodec.unit(new EdgePrompt());

        @Override
        public Type<EdgePrompt> type() { return TYPE; }
    }

    private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> payloadType(String name) {
        return new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(EarthGpsServices.MOD_ID, name));
    }
}
