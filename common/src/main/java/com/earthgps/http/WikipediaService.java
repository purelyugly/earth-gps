package com.earthgps.http;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;

public final class WikipediaService {
    private static final Logger LOGGER = LoggerFactory.getLogger(WikipediaService.class);
    public static final int MIN_RADIUS = 100;
    public static final int MAX_RADIUS = 10000;

    public record WikiSummary(String title, String description, String extract, String pageUrl, String thumbnailUrl, WikiImageCredit imageCredit) {
        public WikiSummary {
            title = title != null ? title : "";
            description = description != null ? description : "";
            extract = extract != null ? extract : "";
            pageUrl = pageUrl != null ? pageUrl : "";
            thumbnailUrl = thumbnailUrl != null ? thumbnailUrl : "";
            imageCredit = imageCredit != null ? imageCredit : WikiImageCredit.EMPTY;
            if (!imageCredit.reusable()) thumbnailUrl = "";
        }
    }

    private record FetchOutcome(WikiSummary summary, boolean transientError) {}

    private final GeoHttpClient httpClient;
    private final GeoCacheManager cache;
    private final WikimediaMetadata metadata;

    public WikipediaService(GeoHttpClient httpClient, GeoCacheManager cache) {
        this.httpClient = httpClient;
        this.cache = cache;
        this.metadata = new WikimediaMetadata(httpClient);
    }

    public WikiSummary getSummary(String query, String preferredLang) {
        String primary = "ru".equals(preferredLang) ? "ru" : "en";
        String secondary = "ru".equals(primary) ? "en" : "ru";

        GeoCacheManager.CacheLookup<WikiSummary> cached = cache.getWiki(query, primary);
        if (cached.hit()) return cached.value();

        FetchOutcome first = fetchArticleSummary(query, primary);
        if (first.summary() != null) {
            cache.putWiki(query, primary, first.summary());
            return first.summary();
        }

        FetchOutcome second = fetchArticleSummary(query, secondary);
        if (second.summary() != null) {
            cache.putWiki(query, primary, second.summary());
            return second.summary();
        }

        if (!first.transientError() && !second.transientError()) {
            cache.putWiki(query, primary, null);
        }
        return null;
    }

    public WikiSummary getSummaryByOsmTag(String osmWikiTag, String preferredLang) {
        if (osmWikiTag == null || osmWikiTag.isBlank()) return null;
        String trimmed = osmWikiTag.trim();
        int colon = trimmed.indexOf(':');
        if (colon <= 0 || colon >= trimmed.length() - 1) {
            return getSummary(trimmed, preferredLang);
        }
        String tagLang = trimmed.substring(0, colon).trim().toLowerCase(Locale.ROOT);
        String title = trimmed.substring(colon + 1).trim();
        if (title.isEmpty()) return null;

        String primary = ("ru".equals(tagLang) || "en".equals(tagLang)) ? tagLang : ("ru".equals(preferredLang) ? "ru" : "en");
        GeoCacheManager.CacheLookup<WikiSummary> cached = cache.getWiki(title, primary);
        if (cached.hit()) return cached.value();

        FetchOutcome outcome = fetchArticleSummary(title, primary);
        if (outcome.summary() != null) {
            cache.putWiki(title, primary, outcome.summary());
            return outcome.summary();
        }
        if (!outcome.transientError()) {
            cache.putWiki(title, primary, null);
        }
        return null;
    }

    public WikiSummary findNearestWikiLandmark(double lat, double lon, int radiusMeters, String preferredLang) {
        int radius = Math.clamp(radiusMeters, MIN_RADIUS, MAX_RADIUS);
        String primary = "ru".equals(preferredLang) ? "ru" : "en";
        String secondary = "ru".equals(primary) ? "en" : "ru";

        GeoCacheManager.CacheLookup<WikiSummary> cached = cache.getWikiGeo(lat, lon, radius, primary);
        if (cached.hit()) return cached.value();

        FetchOutcome first = searchGeoWikipedia(lat, lon, radius, primary);
        if (first.summary() != null) {
            cache.putWikiGeo(lat, lon, radius, primary, first.summary());
            return first.summary();
        }

        FetchOutcome second = searchGeoWikipedia(lat, lon, radius, secondary);
        if (second.summary() != null) {
            cache.putWikiGeo(lat, lon, radius, primary, second.summary());
            return second.summary();
        }

        if (!first.transientError() && !second.transientError()) {
            cache.putWikiGeo(lat, lon, radius, primary, null);
        }
        return null;
    }

