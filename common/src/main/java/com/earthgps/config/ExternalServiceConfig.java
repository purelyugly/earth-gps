package com.earthgps.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;

public final class ExternalServiceConfig {
    public static final String OSM_COPYRIGHT = "https://www.openstreetmap.org/copyright";
    public static final String MAP_FIX = "https://www.openstreetmap.org/fixthemap";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public static final class Settings {
        public String geocoderUrl = "https://nominatim.openstreetmap.org/";
        public boolean automaticAddressQueries = false;
        public String routingUrl = "https://routing.openstreetmap.de/routed-foot/route/v1/driving/";
        public String routingAttribution = "OSRM / FOSSGIS";
        public String routingAttributionUrl = "https://routing.openstreetmap.de/about.html";
        public String tileUrl = "https://tile.openstreetmap.org/{z}/{x}/{y}.png";
        public String tileAttribution = "© OpenStreetMap contributors";
        public String tileAttributionUrl = OSM_COPYRIGHT;
    }

    private final Path path;
    private Settings settings;
    private FileTime modified;

    public ExternalServiceConfig(Path configDir) {
        path = configDir.resolve("earthgps/services.json");
        reload();
    }

    public synchronized Settings current() {
        try {
            if (!Files.getLastModifiedTime(path).equals(modified)) reload();
            return settings;
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read external service configuration: " + path, e);
        }
    }

    public synchronized void reload() {
        try {
            Files.createDirectories(path.getParent());
            if (!Files.exists(path)) Files.writeString(path, GSON.toJson(new Settings()) + "\n");
            Settings next = GSON.fromJson(Files.readString(path), Settings.class);
            if (next == null) throw new IllegalArgumentException("Expected a service configuration object");
            validateUrl(next.geocoderUrl);
            validateUrl(next.routingUrl);
            validateUrl(next.routingAttributionUrl);
            validateUrl(next.tileAttributionUrl);
            validateUrl(next.tileUrl.replace("{z}", "0").replace("{x}", "0").replace("{y}", "0"));
            for (String placeholder : new String[]{"{z}", "{x}", "{y}"}) {
                if (!next.tileUrl.contains(placeholder)) throw new IllegalArgumentException("Missing tile placeholder " + placeholder);
            }
            if (next.routingAttribution == null || next.routingAttribution.isBlank()
                    || next.tileAttribution == null || next.tileAttribution.isBlank()) {
                throw new IllegalArgumentException("Service attribution must not be empty");
            }
            settings = next;
            modified = Files.getLastModifiedTime(path);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot load external service configuration: " + path, e);
        }
    }

    public boolean allowsAutomaticAddresses() {
        Settings s = current();
        return s.automaticAddressQueries && !isPublicNominatim(s.geocoderUrl);
    }

    public String geocoderEndpoint(String operation) {
        return trailingSlash(current().geocoderUrl) + operation;
    }

    public static boolean isPublicNominatim(String url) {
        return "nominatim.openstreetmap.org".equalsIgnoreCase(URI.create(url).getHost());
    }

    public static String trailingSlash(String url) {
        return url.endsWith("/") ? url : url + "/";
    }

    static void validateUrl(String url) {
        URI uri = URI.create(url);
        boolean local = "localhost".equalsIgnoreCase(uri.getHost()) || "127.0.0.1".equals(uri.getHost())
                || "[::1]".equals(uri.getHost());
        if (uri.getHost() == null || uri.getUserInfo() != null || uri.getFragment() != null
                || !("https".equals(uri.getScheme()) || (local && "http".equals(uri.getScheme())))) {
            throw new IllegalArgumentException("Use HTTPS service URLs, or HTTP on localhost: " + url);
        }
    }
}
