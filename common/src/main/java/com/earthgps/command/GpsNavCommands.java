package com.earthgps.command;

import com.earthgps.EarthGpsContext;
import com.earthgps.config.GeoZone;
import com.earthgps.geo.CoordinateParser;
import com.earthgps.geo.DistanceCalculator;
import com.earthgps.geo.MercatorProjection;
import com.earthgps.http.GeoHttpClient;
import com.earthgps.http.NominatimGeocoder;
import com.earthgps.i18n.ModMessages;
import com.earthgps.nav.RoutingService;
import com.earthgps.net.ServerNotifier;
import com.earthgps.net.ToastNotifyPayload.Kind;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Locale;

public final class GpsNavCommands {
    private static final Logger LOGGER = LoggerFactory.getLogger(GpsNavCommands.class);

    private final EarthGpsContext ctx;

    public GpsNavCommands(EarthGpsContext ctx) {
        this.ctx = ctx;
    }

    public int handleRouteAddress(CommandSourceStack source, String address) {
        CommandGuard.PlayerWorld pw = ctx.commandGuard().requireOverworldWorld(source);
        if (pw == null) return 0;

        if (ctx.hubService().openHubAndSearchAddress(pw.player(), address)) {
            return 1;
        }

        double[] coords = CoordinateParser.parseLatLon(address);
        if (coords != null) {
            return handleRouteCoords(source, coords[0], coords[1]);
        }

        ModMessages msg = ctx.messages();
        GeoZone zone = pw.worldInfo().zoneForBlock(pw.player().getX(), pw.player().getZ());
        String viewbox = zone.viewBoxParam();
        MercatorProjection.GpsCoords startGps = zone.toGps(pw.player().getX(), pw.player().getZ());
        ServerNotifier.notifyOrChatSuccess(source, Kind.ROUTE, "route",
                msg.raw(pw.lang(), "earthgps.toast.route.searching"), address, 3200,
                () -> msg.styled(pw.lang(), "earthgps.command.route.searching",
                        ChatFormatting.YELLOW, ChatFormatting.WHITE, address), false);

        ctx.httpClient().runAsync(() -> {
            try {
                List<NominatimGeocoder.GeoResult> results = ctx.geocoder().geocode(address, viewbox, pw.lang());
                if (results.isEmpty()) {
                    source.getServer().execute(() -> {
                        if (!pw.player().hasDisconnected()) {
                            ServerNotifier.notifyOrChatFailure(source, Kind.ERROR, "route",
                                    msg.styled(pw.lang(), "earthgps.command.tp.not_found",
                                            ChatFormatting.RED, ChatFormatting.WHITE, address));
                        }
                    });
                    return;
                }
                NominatimGeocoder.GeoResult dest = results.get(0);
                RoutingService.ActiveRoute route = ctx.routingService().calculateRoute(
                        zone, startGps.lat(), startGps.lon(), dest.lat(), dest.lon(), dest.name());
                source.getServer().execute(() -> finishRouteStart(source, pw.player(), route, dest.name(), pw.lang()));
            } catch (Exception e) {
                String err = GeoHttpClient.safeErrorMessage(e);
                LOGGER.warn("Route calculation failed for '{}': {}", address, err);
                source.getServer().execute(() -> {
                    if (!pw.player().hasDisconnected()) {
                        ServerNotifier.notifyOrChatFailure(source, Kind.ERROR, "route",
                                msg.text(pw.lang(), "earthgps.command.route.error", ChatFormatting.RED, err));
                    }
                });
            }
        });
        return 1;
    }

    public int handleRouteCoords(CommandSourceStack source, double destLat, double destLon) {
        return handleRouteCoords(source, destLat, destLon, String.format(Locale.US, "%.5f, %.5f", destLat, destLon));
    }

    public int handleRouteCoords(CommandSourceStack source, double destLat, double destLon, String label) {
        CommandGuard.PlayerWorld pw = ctx.commandGuard().requireOverworldWorld(source);
        if (pw == null) return 0;

        String name = (label != null && !label.isBlank()) ? label : String.format(Locale.US, "%.5f, %.5f", destLat, destLon);
        GeoZone zone = pw.worldInfo().zoneForBlock(pw.player().getX(), pw.player().getZ());
        MercatorProjection.GpsCoords startGps = zone.toGps(pw.player().getX(), pw.player().getZ());

        ctx.httpClient().runAsync(() -> {
            try {
                RoutingService.ActiveRoute route = ctx.routingService().calculateRoute(
                        zone, startGps.lat(), startGps.lon(), destLat, destLon, name);
                source.getServer().execute(() -> finishRouteStart(source, pw.player(), route, name, pw.lang()));
            } catch (Exception e) {
                String err = GeoHttpClient.safeErrorMessage(e);
                LOGGER.warn("Route calculation failed: {}", err);
                source.getServer().execute(() -> {
                    if (!pw.player().hasDisconnected()) {
                        ServerNotifier.notifyOrChatFailure(source, Kind.ERROR, "route",
                                ctx.messages().text(pw.lang(), "earthgps.command.route.error", ChatFormatting.RED, err));
                    }
                });
            }
        });
        return 1;
    }

    private void finishRouteStart(
            CommandSourceStack source,
            ServerPlayer player,
            RoutingService.ActiveRoute route,
            String name,
            String lang
    ) {
        if (player.hasDisconnected()) return;
        ModMessages msg = ctx.messages();
        if (route == null) {
            ServerNotifier.notifyOrChatFailure(source, Kind.ERROR, "route",
                    msg.text(lang, "earthgps.command.route.none_found", ChatFormatting.RED));
            return;
        }
        ctx.routingService().startRoute(player, route);
        String distText = DistanceCalculator.formatMetersOrKm(route.totalDistance());
        ServerNotifier.notifyOrChatSuccess(source, Kind.ROUTE, "route",
                msg.raw(lang, "earthgps.toast.route.started"), name + " · " + distText, 3400,
                () -> msg.styled(lang, "earthgps.command.route.started", ChatFormatting.GREEN, ChatFormatting.WHITE,
                        name, distText), false);
    }

    public int handleRouteClear(CommandSourceStack source) {
        ServerPlayer player = ctx.commandGuard().requirePlayer(source);
        if (player == null) return 0;

        ModMessages msg = ctx.messages();
        String lang = msg.langOf(player);
        if (ctx.routingService().clearRoute(player)) {
            ServerNotifier.notifyOrChatSuccess(source, Kind.INFO, "route",
                    msg.text(lang, "earthgps.command.route.cleared", ChatFormatting.GREEN), false);
        } else {
            ServerNotifier.notifyOrChatFailure(source, Kind.WARNING, "route",
                    msg.text(lang, "earthgps.command.route.none_active", ChatFormatting.RED));
        }
        return 1;
    }
}
