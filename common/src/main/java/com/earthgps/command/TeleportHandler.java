package com.earthgps.command;

import com.earthgps.EarthGpsContext;
import com.earthgps.config.GeoZone;
import com.earthgps.geo.CoordinateParser;
import com.earthgps.geo.MercatorProjection;
import com.earthgps.geo.RandomLocationService;
import com.earthgps.http.GeoHttpClient;
import com.earthgps.http.NominatimGeocoder;
import com.earthgps.i18n.ModMessages;
import com.earthgps.net.ServerNotifier;
import com.earthgps.net.ToastNotifyPayload.Kind;
import com.earthgps.util.ServerMc;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.util.List;
import java.util.Locale;

public final class TeleportHandler {
    private static final Logger LOGGER = LoggerFactory.getLogger(TeleportHandler.class);
    private static final TicketType TELEPORT_TICKET = new TicketType(200L, TicketType.FLAG_LOADING);

    private final EarthGpsContext ctx;

    public TeleportHandler(EarthGpsContext ctx) {
        this.ctx = ctx;
    }

    public int handleAddressTeleport(CommandSourceStack source, String address) {
        CommandGuard.PlayerWorld pw = ctx.commandGuard().requireOverworldWorld(source);
        if (pw == null) return 0;

        if (ctx.hubService().openHubAndSearchAddress(pw.player(), address)) {
            return 1;
        }

        double[] coords = CoordinateParser.parseLatLon(address);
        if (coords != null) {
            return handleCoordsTeleport(source, coords[0], coords[1], null);
        }

        ModMessages msg = ctx.messages();
        String viewbox = pw.worldInfo().getViewBoxParamForBlock(pw.player().getX(), pw.player().getZ());
        ServerNotifier.notifyOrChatSuccess(source, Kind.TELEPORT, "tp",
                msg.raw(pw.lang(), "earthgps.toast.tp.searching"), address, 3200,
                () -> msg.styled(pw.lang(), "earthgps.command.tp.searching", ChatFormatting.YELLOW, ChatFormatting.WHITE, address), false);

        ctx.httpClient().runAsync(() -> {
            try {
                List<NominatimGeocoder.GeoResult> results = ctx.geocoder().geocode(address, viewbox, pw.lang());
                source.getServer().execute(() -> {
                    if (pw.player().hasDisconnected()) return;
                    if (results.isEmpty()) {
                        ServerNotifier.notifyOrChatFailure(source, Kind.ERROR, "tp",
                                msg.styled(pw.lang(), "earthgps.command.tp.not_found", ChatFormatting.RED, ChatFormatting.WHITE, address));
                        return;
                    }
                    if (results.size() == 1) {
                        NominatimGeocoder.GeoResult single = results.get(0);
                        handleCoordsTeleport(source, single.lat(), single.lon(), single.displayName());
                    } else {
                        sendMultipleMatches(source, pw.lang(), results);
                    }
                });
            } catch (Exception e) {
                String err = GeoHttpClient.safeErrorMessage(e);
                LOGGER.warn("Geocoding failed for '{}': {}", address, err);
                source.getServer().execute(() -> {
                    if (!pw.player().hasDisconnected()) {
                        ServerNotifier.notifyOrChatFailure(source, Kind.ERROR, "tp",
                                msg.text(pw.lang(), "earthgps.command.tp.error", ChatFormatting.RED, err));
                    }
                });
            }
        });
        return 1;
    }

    private void sendMultipleMatches(CommandSourceStack source, String lang, List<NominatimGeocoder.GeoResult> results) {
        ModMessages msg = ctx.messages();
        String header = msg.raw(lang, "earthgps.command.tp.multiple_header", String.valueOf(results.size()));
        String first = results.isEmpty() ? "" : truncate(results.get(0).displayName(), 65);
        if (ServerNotifier.tryToast(source, Kind.INFO, "tp", header, first, 4000)) {
            return;
        }
        source.sendSuccess(() -> msg.styled(lang, "earthgps.command.tp.multiple_header", ChatFormatting.GOLD, ChatFormatting.WHITE,
                String.valueOf(results.size())), false);
        for (int i = 0; i < results.size(); i++) {
            NominatimGeocoder.GeoResult r = results.get(i);
            int index = i + 1;
            String shortName = (r.name() != null && !r.name().isEmpty())
                    ? r.name() : r.displayName().split(",")[0].trim();
            MutableComponent row = Component.literal(" " + index + ". ").withStyle(ChatFormatting.YELLOW)
                    .append(Component.literal(shortName).withStyle(ChatFormatting.GREEN, ChatFormatting.UNDERLINE))
                    .append(Component.literal(" (" + truncate(r.displayName(), 65) + ")").withStyle(ChatFormatting.GRAY));
            row.withStyle(style -> style
                    .withClickEvent(new ClickEvent.RunCommand(
                            String.format(Locale.US, "/gps tpll %.6f %.6f", r.lat(), r.lon())))
                    .withHoverEvent(new HoverEvent.ShowText(
                            msg.text(lang, "earthgps.command.tp.click_to_tp", ChatFormatting.GREEN,
                                    r.displayName(),
                                    String.format(Locale.US, "%.5f", r.lat()),
                                    String.format(Locale.US, "%.5f", r.lon())))));
            source.sendSuccess(() -> row, false);
        }
    }

