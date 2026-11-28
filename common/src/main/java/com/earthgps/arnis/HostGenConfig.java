package com.earthgps.arnis;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

public final class HostGenConfig {
    private static final Logger LOGGER = LoggerFactory.getLogger(HostGenConfig.class);
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public static final String CONFIG_FILE = "earthgps_host.json";
    public static final int DEFAULT_TILE_SIZE = 384;
    public static final int DEFAULT_TIMEOUT_SECONDS = 300;
    public static final int DEFAULT_UPLOAD_LIMIT_KBPS = 8192;
    private static final List<String> KNOWN_BINARIES = List.of(
            "arnis-windows.exe", "arnis.exe", "arnis", "arnis-linux", "arnis-mac-universal");

    private static final class Data {
        String arnisExecutable = "";
        int defaultTileSize = DEFAULT_TILE_SIZE;
        int timeoutSeconds = DEFAULT_TIMEOUT_SECONDS;
        int uploadLimitKBps = DEFAULT_UPLOAD_LIMIT_KBPS;
    }

    private final Path configFile;
    private final Path defaultArnisDir;
    private volatile Data data = new Data();

    public HostGenConfig(Path configDir) {
        this.configFile = configDir.resolve(CONFIG_FILE);
        this.defaultArnisDir = configDir.resolve("earthgps").resolve("arnis");
        initDirectoriesAndLoad();
    }

    private synchronized void initDirectoriesAndLoad() {
        try {
            Files.createDirectories(defaultArnisDir);
        } catch (Exception e) {
            LOGGER.warn("Failed to create Arnis directory {}: {}", defaultArnisDir, e.getMessage());
        }

        if (Files.exists(configFile)) {
            try (Reader reader = Files.newBufferedReader(configFile, StandardCharsets.UTF_8)) {
                Data loaded = GSON.fromJson(reader, Data.class);
                if (loaded != null) {
                    if (loaded.defaultTileSize < 128 || loaded.defaultTileSize > 1024 || loaded.defaultTileSize % 16 != 0) {
                        loaded.defaultTileSize = DEFAULT_TILE_SIZE;
                    }
                    if (loaded.timeoutSeconds < 30) {
                        loaded.timeoutSeconds = DEFAULT_TIMEOUT_SECONDS;
                    }
                    if (loaded.uploadLimitKBps < 128 || loaded.uploadLimitKBps > 32768 || loaded.uploadLimitKBps == 2048) {
                        loaded.uploadLimitKBps = DEFAULT_UPLOAD_LIMIT_KBPS;
                    }
                    if (loaded.arnisExecutable == null) {
                        loaded.arnisExecutable = "";
                    }
                    this.data = loaded;
                    return;
                }
            } catch (Exception e) {
                LOGGER.warn("Failed to read {}: {}", configFile, e.getMessage());
            }
        }
        save();
    }

    public Path defaultArnisDir() {
        return defaultArnisDir;
    }

    public int defaultTileSize() {
        return data.defaultTileSize;
    }

    public int timeoutSeconds() {
        return data.timeoutSeconds;
    }

    public int uploadLimitKBps() {
        return data.uploadLimitKBps;
    }

    public Path resolveExecutable() {
        String configured = data.arnisExecutable;
        if (configured != null && !configured.isBlank()) {
            Path custom = Path.of(configured.trim());
            if (Files.isRegularFile(custom)) {
                return custom.toAbsolutePath().normalize();
            }
        }
        for (String name : KNOWN_BINARIES) {
            Path candidate = defaultArnisDir.resolve(name);
            if (Files.isRegularFile(candidate)) {
                return candidate.toAbsolutePath().normalize();
            }
        }
        return null;
    }

    public boolean isAvailable() {
        return resolveExecutable() != null;
    }

    public synchronized boolean setExecutablePath(String rawPath) {
        if (rawPath == null || rawPath.isBlank()) {
            data.arnisExecutable = "";
            save();
            return true;
        }
        Path path = Path.of(rawPath.trim());
        if (!Files.isRegularFile(path)) {
            return false;
        }
        data.arnisExecutable = path.toAbsolutePath().normalize().toString();
        save();
        return true;
    }

    private synchronized void save() {
        try {
            Files.createDirectories(configFile.getParent());
            try (Writer writer = Files.newBufferedWriter(configFile, StandardCharsets.UTF_8)) {
                GSON.toJson(data, writer);
            }
        } catch (Exception e) {
            LOGGER.warn("Failed to save {}: {}", configFile, e.getMessage());
        }
    }
}
