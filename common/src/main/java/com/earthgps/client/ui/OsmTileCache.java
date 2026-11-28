package com.earthgps.client.ui;

import com.earthgps.platform.EarthGpsServices;
import com.earthgps.http.GeoHttpClient;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

final class OsmTileCache {
    record Tile(int zoom, int x, int y) {}
    private record Stored(long expires, String etag, String modified, byte[] bytes) {}
    private record Entry(Identifier texture, long retryAt) {}

    private static final int MAX_BYTES = 1024 * 1024;
    private static final int MAX_TEXTURES = 256;
    private static final int MAX_IN_FLIGHT = 12;
    private static final long WEEK = Duration.ofDays(7).toMillis();
    private static final long RETRY = Duration.ofMinutes(1).toMillis();
    private static final Entry LOADING = new Entry(null, Long.MAX_VALUE);
    private static final Identifier RAW_FALLBACK = Identifier.fromNamespaceAndPath(
            "earthgps", "textures/gui/solo_world.png");
    private static final Identifier RAW_FALLBACK_DARK = Identifier.fromNamespaceAndPath(
            "earthgps", "textures/gui/solo_world_dark.png");
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(6)).build();
    private static final Map<Tile, Entry> CACHE = new LinkedHashMap<>(64, 0.75f, true);
    private static final AtomicInteger SEQ = new AtomicInteger(1);
    private static int inFlight;
    private static long requestsPausedUntil;
    private static boolean activeDark = ClientUiConfig.darkMap();
    private static int themeEpoch = 0;
    private static String activeTileUrl = "";

    private OsmTileCache() {}

    static void syncTheme(boolean dark) {
        String provider = ClientMapServices.current().tileUrl;
        if (dark == activeDark && provider.equals(activeTileUrl)) return;
        activeTileUrl = provider;
        activeDark = dark;
        themeEpoch++;
        Minecraft mc = Minecraft.getInstance();
        for (Entry entry : CACHE.values()) {
            if (entry != null && entry.texture() != null && mc != null && mc.getTextureManager() != null) {
                mc.getTextureManager().release(entry.texture());
            }
        }
        CACHE.clear();
    }

    static Identifier cachedTexture(Tile tile) {
        Entry entry = CACHE.get(tile);
        return entry != null ? entry.texture() : null;
    }

    static Identifier fallbackWorldTexture(boolean dark) {
        return dark ? RAW_FALLBACK_DARK : RAW_FALLBACK;
    }

    static Identifier texture(Tile tile) {
        long now = System.currentTimeMillis();
        Entry entry = CACHE.get(tile);
        if (entry != null && (entry.texture() != null || now < entry.retryAt())) return entry.texture();
        if (inFlight >= MAX_IN_FLIGHT) return null;
        boolean allowNetwork = now >= requestsPausedUntil;
        boolean darkSnapshot = activeDark;
        int epochSnapshot = themeEpoch;
        String providerSnapshot = activeTileUrl;
        CACHE.put(tile, LOADING);
        inFlight++;
        Thread.ofVirtual().name("earthgps-osm-tile").start(() -> load(tile, allowNetwork, darkSnapshot, epochSnapshot, providerSnapshot));
        return null;
    }

    private static void load(Tile tile, boolean allowNetwork, boolean darkSnapshot, int epochSnapshot, String provider) {
        Path file = EarthGpsServices.platform().gameDir().resolve("earthgps-cache/osm/" + ClientMapServices.cacheKey(provider))
                .resolve(Integer.toString(tile.zoom())).resolve(tile.x() + "-" + tile.y() + ".tile");
        NativeImage image = null;
        long pauseUntil = 0;
        try {
            Stored cached = read(file);
            long now = System.currentTimeMillis();
            if (cached != null && cached.expires() > now) {
                try {
                    image = decode(cached.bytes(), darkSnapshot);
                } catch (IOException error) {
                    cached = null;
                }
            }
            if (image == null && allowNetwork) {
                URI uri = URI.create(provider.replace("{z}", Integer.toString(tile.zoom()))
                        .replace("{x}", Integer.toString(tile.x())).replace("{y}", Integer.toString(tile.y())));
                var request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(10))
                        .header("User-Agent", GeoHttpClient.USER_AGENT);
                if (cached != null && !cached.etag().isEmpty()) request.header("If-None-Match", cached.etag());
                if (cached != null && !cached.modified().isEmpty()) request.header("If-Modified-Since", cached.modified());
                HttpResponse<byte[]> response = HTTP.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
                int status = response.statusCode();
                if (status == 403 || status == 429 || status == 503) {
                    pauseUntil = retryAfter(response.headers(), now);
                } else if (status == 200 || (status == 304 && cached != null)) {
                    boolean unchanged = status == 304;
                    byte[] bytes = unchanged ? cached.bytes() : response.body();
                    image = decode(bytes, darkSnapshot);
                    HttpHeaders headers = response.headers();
                    if (!directive(headers, "no-store")) {
                        write(file, new Stored(expiration(headers, now),
                                headers.firstValue("ETag").orElse(unchanged ? cached.etag() : ""),
                                headers.firstValue("Last-Modified").orElse(unchanged ? cached.modified() : ""), bytes));
                    } else {
                        Files.deleteIfExists(file);
                    }
                }
            }
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
        } catch (IOException | RuntimeException error) {
            EarthGpsServices.LOGGER.debug("Could not load map tile {}: {}", tile, error.getMessage());
        }
        NativeImage ready = image;
        long pausedUntil = pauseUntil;
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> complete(mc, tile, ready, pausedUntil, epochSnapshot));
    }

    private static void complete(Minecraft mc, Tile tile, NativeImage image, long pauseUntil, int epochSnapshot) {
        inFlight = Math.max(0, inFlight - 1);
        requestsPausedUntil = Math.max(requestsPausedUntil, pauseUntil);
        if (epochSnapshot != themeEpoch) {
            if (image != null) image.close();
            return;
        }
        if (image == null) {
            CACHE.put(tile, new Entry(null, Math.max(System.currentTimeMillis() + RETRY, pauseUntil)));
        } else {
            Identifier id = Identifier.fromNamespaceAndPath("earthgps", "dynamic/osm_" + SEQ.getAndIncrement());
            mc.getTextureManager().register(id, new DynamicTexture(id::toString, image));
            CACHE.put(tile, new Entry(id, 0));
        }
        var iterator = CACHE.entrySet().iterator();
        while (CACHE.size() > MAX_TEXTURES && iterator.hasNext()) {
            Entry entry = iterator.next().getValue();
            if (entry == LOADING) continue;
            if (entry.texture() != null) mc.getTextureManager().release(entry.texture());
            iterator.remove();
        }
    }

    private static NativeImage decode(byte[] bytes, boolean dark) throws IOException {
        if (bytes.length == 0 || bytes.length > MAX_BYTES) throw new IOException("Invalid tile size");
        NativeImage image = NativeImage.read(bytes);
        if (image.getWidth() == 256 && image.getHeight() == 256) {
            OsmTileGrading.applyInPlace(image, dark);
            return image;
        }
        image.close();
        throw new IOException("Unexpected tile dimensions");
    }

    private static Stored read(Path file) {
        try (var input = new DataInputStream(Files.newInputStream(file))) {
            return new Stored(input.readLong(), input.readUTF(), input.readUTF(), input.readNBytes(MAX_BYTES + 1));
        } catch (IOException error) {
            return null;
        }
    }

    private static void write(Path file, Stored stored) throws IOException {
        Files.createDirectories(file.getParent());
        Path pending = Files.createTempFile(file.getParent(), "tile-", ".tmp");
        try {
            try (var output = new DataOutputStream(Files.newOutputStream(pending))) {
                output.writeLong(stored.expires());
                output.writeUTF(stored.etag());
                output.writeUTF(stored.modified());
                output.write(stored.bytes());
            }
            Files.move(pending, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(pending);
        }
    }

    private static boolean directive(HttpHeaders headers, String name) {
        return headers.allValues("Cache-Control").stream()
                .flatMap(value -> java.util.Arrays.stream(value.toLowerCase(Locale.ROOT).split(",")))
                .map(String::trim).anyMatch(value -> value.equals(name) || value.startsWith(name + "="));
    }

    private static long expiration(HttpHeaders headers, long now) {
        if (directive(headers, "no-cache")) return now;
        for (String value : headers.allValues("Cache-Control")) {
            for (String part : value.toLowerCase(Locale.ROOT).split(",")) {
                String item = part.trim();
                if (item.startsWith("max-age=")) {
                    try {
                        long age = headers.firstValueAsLong("Age").orElse(0);
                        long ttl = Math.clamp(Long.parseLong(item.substring(8).replace("\"", "")) - age, 0, 315_360_000);
                        return now + ttl * 1000;
                    } catch (NumberFormatException ignored) {
                        break;
                    }
                }
            }
        }
        return headers.firstValue("Expires").map(value -> parseDate(value, now + WEEK)).orElse(now + WEEK);
    }

    private static long retryAfter(HttpHeaders headers, long now) {
        String value = headers.firstValue("Retry-After").orElse("");
        try {
            return now + Math.clamp(Long.parseLong(value), 60, 86_400) * 1000;
        } catch (NumberFormatException ignored) {
            return Math.max(now + RETRY, parseDate(value, now + RETRY));
        }
    }

    private static long parseDate(String value, long fallback) {
        try {
            return ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli();
        } catch (DateTimeParseException ignored) {
            return fallback;
        }
    }
}
