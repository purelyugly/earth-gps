package com.earthgps.net;

import com.earthgps.platform.EarthGpsServices;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;

public record WorkerPromptPayload(
        String id,
        String title,
        String subtitle,
        List<Option> options
) implements CustomPacketPayload {
    public static final int MAX_OPTIONS = 16;

    public static final int STYLE_DEFAULT = 0;
    public static final int STYLE_ACCENT = 1;
    public static final int STYLE_SUCCESS = 2;
    public static final int STYLE_DANGER = 3;

    public record Option(String action, String target, String label, String hint, int style) {}

    public WorkerPromptPayload {
        id = id != null ? id : "";
        title = title != null ? title : "";
        subtitle = subtitle != null ? subtitle : "";
        options = options != null ? List.copyOf(options) : List.of();
    }

    public static final Type<WorkerPromptPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(EarthGpsServices.MOD_ID, "worker_prompt_v1"));

    public static final StreamCodec<FriendlyByteBuf, WorkerPromptPayload> CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeUtf(safe(p.id, 64), 64);
                buf.writeUtf(safe(p.title, 128), 128);
                buf.writeUtf(safe(p.subtitle, 192), 192);
                int count = Math.min(p.options.size(), MAX_OPTIONS);
                buf.writeVarInt(count);
                for (int i = 0; i < count; i++) {
                    Option o = p.options.get(i);
                    buf.writeUtf(safe(o.action, 32), 32);
                    buf.writeUtf(safe(o.target, 64), 64);
                    buf.writeUtf(safe(o.label, 96), 96);
                    buf.writeUtf(safe(o.hint, 160), 160);
                    buf.writeVarInt(o.style);
                }
            },
            buf -> {
                String id = buf.readUtf(64);
                String title = buf.readUtf(128);
                String subtitle = buf.readUtf(192);
                int count = buf.readVarInt();
                if (count < 0 || count > MAX_OPTIONS) {
                    throw new IllegalArgumentException("Invalid worker prompt option count");
                }
                List<Option> opts = new ArrayList<>(count);
                for (int i = 0; i < count; i++) {
                    opts.add(new Option(
                            buf.readUtf(32),
                            buf.readUtf(64),
                            buf.readUtf(96),
                            buf.readUtf(160),
                            buf.readVarInt()
                    ));
                }
                return new WorkerPromptPayload(id, title, subtitle, opts);
            }
    );

    @Override
    public Type<WorkerPromptPayload> type() {
        return TYPE;
    }

    private static String safe(String s, int maxLen) {
        if (s == null) return "";
        return s.length() <= maxLen ? s : s.substring(0, maxLen);
    }
}
