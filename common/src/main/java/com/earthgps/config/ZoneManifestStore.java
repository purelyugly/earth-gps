package com.earthgps.config;

import com.earthgps.geo.MercatorProjection;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class ZoneManifestStore {
    private static final Logger LOGGER = LoggerFactory.getLogger(ZoneManifestStore.class);
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public static final String ZONES_INDEX_FILE = "earthgps_zones.json";
    public static final String ZONES_DIR = "earthgps_zones";

    private ZoneManifestStore() {}

    public static Path manifestPathForZone(Path worldDir, int zoneId) {
        if (zoneId == 0) {
            return worldDir.resolve(WorldGeoConfig.ARNIS_MANIFEST_FILE);
        }
        return worldDir.resolve(ZONES_DIR).resolve("zone_" + zoneId).resolve(WorldGeoConfig.ARNIS_MANIFEST_FILE);
    }

    public static GeoZone parseArnisManifest(Path manifestPath, int id, String name, int offsetX, int offsetZ) throws Exception {
        try (Reader reader = Files.newBufferedReader(manifestPath, StandardCharsets.UTF_8)) {
            JsonElement parsed = JsonParser.parseReader(reader);
            if (!(parsed instanceof JsonObject json) || !hasNumbers(json, "origin_lat", "origin_lon")) {
                throw new IllegalArgumentException("Invalid Arnis manifest JSON: missing origin_lat/origin_lon");
            }
            double originLat = json.get("origin_lat").getAsDouble();
            double originLon = json.get("origin_lon").getAsDouble();
            double scale = hasNumbers(json, "scale") ? json.get("scale").getAsDouble() : 1.0;
            MercatorProjection proj = new MercatorProjection(originLat, originLon, scale);

            double minLat = Double.MAX_VALUE;
            double maxLat = -Double.MAX_VALUE;
            double minLon = Double.MAX_VALUE;
            double maxLon = -Double.MAX_VALUE;

            List<WorldGeoConfig.BlockBounds> regions = new ArrayList<>();
            int jobCount = 0;
            int areaCount = 0;
            boolean hasGeoBounds = false;

            if (json.get("areas") instanceof JsonArray areas) {
                areaCount = areas.size();
                for (JsonElement ael : areas) {
                    if (!(ael instanceof JsonObject a)) continue;
                    if (hasNumbers(a, "min_x", "max_x", "min_z", "max_z")) {
                        int ax1 = a.get("min_x").getAsInt();
                        int ax2 = a.get("max_x").getAsInt();
                        int az1 = a.get("min_z").getAsInt();
                        int az2 = a.get("max_z").getAsInt();
                        regions.add(new WorldGeoConfig.BlockBounds(
                                Math.min(ax1, ax2), Math.max(ax1, ax2),
                                Math.min(az1, az2), Math.max(az1, az2)));
                    }
                    if (hasNumbers(a, "min_lat", "max_lat", "min_lon", "max_lon")) {
                        minLat = Math.min(minLat, a.get("min_lat").getAsDouble());
                        maxLat = Math.max(maxLat, a.get("max_lat").getAsDouble());
                        minLon = Math.min(minLon, a.get("min_lon").getAsDouble());
                        maxLon = Math.max(maxLon, a.get("max_lon").getAsDouble());
                        hasGeoBounds = true;
                    }
                }
            }

            if (json.get("jobs") instanceof JsonArray jobs) {
                jobCount = jobs.size();
                boolean addRegionsFromJobs = regions.isEmpty();
                for (JsonElement jel : jobs) {
                    if (!(jel instanceof JsonObject job)) continue;
                    if (job.get("bbox") instanceof JsonArray bbox && bbox.size() >= 4 && allNumbers(bbox, 4)) {
                        double bMinLat = bbox.get(0).getAsDouble();
                        double bMinLon = bbox.get(1).getAsDouble();
                        double bMaxLat = bbox.get(2).getAsDouble();
                        double bMaxLon = bbox.get(3).getAsDouble();

                        minLat = Math.min(minLat, bMinLat);
                        minLon = Math.min(minLon, bMinLon);
                        maxLat = Math.max(maxLat, bMaxLat);
                        maxLon = Math.max(maxLon, bMaxLon);
                        hasGeoBounds = true;

                        if (addRegionsFromJobs) {
                            MercatorProjection.BlockPos2D c1 = proj.toMinecraft(bMinLat, bMinLon);
                            MercatorProjection.BlockPos2D c2 = proj.toMinecraft(bMaxLat, bMaxLon);
                            regions.add(new WorldGeoConfig.BlockBounds(
                                    Math.min(c1.x(), c2.x()), Math.max(c1.x(), c2.x()),
                                    Math.min(c1.z(), c2.z()), Math.max(c1.z(), c2.z())));
                        }
                    }
                }
            }

            boolean hasBounds = !regions.isEmpty();
            if (!hasGeoBounds) {
                minLat = originLat - 0.2;
                maxLat = originLat + 0.2;
                minLon = originLon - 0.2;
                maxLon = originLon + 0.2;
            }

            return new GeoZone(id, name, offsetX, offsetZ, proj, minLat, minLon, maxLat, maxLon, regions, areaCount, jobCount, hasBounds);
        }
    }

    public static List<GeoZone> loadExtraZones(Path worldDir) {
        Path indexPath = worldDir.resolve(ZONES_INDEX_FILE);
        if (!Files.isRegularFile(indexPath)) return List.of();

        List<GeoZone> zones = new ArrayList<>();
        try (Reader reader = Files.newBufferedReader(indexPath, StandardCharsets.UTF_8)) {
            JsonElement parsed = JsonParser.parseReader(reader);
            if (!(parsed instanceof JsonObject root) || !(root.get("zones") instanceof JsonArray arr)) {
                return List.of();
            }
            for (JsonElement el : arr) {
                if (!(el instanceof JsonObject z) || !hasNumbers(z, "id", "offset_x", "offset_z")) continue;
                int id = z.get("id").getAsInt();
                if (id <= 0) continue;
                int offsetX = z.get("offset_x").getAsInt();
                int offsetZ = z.get("offset_z").getAsInt();
                String name = z.has("name") && z.get("name").isJsonPrimitive() ? z.get("name").getAsString() : ("Zone " + id);
                Path manifestPath = manifestPathForZone(worldDir, id);
                if (!Files.isRegularFile(manifestPath)) continue;
                try {
                    zones.add(parseArnisManifest(manifestPath, id, name, offsetX, offsetZ));
                } catch (Exception e) {
                    LOGGER.warn("Failed to parse manifest for zone {}: {}", id, e.getMessage());
                }
            }
        } catch (Exception e) {
            LOGGER.warn("Failed to read {}: {}", indexPath, e.getMessage());
        }
        return zones;
    }

    public static WorldGeoConfig.BlockBounds extractLatestAreaBounds(Path manifestPath) throws IOException {
        JsonObject json = readJsonObject(manifestPath);
        if (json != null && json.get("areas") instanceof JsonArray areas && !areas.isEmpty()) {
            JsonElement last = areas.get(areas.size() - 1);
            if (last instanceof JsonObject a && hasNumbers(a, "min_x", "max_x", "min_z", "max_z")) {
                int x1 = a.get("min_x").getAsInt();
                int x2 = a.get("max_x").getAsInt();
                int z1 = a.get("min_z").getAsInt();
                int z2 = a.get("max_z").getAsInt();
                return new WorldGeoConfig.BlockBounds(
                        Math.min(x1, x2), Math.max(x1, x2),
                        Math.min(z1, z2), Math.max(z1, z2));
            }
        }
        return null;
    }

    public static void mergeOrWriteManifest(Path targetManifest, Path stagedManifest) throws IOException {
        Files.createDirectories(targetManifest.getParent());
        if (!Files.isRegularFile(targetManifest)) {
            atomicCopy(stagedManifest, targetManifest);
            return;
        }
        JsonObject target = readJsonObject(targetManifest);
        JsonObject staged = readJsonObject(stagedManifest);
        if (target == null || staged == null) {
            atomicCopy(stagedManifest, targetManifest);
            return;
        }

        if (staged.get("areas") instanceof JsonArray stagedAreas) {
            JsonArray targetAreas = target.get("areas") instanceof JsonArray arr ? arr : new JsonArray();
            Set<String> existingKeys = new HashSet<>();
            int maxId = 0;
            for (JsonElement el : targetAreas) {
                if (!(el instanceof JsonObject a)) continue;
                existingKeys.add(areaKey(a));
                if (hasNumbers(a, "id")) {
                    maxId = Math.max(maxId, a.get("id").getAsInt());
                }
            }
            for (JsonElement el : stagedAreas) {
                if (!(el instanceof JsonObject a)) continue;
                String key = areaKey(a);
                if (existingKeys.add(key)) {
                    JsonObject copy = a.deepCopy();
                    if (!hasNumbers(copy, "id") || copy.get("id").getAsInt() <= maxId) {
                        maxId++;
                        copy.addProperty("id", maxId);
                    }
                    targetAreas.add(copy);
                }
            }
            target.add("areas", targetAreas);
        }

        if (hasNumbers(staged, "map_id")) {
            int stagedMapId = staged.get("map_id").getAsInt();
            int targetMapId = hasNumbers(target, "map_id") ? target.get("map_id").getAsInt() : 0;
            if (stagedMapId > targetMapId) {
                target.addProperty("map_id", stagedMapId);
            }
        }

        atomicWriteJson(targetManifest, target);
    }

    public static int readMapId(Path manifestPath) {
        if (manifestPath == null || !Files.isRegularFile(manifestPath)) return 1_000_000;
        try {
            JsonObject obj = readJsonObject(manifestPath);
            if (obj != null && hasNumbers(obj, "map_id")) {
                return Math.max(1_000_000, obj.get("map_id").getAsInt());
            }
        } catch (Exception ignored) {}
        return 1_000_000;
    }

    public static void overrideMapId(Path manifestPath, int mapId) throws IOException {
        if (manifestPath == null || !Files.isRegularFile(manifestPath) || mapId <= 0) return;
        JsonObject obj = readJsonObject(manifestPath);
        if (obj == null) return;
        obj.addProperty("map_id", mapId);
        atomicWriteJson(manifestPath, obj);
    }

    public static void registerNewZone(Path worldDir, int zoneId, String name, int offsetX, int offsetZ, Path stagedManifest) throws IOException {
        Path zoneManifest = manifestPathForZone(worldDir, zoneId);
        Files.createDirectories(zoneManifest.getParent());
        atomicCopy(stagedManifest, zoneManifest);

        Path indexPath = worldDir.resolve(ZONES_INDEX_FILE);
        JsonObject root = Files.isRegularFile(indexPath) ? readJsonObject(indexPath) : null;
        if (root == null) root = new JsonObject();
        JsonArray arr = root.get("zones") instanceof JsonArray existing ? existing : new JsonArray();

        JsonArray updated = new JsonArray();
        for (JsonElement el : arr) {
            if (el instanceof JsonObject z && hasNumbers(z, "id") && z.get("id").getAsInt() == zoneId) {
                continue;
            }
            updated.add(el);
        }
        JsonObject entry = new JsonObject();
        entry.addProperty("id", zoneId);
        entry.addProperty("name", name != null && !name.isBlank() ? name : ("Zone " + zoneId));
        entry.addProperty("offset_x", offsetX);
        entry.addProperty("offset_z", offsetZ);
        updated.add(entry);

        root.addProperty("version", 1);
        root.add("zones", updated);
        atomicWriteJson(indexPath, root);
    }

    public static void removeZones(Path worldDir, Set<Integer> zoneIds) throws IOException {
        if (worldDir == null || zoneIds == null || zoneIds.isEmpty()) return;
        Path indexPath = worldDir.resolve(ZONES_INDEX_FILE);
        if (!Files.isRegularFile(indexPath)) return;
        JsonObject root = readJsonObject(indexPath);
        if (root == null || !(root.get("zones") instanceof JsonArray existing)) return;

        JsonArray updated = new JsonArray();
        boolean changed = false;
        for (JsonElement el : existing) {
            if (el instanceof JsonObject z && hasNumbers(z, "id") && zoneIds.contains(z.get("id").getAsInt())) {
                changed = true;
                continue;
            }
            updated.add(el);
        }
        if (changed) {
            root.addProperty("version", 1);
            root.add("zones", updated);
            atomicWriteJson(indexPath, root);
        }
    }

    private static String areaKey(JsonObject a) {
        if (!hasNumbers(a, "min_x", "max_x", "min_z", "max_z")) {
            return a.toString();
        }
        return a.get("min_x").getAsInt() + ":" + a.get("max_x").getAsInt() + ":"
                + a.get("min_z").getAsInt() + ":" + a.get("max_z").getAsInt();
    }

    private static JsonObject readJsonObject(Path path) throws IOException {
        try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            JsonElement parsed = JsonParser.parseReader(reader);
            return parsed instanceof JsonObject obj ? obj : null;
        }
    }

    private static void atomicCopy(Path src, Path dst) throws IOException {
        Path tmp = dst.resolveSibling(dst.getFileName() + ".tmp");
        Files.copy(src, tmp, StandardCopyOption.REPLACE_EXISTING);
        Files.move(tmp, dst, StandardCopyOption.REPLACE_EXISTING);
    }

    private static void atomicWriteJson(Path dst, JsonObject json) throws IOException {
        Path tmp = dst.resolveSibling(dst.getFileName() + ".tmp");
        try (Writer writer = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
            GSON.toJson(json, writer);
        }
        Files.move(tmp, dst, StandardCopyOption.REPLACE_EXISTING);
    }

    static boolean allNumbers(JsonArray array, int count) {
        for (int i = 0; i < count; i++) {
            JsonElement el = array.get(i);
            if (el == null || !el.isJsonPrimitive() || !el.getAsJsonPrimitive().isNumber()) {
                return false;
            }
        }
        return true;
    }

    static boolean hasNumbers(JsonObject obj, String... keys) {
        for (String key : keys) {
            JsonElement el = obj.get(key);
            if (el == null || !el.isJsonPrimitive() || !el.getAsJsonPrimitive().isNumber()) {
                return false;
            }
        }
        return true;
    }
}