    public int handleCoordsTeleport(CommandSourceStack source, double lat, double lon, String label) {
        return handleCoordsTeleport(source, lat, lon, label, null, false);
    }

    public int handleCoordsTeleportSilent(CommandSourceStack source, double lat, double lon, String label) {
        return handleCoordsTeleport(source, lat, lon, label, null, true);
    }

    private int handleCoordsTeleport(
            CommandSourceStack source, double lat, double lon, String label, String customSuccessKey, boolean silent
    ) {
        CommandGuard.PlayerWorld pw = ctx.commandGuard().requireOverworldWorld(source);
        if (pw == null) return 0;

        ModMessages msg = ctx.messages();
        GeoZone zone = pw.worldInfo().zoneForGps(lat, lon);
        MercatorProjection.BlockPos2D mcCoords = zone != null ? zone.toWorldBlock(lat, lon) : null;
        if (zone == null || !zone.isInsideWorldBlocks(mcCoords.x(), mcCoords.z())) {
            String coordQuery = String.format(Locale.US, "%.5f, %.5f", lat, lon);
            if (ctx.hubService().openHubAndSearchAddress(pw.player(), coordQuery)) {
                return 1;
            }
            if (mcCoords != null) {
                ServerNotifier.notifyOrChatFailure(source, Kind.ERROR, "tp",
                        msg.styled(pw.lang(), "earthgps.command.tp.out_of_bounds", ChatFormatting.RED, ChatFormatting.WHITE,
                                String.valueOf(mcCoords.x()), String.valueOf(mcCoords.z())));
            } else {
                ServerNotifier.notifyOrChatFailure(source, Kind.ERROR, "tp",
                        msg.styled(pw.lang(), "earthgps.command.tp.outside_zones", ChatFormatting.RED, ChatFormatting.WHITE,
                                String.format(Locale.US, "%.4f", lat), String.format(Locale.US, "%.4f", lon)));
            }
            sendGenerateOfferIfAvailable(source, pw.lang(), lat, lon, label);
            return 0;
        }

        MinecraftServer server = source.getServer();
        ServerPlayer player = pw.player();
        ServerLevel level = player.level();
        int chunkX = mcCoords.x() >> 4;
        int chunkZ = mcCoords.z() >> 4;
        String displayName = (label != null && !label.isEmpty())
                ? label : String.format(Locale.US, "%.5f, %.5f", lat, lon);

        if (level.getChunkSource().getChunkNow(chunkX, chunkZ) != null) {
            performSafeTeleport(source, player, level, mcCoords.x(), mcCoords.z(), lat, lon, displayName, customSuccessKey, pw.lang(), silent);
            return 1;
        }

        if (!silent) {
            ServerNotifier.notifyOrChatSuccess(source, Kind.TELEPORT, "tp",
                    msg.raw(pw.lang(), "earthgps.toast.tp.loading"), displayName, 4000,
                    () -> msg.text(pw.lang(), "earthgps.command.tp.loading", ChatFormatting.YELLOW), false);
        }
        ChunkPos chunkPos = new ChunkPos(chunkX, chunkZ);
        level.getChunkSource().addTicketWithRadius(TELEPORT_TICKET, chunkPos, 1);
        level.getChunkSource().getChunkFuture(chunkX, chunkZ, ChunkStatus.FULL, true)
                .whenCompleteAsync((chunkResult, err) -> {
                    try {
                        if (player.hasDisconnected() || !player.isAlive() || player.level().dimension() != Level.OVERWORLD) {
                            return;
                        }
                        if (err != null || chunkResult == null || !chunkResult.isSuccess()) {
                            String reason = err != null
                                    ? GeoHttpClient.safeErrorMessage(err)
                                    : (chunkResult != null ? chunkResult.getError() : "unknown");
                            ServerNotifier.notifyOrChatFailure(source, Kind.ERROR, "tp",
                                    msg.text(pw.lang(), "earthgps.command.tp.chunk_failed", ChatFormatting.RED, reason));
                            return;
                        }
                        performSafeTeleport(source, player, level, mcCoords.x(), mcCoords.z(), lat, lon, displayName, customSuccessKey, pw.lang(), silent);
                    } finally {
                        level.getChunkSource().removeTicketWithRadius(TELEPORT_TICKET, chunkPos, 1);
                    }
                }, server);

        return 1;
    }

