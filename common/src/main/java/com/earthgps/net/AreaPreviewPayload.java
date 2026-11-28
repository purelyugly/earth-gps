package com.earthgps.net;

import com.earthgps.arnis.AreaPreviewModel;
import com.earthgps.config.WorldGeoConfig;
import com.earthgps.platform.EarthGpsServices;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;

public record AreaPreviewPayload(
        AreaPreviewModel model,
        int selectedSpan,
        boolean canUseHuge,
        boolean openScreen,
        String noticeKey
) implements CustomPacketPayload {
    public static final int MAX_BOUNDS = 4096;
    public static final Type<AreaPreviewPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(EarthGpsServices.MOD_ID, "area_preview_v4"));

    public static final StreamCodec<FriendlyByteBuf, AreaPreviewPayload> CODEC = StreamCodec.of(
            (buf, payload) -> {
                var m = payload.model();
                buf.writeUtf(m.token(), 32);
                buf.writeDouble(m.x());
                buf.writeDouble(m.z());
                buf.writeInt(m.offsetX());
                buf.writeInt(m.offsetZ());
                buf.writeVarInt(m.gridOriginX());
                buf.writeVarInt(m.gridOriginZ());
                buf.writeVarInt(m.tileSize());
                buf.writeBoolean(m.regenerate());
                buf.writeVarInt(payload.selectedSpan());
                buf.writeBoolean(payload.canUseHuge());
                buf.writeBoolean(payload.openScreen());
                buf.writeUtf(payload.noticeKey() != null ? payload.noticeKey() : "", 64);
                buf.writeVarInt(m.existing().size());
                for (var b : m.existing()) {
                    buf.writeInt(b.minX());
                    buf.writeInt(b.maxX());
                    buf.writeInt(b.minZ());
                    buf.writeInt(b.maxZ());
                }
            },
            buf -> {
                String token = buf.readUtf(32);
                double x = buf.readDouble(), z = buf.readDouble();
                int offsetX = buf.readInt(), offsetZ = buf.readInt();
                int gridOriginX = buf.readVarInt(), gridOriginZ = buf.readVarInt();
                int tile = buf.readVarInt();
                boolean regenerate = buf.readBoolean();
                int selectedSpan = buf.readVarInt();
                boolean canUseHuge = buf.readBoolean();
                boolean openScreen = buf.readBoolean();
                String noticeKey = buf.readUtf(64);
                int count = buf.readVarInt();
                if (count < 0 || count > MAX_BOUNDS || tile < 128 || tile > 1024 || tile % 16 != 0
                        || !AreaPreviewModel.validSpan(selectedSpan)
                        || !Double.isFinite(x) || !Double.isFinite(z)
                        || Math.abs(x) > 30_000_000 || Math.abs(z) > 30_000_000) {
                    throw new IllegalArgumentException("Invalid area preview");
                }
                var bounds = new ArrayList<WorldGeoConfig.BlockBounds>(count);
                for (int i = 0; i < count; i++) {
                    bounds.add(new WorldGeoConfig.BlockBounds(buf.readInt(), buf.readInt(), buf.readInt(), buf.readInt()));
                }
                var model = new AreaPreviewModel(token, x, z, offsetX, offsetZ, gridOriginX, gridOriginZ, tile, regenerate, bounds);
                return new AreaPreviewPayload(model, selectedSpan, canUseHuge, openScreen, noticeKey);
            });

    @Override
    public Type<AreaPreviewPayload> type() {
        return TYPE;
    }
}
