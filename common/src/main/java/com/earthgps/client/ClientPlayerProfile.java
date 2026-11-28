package com.earthgps.client;

import com.earthgps.net.SoloRoundPayloads.GameMode;
import com.earthgps.net.SoloRoundPayloads.LocationPool;
import com.earthgps.net.SoloRoundPayloads.RoundResult;
import com.earthgps.profile.PlayerProfile;
import com.earthgps.profile.PlayerProfileStore;
import com.earthgps.platform.EarthGpsServices;
import com.mojang.blaze3d.Blaze3D;
import net.minecraft.client.Minecraft;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.function.Consumer;

/**
 * Client-side facade for the local player's out-of-world career profile in config/earthgps/player_profile.json.
 */
public final class ClientPlayerProfile {
    private static PlayerProfileStore store;
    private static PlayerProfile profile;

    private ClientPlayerProfile() {}

    public static synchronized PlayerProfile get() {
        ensureLoaded();
        var mc = Minecraft.getInstance();
        if (mc != null && mc.getUser() != null) {
            String name = mc.getUser().getName();
            if (name != null && !name.isBlank() && !name.equals(profile.displayName)) {
                profile.displayName = name;
            }
        }
        return profile;
    }

    public static synchronized void recordRound(GameMode mode, RoundResult result) {
        if (result == null) return;
        PlayerProfile p = get();
        p.recordRound(
                mode == null ? GameMode.CLASSIC.name() : mode.name(),
                result.countryCode(),
                result.hasGuess(),
                result.countryCorrect(),
                result.points(),
                result.meters(),
                result.elapsedSeconds(),
                result.bonusPearl(),
                result.expanded());
        store.save(p);
        MpClientState.uploadLocalProfile();
    }

    public static synchronized void recordMatchEnd(GameMode mode, LocationPool pool, int rounds, int totalScore, int streak, String outcome) {
        PlayerProfile p = get();
        p.recordMatchEnd(
                mode == null ? GameMode.CLASSIC.name() : mode.name(),
                pool == null ? LocationPool.WORLD.name() : pool.name(),
                rounds,
                totalScore,
                streak,
                outcome);
        store.save(p);
        MpClientState.uploadLocalProfile();
    }

    public static void openProfileFolder() {
        ensureLoaded();
        Path dir = store.directory();
        if (dir == null) return;
        try {
            Files.createDirectories(dir);
            Blaze3D.openPath(dir);
        } catch (Exception ignored) {}
    }

    public static void exportWithDialog(Consumer<String> onMessageKey) {
        ensureLoaded();
        Path dir = store.directory();
        String defaultFile = (dir != null ? dir.resolve("earthgps-profile-" + LocalDate.now() + ".json").toString()
                : ("earthgps-profile-" + LocalDate.now() + ".json"));

        NativeFileDialog.showSaveFile(defaultFile, "EarthGPS Profile (*.json)", "json", picked -> {
            if (picked == null || picked.isBlank()) return;
            Thread.ofVirtual().name("earthgps-profile-export").start(() -> {
                Path dst = Path.of(picked.trim());
                boolean ok;
                synchronized (ClientPlayerProfile.class) {
                    ok = store.exportTo(get(), dst);
                }
                String key = ok ? "earthgps.solo.profile.export_ok" : "earthgps.solo.profile.save_failed";
                Minecraft.getInstance().execute(() -> {
                    if (onMessageKey != null) onMessageKey.accept(key);
                });
            });
        });
    }

    public static void importWithDialog(boolean merge, Consumer<String> onMessageKey) {
        ensureLoaded();
        Path dir = store.directory();
        String defaultPath = dir != null ? (dir.toString() + java.io.File.separator) : "";

        NativeFileDialog.showOpenFile(defaultPath, "EarthGPS Profile (*.json)", "json", picked -> {
            if (picked == null || picked.isBlank()) return;
            Thread.ofVirtual().name("earthgps-profile-import").start(() -> {
                Path src = Path.of(picked.trim());
                PlayerProfileStore.ImportOutcome outcome;
                synchronized (ClientPlayerProfile.class) {
                    outcome = store.importFrom(get(), src, merge);
                    if (outcome.ok()) {
                        profile = outcome.profile();
                    }
                }
                Minecraft.getInstance().execute(() -> {
                    if (outcome.ok()) MpClientState.uploadLocalProfile();
                    if (onMessageKey != null) onMessageKey.accept(outcome.messageKey());
                });
            });
        });
    }

    private static synchronized void ensureLoaded() {
        if (store == null) {
            Path path = EarthGpsServices.platform().configDir().resolve("earthgps").resolve("player_profile.json");
            store = new PlayerProfileStore(path);
        }
        if (profile == null) {
            var mc = Minecraft.getInstance();
            String name = (mc != null && mc.getUser() != null) ? mc.getUser().getName() : "";
            profile = store.loadOrCreate(name);
        }
    }
}
