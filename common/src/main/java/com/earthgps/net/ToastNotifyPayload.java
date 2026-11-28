package com.earthgps.net;

import com.earthgps.platform.EarthGpsServices;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record ToastNotifyPayload(
        Kind kind,
        String replaceKey,
        String title,
        String subtitle,
        int durationMs
) implements CustomPacketPayload {

    public enum Kind {
        INFO,
        SUCCESS,
        WARNING,
        ERROR,
        ROUTE,
        TELEPORT,
        BOOKMARK;

        public static Kind fromOrdinal(int ord) {
            Kind[] vals = values();
            return (ord >= 0 && ord < vals.length) ? vals[ord] : INFO;
        }
    }

    public static final Type<ToastNotifyPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(EarthGpsServices.MOD_ID, "toast_notify"));

    public static final StreamCodec<FriendlyByteBuf, ToastNotifyPayload> CODEC = StreamCodec.of(
            (buf, p) -> {
                Kind k = p.kind() != null ? p.kind() : Kind.INFO;
                buf.writeVarInt(k.ordinal());
                buf.writeUtf(safe(p.replaceKey(), 32), 32);
                buf.writeUtf(safe(p.title(), 160), 160);
                buf.writeUtf(safe(p.subtitle(), 240), 240);
                buf.writeVarInt(Math.clamp(p.durationMs(), 1200, 15000));
            },
            buf -> new ToastNotifyPayload(
                    Kind.fromOrdinal(buf.readVarInt()),
                    buf.readUtf(32),
                    buf.readUtf(160),
                    buf.readUtf(240),
                    Math.clamp(buf.readVarInt(), 1200, 15000)
            )
    );

    public ToastNotifyPayload {
        kind = kind != null ? kind : Kind.INFO;
        replaceKey = safe(replaceKey, 32);
        title = safe(title, 160);
        subtitle = safe(subtitle, 240);
        durationMs = Math.clamp(durationMs, 1200, 15000);
    }

    @Override
    public Type<ToastNotifyPayload> type() {
        return TYPE;
    }

    private static String safe(String s, int maxLen) {
        if (s == null) return "";
        String clean = s.replace('\r', ' ').replace('\n', ' ').trim();
        return clean.length() <= maxLen ? clean : clean.substring(0, maxLen);
    }
}
