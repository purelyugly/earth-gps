package com.earthgps.bookmark;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.Reader;
import java.io.Writer;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

public final class BookmarkManager {
    private static final Logger LOGGER = LoggerFactory.getLogger(BookmarkManager.class);
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Type STORE_TYPE = new TypeToken<Map<String, List<Bookmark>>>() {}.getType();

    public static final String BOOKMARKS_FILE = "earthgps_bookmarks.json";
    public static final int MAX_BOOKMARKS_PER_PLAYER = 18;

    public record Bookmark(String name, int x, int z, double lat, double lon, String address) {}

    public enum AddResult {
        ADDED,
        UPDATED,
        LIMIT_REACHED
    }

    private Path loadedWorldDir;
    private Map<String, List<Bookmark>> store = new LinkedHashMap<>();

    public synchronized List<Bookmark> list(MinecraftServer server, UUID playerUuid) {
        if (server == null || playerUuid == null) return List.of();
        return listAt(server.getWorldPath(LevelResource.ROOT), playerUuid);
    }

    public synchronized List<Bookmark> listAt(Path worldDir, UUID playerUuid) {
        ensureLoaded(worldDir);
        List<Bookmark> list = store.get(playerUuid.toString());
        return list == null ? List.of() : List.copyOf(list);
    }

    public synchronized AddResult add(MinecraftServer server, UUID playerUuid, Bookmark bookmark) {
        if (server == null || playerUuid == null || bookmark == null) return AddResult.LIMIT_REACHED;
        return addAt(server.getWorldPath(LevelResource.ROOT), playerUuid, bookmark);
    }

    public synchronized AddResult addAt(Path worldDir, UUID playerUuid, Bookmark bookmark) {
        ensureLoaded(worldDir);
        String key = playerUuid.toString();
        List<Bookmark> list = store.computeIfAbsent(key, k -> new ArrayList<>());

        String normalized = bookmark.name().trim().toLowerCase(Locale.ROOT);
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).name().trim().toLowerCase(Locale.ROOT).equals(normalized)) {
                list.set(i, bookmark);
                persist(worldDir);
                return AddResult.UPDATED;
            }
        }

        if (list.size() >= MAX_BOOKMARKS_PER_PLAYER) {
            return AddResult.LIMIT_REACHED;
        }
        list.add(bookmark);
        persist(worldDir);
        return AddResult.ADDED;
    }

    public synchronized boolean remove(MinecraftServer server, UUID playerUuid, String name) {
        if (server == null || playerUuid == null || name == null) return false;
        return removeAt(server.getWorldPath(LevelResource.ROOT), playerUuid, name);
    }

    public synchronized boolean removeAt(Path worldDir, UUID playerUuid, String name) {
        ensureLoaded(worldDir);
        List<Bookmark> list = store.get(playerUuid.toString());
        if (list == null || list.isEmpty()) return false;

        String normalized = name.trim().toLowerCase(Locale.ROOT);
        boolean removed = list.removeIf(b -> b.name().trim().toLowerCase(Locale.ROOT).equals(normalized));
        if (removed) {
            persist(worldDir);
        }
        return removed;
    }

    public synchronized void clearCache() {
        loadedWorldDir = null;
        store = new LinkedHashMap<>();
    }

    private void ensureLoaded(Path rawWorldDir) {
        Path worldDir = rawWorldDir.toAbsolutePath().normalize();
        if (worldDir.equals(loadedWorldDir)) return;

        loadedWorldDir = worldDir;
        store = new LinkedHashMap<>();
        Path file = worldDir.resolve(BOOKMARKS_FILE);
        if (!Files.exists(file)) return;

        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            Map<String, List<Bookmark>> loaded = GSON.fromJson(reader, STORE_TYPE);
            if (loaded != null) {
                for (Map.Entry<String, List<Bookmark>> entry : loaded.entrySet()) {
                    if (entry.getKey() != null && entry.getValue() != null) {
                        store.put(entry.getKey(), new ArrayList<>(entry.getValue()));
                    }
                }
            }
        } catch (Exception e) {
            LOGGER.warn("Failed to load bookmarks from {}: {}", file, e.getMessage());
        }
    }

    private void persist(Path rawWorldDir) {
        Path worldDir = rawWorldDir.toAbsolutePath().normalize();
        Path target = worldDir.resolve(BOOKMARKS_FILE);
        Path tmp = target.resolveSibling(BOOKMARKS_FILE + ".tmp");
        try {
            Files.createDirectories(worldDir);
            try (Writer writer = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
                GSON.toJson(store, writer);
            }
            try {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (Exception e) {
            LOGGER.warn("Failed to save bookmarks to {}: {}", target, e.getMessage());
            try {
                Files.deleteIfExists(tmp);
            } catch (Exception ignored) {
            }
        }
    }
}
