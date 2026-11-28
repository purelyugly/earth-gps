package com.earthgps.net;

import com.earthgps.platform.EarthGpsServices;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;

public final class SoloShopPayloads {
    public enum ShopItem {
        CLIMATE(1 << 0, 15, 1),
        ROADS(1 << 1, 20, 2),
        TIMEZONE(1 << 2, 40, 3);

        private final int bit;
        private final int penaltyPct;
        private final int streakPearlCost;

        ShopItem(int bit, int penaltyPct, int streakPearlCost) {
            this.bit = bit;
            this.penaltyPct = penaltyPct;
            this.streakPearlCost = streakPearlCost;
        }

        public int bit() { return bit; }
        public int penaltyPct() { return penaltyPct; }
        public int streakPearlCost() { return streakPearlCost; }
        public boolean isPurchased(int mask) { return (mask & bit) != 0; }
    }

    public record Buy(ShopItem item) implements CustomPacketPayload {
        public static final Type<Buy> TYPE =
                new Type<>(Identifier.fromNamespaceAndPath(EarthGpsServices.MOD_ID, "solo_shop_buy_v1"));

        public static final StreamCodec<FriendlyByteBuf, Buy> CODEC = StreamCodec.of(
                (buf, p) -> buf.writeEnum(p.item == null ? ShopItem.CLIMATE : p.item),
                buf -> new Buy(buf.readEnum(ShopItem.class))
        );

        @Override
        public Type<Buy> type() { return TYPE; }
    }

    public record Sync(
            boolean shopEnabled,
            int purchasedMask,
            int penaltyPct,
            int streakCurrency,
            boolean usingTokens,
            int elevationMeters,
            String terrainKey,
            int tempC,
            String climateKey,
            boolean leftHandTraffic,
            boolean speedMph,
            String scriptKey,
            String plateStyleId,
            List<String> signs,
            int utcOffsetSeconds,
            double tzCenterLon
    ) implements CustomPacketPayload {
        public static final Sync EMPTY = new Sync(
                false, 0, 0, 0, false,
                0, "plains", Integer.MIN_VALUE, "none",
                false, false, "latin", "white_std", List.of(),
                0, 0.0
        );

        public static final Type<Sync> TYPE =
                new Type<>(Identifier.fromNamespaceAndPath(EarthGpsServices.MOD_ID, "solo_shop_sync_v1"));

        public static final StreamCodec<FriendlyByteBuf, Sync> CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeBoolean(p.shopEnabled);
                    buf.writeVarInt(p.purchasedMask);
                    buf.writeVarInt(p.penaltyPct);
                    buf.writeVarInt(p.streakCurrency);
                    buf.writeBoolean(p.usingTokens);
                    buf.writeInt(p.elevationMeters);
                    buf.writeUtf(p.terrainKey == null ? "" : p.terrainKey, 32);
                    buf.writeInt(p.tempC);
                    buf.writeUtf(p.climateKey == null ? "" : p.climateKey, 48);
                    buf.writeBoolean(p.leftHandTraffic);
                    buf.writeBoolean(p.speedMph);
                    buf.writeUtf(p.scriptKey == null ? "" : p.scriptKey, 32);
                    buf.writeUtf(p.plateStyleId == null ? "" : p.plateStyleId, 32);
                    List<String> sList = p.signs == null ? List.of() : p.signs;
                    int count = Math.min(6, sList.size());
                    buf.writeVarInt(count);
                    for (int i = 0; i < count; i++) {
                        String s = sList.get(i);
                        buf.writeUtf(s == null ? "" : s, 64);
                    }
                    buf.writeInt(p.utcOffsetSeconds);
                    buf.writeDouble(p.tzCenterLon);
                },
                buf -> {
                    boolean shopEnabled = buf.readBoolean();
                    int purchasedMask = buf.readVarInt();
                    int penaltyPct = buf.readVarInt();
                    int streakCurrency = buf.readVarInt();
                    boolean usingTokens = buf.readBoolean();
                    int elevationMeters = buf.readInt();
                    String terrainKey = buf.readUtf(32);
                    int tempC = buf.readInt();
                    String climateKey = buf.readUtf(48);
                    boolean lht = buf.readBoolean();
                    boolean mph = buf.readBoolean();
                    String scriptKey = buf.readUtf(32);
                    String plateStyleId = buf.readUtf(32);
                    int count = Math.clamp(buf.readVarInt(), 0, 6);
                    List<String> signs = new ArrayList<>(count);
                    for (int i = 0; i < count; i++) signs.add(buf.readUtf(64));
                    int utcOffsetSeconds = buf.readInt();
                    double tzCenterLon = buf.readDouble();
                    return new Sync(
                            shopEnabled, purchasedMask, penaltyPct, streakCurrency, usingTokens,
                            elevationMeters, terrainKey, tempC, climateKey,
                            lht, mph, scriptKey, plateStyleId, List.copyOf(signs),
                            utcOffsetSeconds, tzCenterLon
                    );
                }
        );

        @Override
        public Type<Sync> type() { return TYPE; }
    }

    private SoloShopPayloads() {}
}
