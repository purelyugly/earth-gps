package com.earthgps.profile;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Atomic JSON persistence, backup, export, and import for PlayerProfile.
 */
public final class PlayerProfileStore {
    private static final Logger LOGGER = LoggerFactory.getLogger(PlayerProfileStore.class);
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public record ImportOutcome(boolean ok, String messageKey, PlayerProfile profile) {}

    private final Path profilePath;

    public PlayerProfileStore(Path profilePath) {
        this.profilePath = profilePath;
    }

    public Path path() {
        return profilePath;
    }

    public Path directory() {
        return profilePath.getParent();
    }

    public PlayerProfile loadOrCreate(String fallbackDisplayName) {
        PlayerProfile loaded = tryRead(profilePath);
        if (loaded == null) {
            Path backup = backupPath();
            if (Files.isRegularFile(backup)) {
                loaded = tryRead(backup);
                if (loaded != null) {
                    LOGGER.warn("Recovered player profile from backup {}", backup);
                }
            }
        }
        if (loaded == null) {
            loaded = new PlayerProfile();
        }
        loaded.normalize();
        if (fallbackDisplayName != null && !fallbackDisplayName.isBlank()) {
            loaded.displayName = fallbackDisplayName;
        }
        return loaded;
    }

    public boolean save(PlayerProfile profile) {
        if (profile == null) return false;
        profile.normalize();
        Path dir = directory();
        Path tmp = profilePath.resolveSibling(profilePath.getFileName() + ".tmp");
        Path bak = backupPath();
        try {
            if (dir != null) Files.createDirectories(dir);
            try (Writer w = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
                GSON.toJson(profile, w);
            }
            if (Files.isRegularFile(profilePath)) {
                try {
                    Files.copy(profilePath, bak, StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException ignored) {}
            }
            try {
                Files.move(tmp, profilePath, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException e) {
                Files.move(tmp, profilePath, StandardCopyOption.REPLACE_EXISTING);
            }
            return true;
        } catch (Exception e) {
            LOGGER.warn("Failed saving player profile {}: {}", profilePath, e.getMessage());
            try { Files.deleteIfExists(tmp); } catch (IOException ignored) {}
            return false;
        }
    }

    public boolean exportTo(PlayerProfile profile, Path destination) {
        if (profile == null || destination == null) return false;
        profile.normalize();
        try {
            Path parent = destination.getParent();
            if (parent != null) Files.createDirectories(parent);
            try (Writer w = Files.newBufferedWriter(destination, StandardCharsets.UTF_8)) {
                GSON.toJson(profile, w);
            }
            return true;
        } catch (Exception e) {
            LOGGER.warn("Failed exporting player profile to {}: {}", destination, e.getMessage());
            return false;
        }
    }

    public ImportOutcome importFrom(PlayerProfile current, Path source, boolean merge) {
        if (source == null || !Files.isRegularFile(source)) {
            return new ImportOutcome(false, "earthgps.solo.profile.import_invalid", current);
        }
        PlayerProfile incoming = tryRead(source);
        if (incoming == null || incoming.schemaVersion <= 0) {
            return new ImportOutcome(false, "earthgps.solo.profile.import_invalid", current);
        }
        incoming.normalize();
        PlayerProfile result;
        if (merge && current != null) {
            current.mergeFrom(incoming);
            result = current;
        } else {
            if (current != null && !current.displayName.isBlank()) {
                incoming.displayName = current.displayName;
            }
            result = incoming;
        }
        if (!save(result)) {
            return new ImportOutcome(false, "earthgps.solo.profile.save_failed", result);
        }
        return new ImportOutcome(true,
                merge ? "earthgps.solo.profile.import_merged" : "earthgps.solo.profile.import_replaced",
                result);
    }

    private Path backupPath() {
        return profilePath.resolveSibling(profilePath.getFileName() + ".bak");
    }

    private static PlayerProfile tryRead(Path file) {
        if (file == null || !Files.isRegularFile(file)) return null;
        try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            PlayerProfile p = GSON.fromJson(r, PlayerProfile.class);
            if (p == null) return null;
            p.normalize();
            return p;
        } catch (Exception e) {
            LOGGER.warn("Failed reading player profile {}: {}", file, e.getMessage());
            return null;
        }
    }
}
