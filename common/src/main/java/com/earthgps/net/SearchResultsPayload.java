package com.earthgps.net;

import com.earthgps.platform.EarthGpsServices;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;

public record SearchResultsPayload(
        Kind kind,
        String query,
        List<Entry> entries,
        String errorMessage,
        boolean loading
) implements CustomPacketPayload {
    public static final int MAX_ENTRIES = 24;

    public enum Kind {
        ADDRESS,
        NEARBY
    }

    public record Entry(
            String title,
            String subtitle,
            double lat,
            double lon,
            double distanceMeters,
            String compassKey,
            boolean insideWorld
    ) {}

    public SearchResultsPayload {
        entries = List.copyOf(entries);
    }

    public static final Type<SearchResultsPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(EarthGpsServices.MOD_ID, "search_results_v1"));

    public static final StreamCodec<FriendlyByteBuf, SearchResultsPayload> CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeVarInt(p.kind().ordinal());
                buf.writeUtf(safe(p.query(), 128), 128);
                int count = Math.min(p.entries().size(), MAX_ENTRIES);
                buf.writeVarInt(count);
                for (int i = 0; i < count; i++) {
                    Entry e = p.entries().get(i);
                    buf.writeUtf(safe(e.title(), 96), 96);
                    buf.writeUtf(safe(e.subtitle(), 160), 160);
                    buf.writeDouble(e.lat());
                    buf.writeDouble(e.lon());
                    buf.writeDouble(e.distanceMeters());
                    buf.writeUtf(safe(e.compassKey(), 32), 32);
                    buf.writeBoolean(e.insideWorld());
                }
                buf.writeUtf(safe(p.errorMessage(), 160), 160);
                buf.writeBoolean(p.loading());
            },
            buf -> {
                int ord = buf.readVarInt();
                Kind[] kinds = Kind.values();
                if (ord < 0 || ord >= kinds.length) {
                    throw new IllegalArgumentException("Invalid search kind");
                }
                String query = buf.readUtf(128);
                int count = buf.readVarInt();
                if (count < 0 || count > MAX_ENTRIES) {
                    throw new IllegalArgumentException("Invalid search entry count");
                }
                List<Entry> entries = new ArrayList<>(count);
                for (int i = 0; i < count; i++) {
                    entries.add(new Entry(
                            buf.readUtf(96),
                            buf.readUtf(160),
                            buf.readDouble(),
                            buf.readDouble(),
                            buf.readDouble(),
                            buf.readUtf(32),
                            buf.readBoolean()
                    ));
                }
                return new SearchResultsPayload(kinds[ord], query, entries, buf.readUtf(160), buf.readBoolean());
            }
    );

    @Override
    public Type<SearchResultsPayload> type() {
        return TYPE;
    }

    private static String safe(String s, int maxLen) {
        if (s == null) return "";
        return s.length() <= maxLen ? s : s.substring(0, maxLen);
    }
}