    public int handleRandomLocation(CommandSourceStack source) {
        CommandGuard.PlayerWorld pw = ctx.commandGuard().requireOverworldWorld(source);
        if (pw == null) return 0;

        RandomLocationService.RandomSpot spot = ctx.randomLocations().pickRandom(pw.worldInfo());
        if (spot == null) {
            ServerNotifier.notifyOrChatFailure(source, Kind.ERROR, "tp",
                    ctx.messages().text(pw.lang(), "earthgps.command.no_config", ChatFormatting.RED));
            return 0;
        }

        String label = ctx.messages().raw(pw.lang(), "earthgps.random.label");
        if (ServerMc.hasOp(source)) {
            return handleCoordsTeleport(source, spot.lat(), spot.lon(), label, "earthgps.random.teleported", false);
        }

        ServerNotifier.notifyOrChatSuccess(source, Kind.ROUTE, "route",
                ctx.messages().raw(pw.lang(), "earthgps.toast.tp.random_searching"), "", 3200,
                () -> ctx.messages().text(pw.lang(), "earthgps.random.routing", ChatFormatting.YELLOW), false);
        return ctx.navCommands().handleRouteCoords(source, spot.lat(), spot.lon(), label);
    }

    public int handlePos(CommandSourceStack source) {
        CommandGuard.PlayerWorld pw = ctx.commandGuard().requireOverworldWorld(source);
        if (pw == null) return 0;

        ModMessages msg = ctx.messages();
        ServerPlayer player = pw.player();
        double x = player.getX();
        double z = player.getZ();

        MercatorProjection.GpsCoords gps = pw.worldInfo().toGpsAtWorld(x, z);
        String gpsLine = String.format(Locale.US, "%.5f, %.5f", gps.lat(), gps.lon());
        boolean modded = ServerNotifier.tryToast(source, Kind.INFO, "pos", gpsLine, "", 4000);
        if (!modded) {
            source.sendSuccess(() -> msg.text(pw.lang(), "earthgps.command.pos.header", ChatFormatting.GOLD), false);
            source.sendSuccess(() -> msg.styled(pw.lang(), "earthgps.command.pos.gps", ChatFormatting.GRAY, ChatFormatting.WHITE,
                    String.format(Locale.US, "%.6f", gps.lat()), String.format(Locale.US, "%.6f", gps.lon())), false);
        }

        ctx.httpClient().runAsync(() -> {
            NominatimGeocoder.ReverseResult reverse = ctx.geocoder().reverse(gps.lat(), gps.lon(), pw.lang());
            source.getServer().execute(() -> {
                if (player.hasDisconnected()) return;
                String addr = (reverse != null && reverse.displayName() != null) ? reverse.displayName().trim() : "";
                if (ServerNotifier.send(player, Kind.INFO, "pos", gpsLine, addr, 4500)) {
                    return;
                }
                if (!addr.isEmpty()) {
                    source.sendSuccess(() -> msg.styled(pw.lang(), "earthgps.command.pos.address",
                            ChatFormatting.YELLOW, ChatFormatting.WHITE, addr), false);
                }
                String osmUrl = String.format(Locale.US, "https://www.openstreetmap.org/#map=18/%.6f/%.6f", gps.lat(), gps.lon());
                MutableComponent osmLink = msg.text(pw.lang(), "earthgps.command.pos.osm_link", ChatFormatting.AQUA)
                        .withStyle(style -> style
                                .withUnderlined(true)
                                .withClickEvent(new ClickEvent.OpenUrl(URI.create(osmUrl)))
                                .withHoverEvent(new HoverEvent.ShowText(Component.literal(osmUrl))));
                source.sendSuccess(() -> osmLink, false);
            });
        });
        return 1;
    }

    private void performSafeTeleport(
            CommandSourceStack source,
            ServerPlayer player,
            ServerLevel level,
            int x,
            int z,
            double lat,
            double lon,
            String displayName,
            String customSuccessKey,
            String lang,
            boolean silent
    ) {
        BlockPos landing = findSafeLandingPos(level, x, z);
        if (landing == null) {
            ServerNotifier.notifyOrChatFailure(source, Kind.ERROR, "tp",
                    ctx.messages().styled(lang, "earthgps.command.tp.out_of_bounds", ChatFormatting.RED, ChatFormatting.WHITE,
                            String.valueOf(x), String.valueOf(z)));
            sendGenerateOfferIfAvailable(source, lang, lat, lon, displayName);
            return;
        }
        player.fallDistance = 0.0f;
        ServerMc.teleport(player, level, landing.getX() + 0.5, landing.getY(), landing.getZ() + 0.5, player.getYRot(), player.getXRot());
        if (!silent) {
            if (customSuccessKey != null) {
                String toastTitle = "earthgps.random.teleported".equals(customSuccessKey)
                        ? ctx.messages().raw(lang, "earthgps.toast.tp.random_arrived")
                        : ctx.messages().raw(lang, customSuccessKey);
                ServerNotifier.notifyOrChatSuccess(source, Kind.SUCCESS, "tp",
                        toastTitle, "", 3200,
                        () -> ctx.messages().text(lang, customSuccessKey, ChatFormatting.GREEN), false);
            } else {
                ServerNotifier.notifyOrChatSuccess(source, Kind.SUCCESS, "tp",
                        ctx.messages().raw(lang, "earthgps.toast.tp.arrived"), displayName, 3200,
                        () -> ctx.messages().styled(lang, "earthgps.command.tp.success", ChatFormatting.GREEN, ChatFormatting.WHITE,
                                displayName), false);
            }
        }
    }

