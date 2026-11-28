package com.earthgps.net;

import com.earthgps.http.WikiImageCredit;

import com.earthgps.platform.EarthGpsServices;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record InspectResultPayload(
        int requestId,
        boolean ok,
        String error,
        int blockX,
        int blockY,
        int blockZ,
        double lat,
        double lon,
        double distanceMeters,
        String placeTitle,
        String addressLine,
        boolean hasWiki,
        String wikiTitle,
        String wikiDescription,
        String wikiExtract,
        String wikiUrl,
        String thumbnailUrl,
        WikiImageCredit imageCredit
) implements CustomPacketPayload {
    public InspectResultPayload {
        imageCredit = imageCredit == null ? WikiImageCredit.EMPTY : imageCredit;
        if (!imageCredit.reusable()) thumbnailUrl = "";
    }
    public static final Type<InspectResultPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(EarthGpsServices.MOD_ID, "inspect_result_v2"));

    public static final StreamCodec<FriendlyByteBuf, InspectResultPayload> CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeVarInt(p.requestId());
                buf.writeBoolean(p.ok());
                buf.writeUtf(safe(p.error(), 160), 160);
                buf.writeInt(p.blockX());
                buf.writeInt(p.blockY());
                buf.writeInt(p.blockZ());
                buf.writeDouble(p.lat());
                buf.writeDouble(p.lon());
                buf.writeDouble(p.distanceMeters());
                buf.writeUtf(safe(p.placeTitle(), 128), 128);
                buf.writeUtf(safe(p.addressLine(), 192), 192);
                buf.writeBoolean(p.hasWiki());
                buf.writeUtf(safe(p.wikiTitle(), 128), 128);
                buf.writeUtf(safe(p.wikiDescription(), 160), 160);
                buf.writeUtf(safe(p.wikiExtract(), 2048), 2048);
                buf.writeUtf(safeUrl(p.wikiUrl(), 2048), 2048);
                buf.writeUtf(safeUrl(p.thumbnailUrl(), 2048), 2048);
                p.imageCredit().write(buf);
            },
            buf -> new InspectResultPayload(
                    buf.readVarInt(),
                    buf.readBoolean(),
                    buf.readUtf(160),
                    buf.readInt(),
                    buf.readInt(),
                    buf.readInt(),
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readUtf(128),
                    buf.readUtf(192),
                    buf.readBoolean(),
                    buf.readUtf(128),
                    buf.readUtf(160),
                    buf.readUtf(2048),
                    buf.readUtf(2048),
                    buf.readUtf(2048),
                    WikiImageCredit.read(buf)
            )
    );

    @Override
    public Type<InspectResultPayload> type() {
        return TYPE;
    }

    private static String safe(String s, int maxLen) {
        if (s == null) return "";
        return s.length() <= maxLen ? s : s.substring(0, maxLen);
    }

    private static String safeUrl(String url, int maxLen) {
        if (url == null || url.length() > maxLen) return "";
        return url;
    }
}
