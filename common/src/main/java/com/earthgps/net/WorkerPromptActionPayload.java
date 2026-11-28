package com.earthgps.net;

import com.earthgps.platform.EarthGpsServices;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record WorkerPromptActionPayload(
        String action,
        String id,
        String target
) implements CustomPacketPayload {
    public WorkerPromptActionPayload {
        action = action != null ? action : "";
        id = id != null ? id : "";
        target = target != null ? target : "";
    }

    public static final Type<WorkerPromptActionPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(EarthGpsServices.MOD_ID, "worker_prompt_action_v1"));

    public static final StreamCodec<FriendlyByteBuf, WorkerPromptActionPayload> CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeUtf(safe(p.action, 32), 32);
                buf.writeUtf(safe(p.id, 64), 64);
                buf.writeUtf(safe(p.target, 64), 64);
            },
            buf -> new WorkerPromptActionPayload(buf.readUtf(32), buf.readUtf(64), buf.readUtf(64))
    );

    @Override
    public Type<WorkerPromptActionPayload> type() {
        return TYPE;
    }

    private static String safe(String s, int maxLen) {
        if (s == null) return "";
        return s.length() <= maxLen ? s : s.substring(0, maxLen);
    }
}