    private static BlockPos findSafeLandingPos(ServerLevel level, int x, int z) {
        BlockPos dry = findDryLandingPos(level, x, z);
        if (dry != null) return dry;
        int surfaceY = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
        if (surfaceY <= level.getMinY()) return null;
        int clampedY = Math.clamp(surfaceY, level.getMinY() + 1, level.getMaxY() - 2);
        return new BlockPos(x, clampedY, z);
    }

    public static BlockPos findDryLandingPos(ServerLevel level, int x, int z) {
        BlockPos direct = findDrySurfaceAt(level, x, z);
        if (direct != null) return direct;

        for (int r = 1; r <= 4; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.abs(dx) != r && Math.abs(dz) != r) continue;
                    int nx = x + dx;
                    int nz = z + dz;
                    if (level.getChunkSource().getChunkNow(nx >> 4, nz >> 4) == null) continue;
                    BlockPos candidate = findDrySurfaceAt(level, nx, nz);
                    if (candidate != null) return candidate;
                }
            }
        }

        return null;
    }

    private static BlockPos findDrySurfaceAt(ServerLevel level, int x, int z) {
        int surfaceY = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
        if (surfaceY <= level.getMinY()) return null;

        int maxY = level.getMaxY() - 2;
        int y = Math.clamp(surfaceY, level.getMinY() + 1, maxY);
        while (y < maxY) {
            BlockPos feetPos = new BlockPos(x, y, z);
            BlockPos belowPos = feetPos.below();
            BlockPos headPos = feetPos.above();
            BlockState below = level.getBlockState(belowPos);
            BlockState feet = level.getBlockState(feetPos);
            BlockState head = level.getBlockState(headPos);

            boolean safeBelow = !below.getCollisionShape(level, belowPos).isEmpty() && below.getFluidState().isEmpty();
            boolean clearSpace = feet.getCollisionShape(level, feetPos).isEmpty() && feet.getFluidState().isEmpty()
                    && head.getCollisionShape(level, headPos).isEmpty() && head.getFluidState().isEmpty();
            if (safeBelow && clearSpace) {
                return feetPos;
            }
            if (!below.getFluidState().isEmpty()) {
                return null;
            }
            y++;
        }
        return null;
    }

    private void sendGenerateOfferIfAvailable(CommandSourceStack source, String lang, double lat, double lon, String label) {
        if (!ctx.arnisService().hasAnyWorkerAvailable() || !ServerMc.hasOp(source)) return;
        if (source.getEntity() instanceof ServerPlayer sp && com.earthgps.net.EarthGpsNetworking.canSendToast(sp)) {
            return;
        }
        ModMessages msg = ctx.messages();
        int tile = ctx.hostGenConfig().defaultTileSize();
        String sizeLabel = tile + "x" + tile;
        String safeLabel = sanitizeCmdLabel(label);
        String cmd = safeLabel.isEmpty()
                ? String.format(Locale.US, "/gpsadmin tpgen %.6f %.6f", lat, lon)
                : String.format(Locale.US, "/gpsadmin tpgen %.6f %.6f %s", lat, lon, safeLabel);
        MutableComponent btn = msg.text(lang, "earthgps.arnis.btn_tpgen", ChatFormatting.AQUA, sizeLabel)
                .withStyle(s -> s.withUnderlined(true)
                        .withClickEvent(new ClickEvent.RunCommand(cmd))
                        .withHoverEvent(new HoverEvent.ShowText(
                                msg.text(lang, "earthgps.arnis.btn_tpgen_hover", ChatFormatting.GRAY, sizeLabel))));
        source.sendSuccess(() -> btn, false);
    }

    private static String sanitizeCmdLabel(String label) {
        if (label == null || label.isBlank()) return "";
        String firstPart = label.split(",")[0].replace('\n', ' ').replace('\r', ' ').trim();
        return firstPart.length() > 40 ? firstPart.substring(0, 40).trim() : firstPart;
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max - 3) + "...";
    }
}
