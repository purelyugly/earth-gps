package com.earthgps.http;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.text.MutableAttributeSet;
import javax.swing.text.html.HTML;
import javax.swing.text.html.HTMLEditorKit;
import javax.swing.text.html.parser.ParserDelegator;
import java.io.IOException;
import java.io.StringReader;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

final class WikimediaMetadata {
    private static final Logger LOGGER = LoggerFactory.getLogger(WikimediaMetadata.class);
    private final GeoHttpClient http;
    private final Map<String, WikiImageCredit> cache = new LinkedHashMap<>();

    WikimediaMetadata(GeoHttpClient http) {
        this.http = http;
    }

    synchronized WikiImageCredit resolve(String thumbnail) {
        String filename = commonsFilename(thumbnail);
        if (filename.isEmpty()) return WikiImageCredit.EMPTY;
        WikiImageCredit cached = cache.get(filename);
        if (cached != null) return cached;
        try {
            String url = "https://commons.wikimedia.org/w/api.php?action=query&format=json&prop=imageinfo"
                    + "&iiprop=url%7Cextmetadata&iiextmetadatafilter=Artist%7CCredit%7CAttribution%7CLicenseShortName%7CLicenseUrl%7CRestrictions"
                    + "&titles=" + URLEncoder.encode("File:" + filename, StandardCharsets.UTF_8);
            var response = http.get(url, Duration.ofSeconds(10), null);
            if (response.statusCode() != 200) {
                LOGGER.debug("Wikimedia credit lookup returned HTTP {}", response.statusCode());
                return WikiImageCredit.EMPTY;
            }
            WikiImageCredit result = parse(JsonParser.parseString(response.body()).getAsJsonObject());
            if (cache.size() >= 512) cache.remove(cache.keySet().iterator().next());
            cache.put(filename, result);
            return result;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            LOGGER.debug("Wikimedia credit lookup interrupted");
            return WikiImageCredit.EMPTY;
        } catch (IOException | RuntimeException e) {
            LOGGER.debug("Wikimedia credit lookup failed: {}", e.getMessage());
            return WikiImageCredit.EMPTY;
        }
    }

    static String commonsFilename(String url) {
        try {
            URI uri = URI.create(url);
            if (!"https".equals(uri.getScheme()) || !"upload.wikimedia.org".equals(uri.getHost()) || uri.getUserInfo() != null) return "";
            String[] parts = uri.getRawPath().split("/");
            if (parts.length < 6 || !parts[1].equals("wikipedia") || !parts[2].equals("commons")) return "";
            int index = parts[3].equals("thumb") ? 6 : 5;
            return parts.length > index ? URLDecoder.decode(parts[index].replace("+", "%2B"), StandardCharsets.UTF_8) : "";
        } catch (IllegalArgumentException e) {
            return "";
        }
    }

    static WikiImageCredit parse(JsonObject root) {
        if (!(root.get("query") instanceof JsonObject query) || !(query.get("pages") instanceof JsonObject pages)) return WikiImageCredit.EMPTY;
        for (JsonElement page : pages.asMap().values()) {
            if (!(page instanceof JsonObject obj) || !obj.has("imageinfo") || obj.getAsJsonArray("imageinfo").isEmpty()) continue;
            JsonObject info = obj.getAsJsonArray("imageinfo").get(0).getAsJsonObject();
            if (!(info.get("extmetadata") instanceof JsonObject meta)) continue;
            if (!value(meta, "Restrictions").isBlank()) return WikiImageCredit.EMPTY;
            String credit = value(meta, "Credit");
            String attribution = value(meta, "Attribution");
            if (!attribution.isBlank() && !credit.equals(attribution)) credit = credit.isBlank() ? attribution : credit + " · " + attribution;
            WikiImageCredit result = new WikiImageCredit(value(meta, "Artist"), credit,
                    value(meta, "LicenseShortName"), value(meta, "LicenseUrl").replace("http://creativecommons.org/", "https://creativecommons.org/"),
                    info.has("descriptionurl") ? info.get("descriptionurl").getAsString() : "");
            return result.reusable() ? result : WikiImageCredit.EMPTY;
        }
        return WikiImageCredit.EMPTY;
    }

    private static String value(JsonObject meta, String key) {
        if (!(meta.get(key) instanceof JsonObject prop) || !prop.has("value")) return "";
        return plainText(prop.get("value").getAsString());
    }

    static String plainText(String html) {
        StringBuilder text = new StringBuilder();
        try {
            new ParserDelegator().parse(new StringReader(html), new HTMLEditorKit.ParserCallback() {
                @Override public void handleText(char[] data, int position) { text.append(data).append(' '); }
                @Override public void handleSimpleTag(HTML.Tag tag, MutableAttributeSet attributes, int position) {
                    if (tag == HTML.Tag.BR) text.append(' ');
                }
            }, true);
        } catch (IOException e) {
            throw new IllegalArgumentException("Cannot parse image credit", e);
        }
        return text.toString().replaceAll("\\s+", " ").trim();
    }
}
