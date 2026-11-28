package com.earthgps.arnis;

import com.earthgps.game.MatchLobby;
import com.earthgps.i18n.ModMessages;
import com.earthgps.net.GenerationHudPayload;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.BossEvent;
import com.earthgps.platform.EarthGpsServices;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** All mutation and rendering runs on the server thread, including worker callbacks. */
public final class ArnisBossBar {
    enum Outcome { COMPLETE, INCOMPLETE, MAPPING_FAILED, NO_CHANGES, FAILED, CANCELLED }

    private static final class Job {
        final UUID id;
        final String requester;
        final String worker;
        final String label;
        final WorldTileGrid.TileRect worldBounds;
        final GenerationProgress progress = new GenerationProgress();
        final Map<String, ServerBossEvent> bars = new HashMap<>();

        Job(UUID id, String requester, String worker, String label, WorldTileGrid.TileRect worldBounds) {
            this.id = id;
            this.requester = requester;
            this.worker = worker;
            this.label = label;
            this.worldBounds = worldBounds;
        }
    }

    private final ModMessages messages;
    private final Map<UUID, Job> jobs = new LinkedHashMap<>();
    private int ticks;

    ArnisBossBar(ModMessages messages) { this.messages = messages; }

    void start(MinecraftServer server, UUID id, String requester, String worker) {
        start(server, id, requester, worker, requester, null);
    }

    void start(MinecraftServer server, UUID id, String requester, String worker, String label) {
        start(server, id, requester, worker, label, null);
    }

    void start(MinecraftServer server, UUID id, String requester, String worker, String label, WorldTileGrid.TileRect worldBounds) {
        server.execute(() -> {
            if (jobs.containsKey(id)) return;
            Job job = new Job(id, requester, worker, label != null && !label.isBlank() ? label : requester, worldBounds);
            jobs.put(id, job);
            renderAll(server);
        });
    }

    void update(MinecraftServer server, UUID id, GenerationProgress.Stage stage, Integer percent) {
        server.execute(() -> {
            Job job = jobs.get(id);
            if (job == null) return; // A late callback must never resurrect a finished job.
            GenerationProgress.Stage previousStage = job.progress.stage();
            Integer previousPct = job.progress.percent();
            job.progress.update(stage, percent);
            if (previousStage != job.progress.stage() || !java.util.Objects.equals(previousPct, job.progress.percent())) {
                renderAll(server);
            }
        });
    }

    void tick(MinecraftServer server) {
        if (++ticks % 10 == 0 && !jobs.isEmpty()) renderAll(server);
    }

    void finish(MinecraftServer server, UUID id, Outcome outcome, AnvilChunkImporter.ImportResult result, String reason) {
        server.execute(() -> {
            Job job = jobs.remove(id);
            if (job == null) return;
            job.progress.finish();
            removeBars(job);
            renderAll(server);
        });
    }

    public void attachPlayerToAll(ServerPlayer player) {
        if (player == null || player.hasDisconnected()) return;
        if (supportsCustomHud(player)) {
            EarthGpsServices.network().sendToPlayer(player, buildHudPayload());
            return;
        }
        jobs.values().forEach(job -> {
            attachVanillaBar(player, job);
            updateVanillaBars(job);
        });
    }

    public void removePlayer(ServerPlayer player) {
        if (player != null) jobs.values().forEach(job -> job.bars.values().forEach(bar -> bar.removePlayer(player)));
    }

    public void clearOnServer() {
        jobs.values().forEach(ArnisBossBar::removeBars);
        jobs.clear();
    }

    private void renderAll(MinecraftServer server) {
        GenerationHudPayload payload = buildHudPayload();
        boolean anyVanilla = false;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player.hasDisconnected()) continue;
            if (supportsCustomHud(player)) {
                EarthGpsServices.network().sendToPlayer(player, payload);
            } else {
                anyVanilla = true;
                for (Job job : jobs.values()) {
                    attachVanillaBar(player, job);
                }
            }
        }
        if (anyVanilla) {
            jobs.values().forEach(this::updateVanillaBars);
        }
    }

    private GenerationHudPayload buildHudPayload() {
        if (jobs.isEmpty()) return new GenerationHudPayload(List.of());
        List<GenerationHudPayload.JobEntry> entries = new ArrayList<>(jobs.size());
        for (Job job : jobs.values()) {
            String stageKey = job.progress.stage().name().toLowerCase(java.util.Locale.ROOT);
            int pct = job.progress.percent() != null ? job.progress.percent() : -1;
            int elapsed = (int) Math.min(Integer.MAX_VALUE, job.progress.elapsedSeconds());
            WorldTileGrid.TileRect b = job.worldBounds;
            entries.add(new GenerationHudPayload.JobEntry(
                    job.id, job.label, stageKey, pct, elapsed,
                    b != null, b != null ? b.minX() : 0, b != null ? b.maxX() : 0,
                    b != null ? b.minZ() : 0, b != null ? b.maxZ() : 0
            ));
        }
        return new GenerationHudPayload(entries);
    }

    private void updateVanillaBars(Job job) {
        job.bars.forEach((lang, bar) -> {
            String stage = messages.raw(lang, "earthgps.arnis.stage." + job.progress.stage().name().toLowerCase(java.util.Locale.ROOT));
            String percent = job.progress.percent() == null ? "" : " · " + job.progress.percent() + "%";
            bar.setName(messages.text(lang, "earthgps.arnis.feedback.progress", ChatFormatting.WHITE,
                    job.label, stage + percent, GenerationProgress.time(job.progress.elapsedSeconds())));
            bar.setProgress(job.progress.percent() == null ? 0.0f : job.progress.percent() / 100.0f);
        });
    }

    private void attachVanillaBar(ServerPlayer player, Job job) {
        String lang = messages.langOf(player);
        job.bars.forEach((key, bar) -> {
            if (!key.equals(lang) && bar.getPlayers().contains(player)) bar.removePlayer(player);
        });
        ServerBossEvent bar = job.bars.computeIfAbsent(lang, key -> new ServerBossEvent(
                UUID.randomUUID(), Component.empty(), BossEvent.BossBarColor.WHITE, BossEvent.BossBarOverlay.PROGRESS));
        if (!bar.getPlayers().contains(player)) bar.addPlayer(player);
    }

    private static boolean supportsCustomHud(ServerPlayer player) {
        return EarthGpsServices.network().canSendToPlayer(player, GenerationHudPayload.TYPE);
    }

    private static void removeBars(Job job) {
        job.bars.values().forEach(bar -> { bar.removeAllPlayers(); bar.setVisible(false); });
    }
}
