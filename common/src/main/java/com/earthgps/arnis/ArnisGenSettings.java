package com.earthgps.arnis;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.minecraft.network.FriendlyByteBuf;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public record ArnisGenSettings(
        boolean interior,
        boolean winter,
        RoadDetail roadDetail,
        Signage signage,
        boolean postApocalyptic
) {
    private static final Logger LOGGER = LoggerFactory.getLogger(ArnisGenSettings.class);
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    public static final String SETTINGS_FILE = "earthgps_gen_settings.json";

    public static final ArnisGenSettings DEFAULT = new ArnisGenSettings(false, false, RoadDetail.MAX, Signage.FULL, false);

    public ArnisGenSettings(boolean interior, boolean winter, RoadDetail roadDetail, Signage signage) {
        this(interior, winter, roadDetail, signage, false);
    }

    public enum RoadDetail {
        MAX("max"),
        CLEAN("clean"),
        COMPACT("compact");

        private final String cliValue;

        RoadDetail(String cliValue) {
            this.cliValue = cliValue;
        }

        public String cliValue() {
            return cliValue;
        }

        public RoadDetail next() {
            RoadDetail[] vals = values();
            return vals[(ordinal() + 1) % vals.length];
        }

        public static RoadDetail fromName(String raw) {
            if (raw == null) return MAX;
            String norm = raw.trim().toLowerCase(Locale.ROOT);
            for (RoadDetail d : values()) {
                if (d.cliValue.equals(norm) || d.name().equalsIgnoreCase(norm)) return d;
            }
            return MAX;
        }
    }

    public enum Signage {
        NONE("none"),
        BASIC("basic"),
        FULL("full");

        private final String cliValue;

        Signage(String cliValue) {
            this.cliValue = cliValue;
        }

        public String cliValue() {
            return cliValue;
        }

        public Signage next() {
            Signage[] vals = values();
            return vals[(ordinal() + 1) % vals.length];
        }

        public static Signage fromName(String raw) {
            if (raw == null) return FULL;
            String norm = raw.trim().toLowerCase(Locale.ROOT);
            for (Signage s : values()) {
                if (s.cliValue.equals(norm) || s.name().equalsIgnoreCase(norm)) return s;
            }
            return FULL;
        }
    }

    private static final class DiskData {
        boolean interior = false;
        boolean winter = false;
        String roadDetail = RoadDetail.MAX.cliValue();
        String signage = Signage.FULL.cliValue();
        boolean postApocalyptic = false;
    }

    public ArnisGenSettings {
        roadDetail = roadDetail != null ? roadDetail : RoadDetail.MAX;
        signage = signage != null ? signage : Signage.FULL;
    }

    public List<String> toCliArgs() {
        List<String> args = new ArrayList<>(7);
        if (interior) {
            args.add("--interior");
        }
        if (winter) {
            args.add("--winter");
        }
        if (postApocalyptic) {
            args.add("--post-apocalyptic");
        }
        args.add("--road-detail");
        args.add(roadDetail.cliValue());
        args.add("--signage");
        args.add(signage.cliValue());
        return args;
    }

    public int packMask() {
        return (interior ? 1 : 0)
                | (winter ? 2 : 0)
                | ((roadDetail.ordinal() & 0x3) << 2)
                | ((signage.ordinal() & 0x3) << 4)
                | (postApocalyptic ? (1 << 6) : 0);
    }

    public static ArnisGenSettings fromMask(int mask) {
        boolean interior = (mask & 1) != 0;
        boolean winter = (mask & 2) != 0;
        RoadDetail[] roads = RoadDetail.values();
        Signage[] signs = Signage.values();
        int rIdx = (mask >>> 2) & 0x3;
        int sIdx = (mask >>> 4) & 0x3;
        RoadDetail rd = rIdx < roads.length ? roads[rIdx] : RoadDetail.MAX;
        Signage sg = sIdx < signs.length ? signs[sIdx] : Signage.FULL;
        boolean postApoc = (mask & (1 << 6)) != 0;
        return new ArnisGenSettings(interior, winter, rd, sg, postApoc);
    }

    public void writeToBuf(FriendlyByteBuf buf) {
        buf.writeBoolean(interior);
        buf.writeBoolean(winter);
        buf.writeVarInt(roadDetail.ordinal());
        buf.writeVarInt(signage.ordinal());
        buf.writeBoolean(postApocalyptic);
    }

    public static ArnisGenSettings readFromBuf(FriendlyByteBuf buf) {
        boolean interior = buf.readBoolean();
        boolean winter = buf.readBoolean();
        int roadOrd = buf.readVarInt();
        int signOrd = buf.readVarInt();
        boolean postApoc = buf.readBoolean();
        RoadDetail[] roads = RoadDetail.values();
        Signage[] signs = Signage.values();
        RoadDetail rd = (roadOrd >= 0 && roadOrd < roads.length) ? roads[roadOrd] : RoadDetail.MAX;
        Signage sg = (signOrd >= 0 && signOrd < signs.length) ? signs[signOrd] : Signage.FULL;
        return new ArnisGenSettings(interior, winter, rd, sg, postApoc);
    }

    public static ArnisGenSettings load(Path worldDir) {
        if (worldDir == null) return DEFAULT;
        Path file = worldDir.resolve(SETTINGS_FILE);
        if (!Files.isRegularFile(file)) return DEFAULT;
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            DiskData data = GSON.fromJson(reader, DiskData.class);
            if (data == null) return DEFAULT;
            return new ArnisGenSettings(
                    data.interior,
                    data.winter,
                    RoadDetail.fromName(data.roadDetail),
                    Signage.fromName(data.signage),
                    data.postApocalyptic
            );
        } catch (Exception e) {
            LOGGER.warn("Failed to read {}: {}", file, e.getMessage());
            return DEFAULT;
        }
    }

    public static void save(Path worldDir, ArnisGenSettings settings) {
        if (worldDir == null || settings == null) return;
        Path file = worldDir.resolve(SETTINGS_FILE);
        Path tmp = file.resolveSibling(SETTINGS_FILE + ".tmp");
        try {
            Files.createDirectories(worldDir);
            DiskData data = new DiskData();
            data.interior = settings.interior();
            data.winter = settings.winter();
            data.roadDetail = settings.roadDetail().cliValue();
            data.signage = settings.signage().cliValue();
            data.postApocalyptic = settings.postApocalyptic();
            try (Writer writer = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
                GSON.toJson(data, writer);
            }
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) {
            LOGGER.warn("Failed to save {}: {}", file, e.getMessage());
            try { Files.deleteIfExists(tmp); } catch (Exception ignored) {}
        }
    }
}
