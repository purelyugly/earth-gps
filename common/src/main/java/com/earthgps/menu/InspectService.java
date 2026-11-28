package com.earthgps.menu;

import com.earthgps.http.WikiImageCredit;

import com.earthgps.EarthGpsContext;
import com.earthgps.config.GeoZone;
import com.earthgps.config.WorldGeoConfig;
import com.earthgps.game.MatchLobby;
import com.earthgps.geo.MercatorProjection;
import com.earthgps.http.NominatimGeocoder;
import com.earthgps.http.WikipediaService;
import com.earthgps.net.InspectRequestPayload;
import com.earthgps.net.InspectResultPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import com.earthgps.platform.EarthGpsServices;
import com.earthgps.util.ServerMc;
import net.minecraft.server.MinecraftServer;

import java.util.Locale;

public final class InspectService {
    private static final int MAX_INSPECT_DISTANCE = 144;
    private static final int WIKI_GEO_RADIUS_METERS = 300;

    private final EarthGpsContext ctx;

    public InspectService(EarthGpsContext ctx) {
        this.ctx = ctx;
    }

    public void handleRequest(ServerPlayer player, InspectRequestPayload req) {
        if (player.hasDisconnected() || !player.isAlive()) return;
        MinecraftServer server = ServerMc.serverOf(player);
        if (server != null && MatchLobby.contains(server.overworld())) return;
        if (!EarthGpsServices.network().canSendToPlayer(player, InspectResultPayload.TYPE)) return;

        String lang = ctx.messages().langOf(player);
        WorldGeoConfig.WorldInfo info = ctx.worldConfig().getWorldInfo(server);
        if (info == null || player.level().dimension() != Level.OVERWORLD) {
            sendError(player, req, ctx.messages().raw(lang, "earthgps.command.no_config"));
            return;
        }

        double dx = (req.blockX() + 0.5) - player.getX();
        double dz = (req.blockZ() + 0.5) - player.getZ();
        double distMeters = Math.hypot(dx, dz);
        if (distMeters > MAX_INSPECT_DISTANCE) {
            sendError(player, req, ctx.messages().raw(lang, "earthgps.inspect.too_far"));
            return;
        }

        GeoZone zone = info.zoneForBlock(req.blockX() + 0.5, req.blockZ() + 0.5);
        MercatorProjection.GpsCoords gps = zone.toGps(req.blockX() + 0.5, req.blockZ() + 0.5);

        ctx.httpClient().runAsync(() -> {
            NominatimGeocoder.InspectPlace place = ctx.geocoder().reverseInspect(gps.lat(), gps.lon(), lang);
            WikipediaService.WikiSummary wiki = resolveWiki(place, gps.lat(), gps.lon(), lang);

            String title = chooseTitle(place, wiki, gps.lat(), gps.lon());
            String address = place != null ? place.addressLine() : "";
            String extract = wiki != null ? clip(wiki.extract(), 1900) : "";

            InspectResultPayload result = new InspectResultPayload(
                    req.requestId(),
                    true,
                    "",
                    req.blockX(),
                    req.blockY(),
                    req.blockZ(),
                    gps.lat(),
                    gps.lon(),
                    distMeters,
                    title,
                    address,
                    wiki != null,
                    wiki != null ? wiki.title() : "",
                    wiki != null ? wiki.description() : "",
                    extract,
                    wiki != null ? wiki.pageUrl() : "",
                    wiki != null ? wiki.thumbnailUrl() : "",
                    wiki != null ? wiki.imageCredit() : WikiImageCredit.EMPTY
            );

            if (server != null) server.execute(() -> {
                if (!player.hasDisconnected()) {
                    EarthGpsServices.network().sendToPlayerIfSupported(player, result);
                }
            });
        });
    }

    private WikipediaService.WikiSummary resolveWiki(
            NominatimGeocoder.InspectPlace place, double lat, double lon, String lang
    ) {
        if (place != null && !place.wikiTag().isBlank()) {
            WikipediaService.WikiSummary byTag = ctx.wikipediaService().getSummaryByOsmTag(place.wikiTag(), lang);
            if (byTag != null) return byTag;
        }
        if (place != null && isMeaningfulPlaceName(place.name())) {
            WikipediaService.WikiSummary byName = ctx.wikipediaService().getSummary(place.name(), lang);
            if (byName != null) return byName;
        }
        return ctx.wikipediaService().findNearestWikiLandmark(lat, lon, WIKI_GEO_RADIUS_METERS, lang);
    }

    static boolean isMeaningfulPlaceName(String name) {
        if (name == null) return false;
        String trimmed = name.trim();
        if (trimmed.length() < 3) return false;
        for (int i = 0; i < trimmed.length(); i++) {
            if (Character.isLetter(trimmed.charAt(i))) return true;
        }
        return false;
    }

    private static String chooseTitle(
            NominatimGeocoder.InspectPlace place, WikipediaService.WikiSummary wiki, double lat, double lon
    ) {
        if (place != null && !place.name().isBlank()) return place.name();
        if (wiki != null && !wiki.title().isBlank()) return wiki.title();
        if (place != null && !place.road().isBlank()) return place.road();
        if (place != null && !place.district().isBlank()) return place.district();
        if (place != null && !place.city().isBlank()) return place.city();
        return String.format(Locale.US, "%.5f, %.5f", lat, lon);
    }

    private static String clip(String text, int maxLen) {
        if (text == null) return "";
        String cleaned = text.replace('\r', ' ').replace('\n', ' ').replaceAll("\\s{2,}", " ").trim();
        if (cleaned.length() <= maxLen) return cleaned;
        return cleaned.substring(0, maxLen - 1).trim() + "…";
    }

    private static void sendError(ServerPlayer player, InspectRequestPayload req, String error) {
        EarthGpsServices.network().sendToPlayer(player, new InspectResultPayload(
                req.requestId(), false, error,
                req.blockX(), req.blockY(), req.blockZ(),
                0.0, 0.0, 0.0, "", "",
                false, "", "", "", "", "", WikiImageCredit.EMPTY
        ));
    }
}