    private FetchOutcome searchGeoWikipedia(double lat, double lon, int radiusMeters, String lang) {
        try {
            String url = String.format(Locale.US,
                    "https://%s.wikipedia.org/w/api.php?action=query&list=geosearch&gscoord=%.6f%%7C%.6f&gsradius=%d&gslimit=5&format=json",
                    lang, lat, lon, radiusMeters);

            HttpResponse<String> response = httpClient.get(url, Duration.ofSeconds(10), null);
            if (response.statusCode() != 200) {
                LOGGER.warn("Wikipedia geosearch ({}) returned HTTP {}", lang, response.statusCode());
                return new FetchOutcome(null, true);
            }

            JsonElement parsed = JsonParser.parseString(response.body());
            if (!(parsed instanceof JsonObject root)) return new FetchOutcome(null, false);
            if (!(root.get("query") instanceof JsonObject queryObj)) return new FetchOutcome(null, false);
            if (!(queryObj.get("geosearch") instanceof JsonArray results) || results.isEmpty()) {
                return new FetchOutcome(null, false);
            }

            boolean sawError = false;
            for (JsonElement el : results) {
                if (!(el instanceof JsonObject item)) continue;
                String title = getString(item, "title");
                if (title != null && !title.isBlank()) {
                    FetchOutcome outcome = fetchArticleSummary(title, lang);
                    if (outcome.summary() != null) return outcome;
                    sawError |= outcome.transientError();
                }
            }
            return new FetchOutcome(null, sawError);
        } catch (Exception e) {
            LOGGER.warn("Wikipedia geosearch ({}) failed: {}", lang, e.getMessage());
            return new FetchOutcome(null, true);
        }
    }

    private FetchOutcome fetchArticleSummary(String title, String lang) {
        try {
            String encoded = encodePathSegment(title.trim().replace(" ", "_"));
            String url = String.format("https://%s.wikipedia.org/api/rest_v1/page/summary/%s", lang, encoded);

            HttpResponse<String> response = httpClient.get(url, Duration.ofSeconds(10), null);
            int status = response.statusCode();
            if (status == 404) {
                return new FetchOutcome(null, false);
            }
            if (status != 200) {
                LOGGER.warn("Wikipedia summary ({}) for '{}' returned HTTP {}", lang, title, status);
                return new FetchOutcome(null, true);
            }

            JsonElement parsed = JsonParser.parseString(response.body());
            if (!(parsed instanceof JsonObject obj)) return new FetchOutcome(null, false);

            String resTitle = getString(obj, "title");
            if (resTitle == null || resTitle.isBlank()) resTitle = title;
            String desc = getString(obj, "description");
            if (desc == null) desc = "";
            String extract = getString(obj, "extract");
            if (extract == null || extract.isBlank()) return new FetchOutcome(null, false);

            String pageUrl = "";
            if (obj.get("content_urls") instanceof JsonObject contentUrls
                    && contentUrls.get("desktop") instanceof JsonObject desktop) {
                String page = getString(desktop, "page");
                if (page != null) pageUrl = page;
            }

            String thumbnailUrl = "";
            if (obj.get("thumbnail") instanceof JsonObject thumb) {
                String src = getString(thumb, "source");
                if (src != null) thumbnailUrl = src;
            }

            return new FetchOutcome(new WikiSummary(resTitle, desc, extract, pageUrl, thumbnailUrl, metadata.resolve(thumbnailUrl)), false);
        } catch (Exception e) {
            LOGGER.warn("Wikipedia summary ({}) failed for '{}': {}", lang, title, e.getMessage());
            return new FetchOutcome(null, true);
        }
    }

    static String encodePathSegment(String segment) {
        byte[] bytes = segment.getBytes(StandardCharsets.UTF_8);
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            int c = b & 0xFF;
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                    || c == '-' || c == '.' || c == '_' || c == '~') {
                sb.append((char) c);
            } else {
                sb.append(String.format(Locale.ROOT, "%%%02X", c));
            }
        }
        return sb.toString();
    }

    private static String getString(JsonObject obj, String key) {
        JsonElement el = obj.get(key);
        if (el == null || el.isJsonNull() || !el.isJsonPrimitive()) return null;
        return el.getAsString();
    }
}
