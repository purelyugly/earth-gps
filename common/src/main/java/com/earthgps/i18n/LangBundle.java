package com.earthgps.i18n;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;

public final class LangBundle {
    private static final Logger LOGGER = LoggerFactory.getLogger(LangBundle.class);
    private static final Gson GSON = new Gson();
    private static final Type MAP_TYPE = new TypeToken<Map<String, String>>() {}.getType();

    private final Map<String, String> en;
    private final Map<String, String> ru;

    public LangBundle() {
        this.en = loadLang("/assets/earthgps/lang/en_us.json");
        this.ru = loadLang("/assets/earthgps/lang/ru_ru.json");
    }

    public static String normalizeLang(String mcLang) {
        if (mcLang == null) return "en";
        String lower = mcLang.toLowerCase(Locale.ROOT);
        return lower.startsWith("ru") ? "ru" : "en";
    }

    public String template(String lang, String key) {
        Map<String, String> table = "ru".equals(lang) ? ru : en;
        return table.getOrDefault(key, en.getOrDefault(key, key));
    }

    public String format(String lang, String key, Object... args) {
        String tpl = template(lang, key);
        if (args == null || args.length == 0) {
            return tpl;
        }
        try {
            return String.format(Locale.ROOT, tpl, args);
        } catch (Exception e) {
            LOGGER.warn("Failed to format message key '{}': {}", key, e.getMessage());
            return tpl;
        }
    }

    public String normalizeSearch(String value) {
        if (value == null || value.isBlank()) return "";
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        String source = template("ru", "earthgps.search.normalize.from");
        String target = template("ru", "earthgps.search.normalize.to");
        for (int i = 0; i < source.length(); i++) {
            normalized = normalized.replace(source.charAt(i), target.charAt(i));
        }
        return normalized;
    }

    public Map<String, String> enKeys() {
        return en;
    }

    public Map<String, String> ruKeys() {
        return ru;
    }

    private static Map<String, String> loadLang(String resourcePath) {
        try (InputStream is = LangBundle.class.getResourceAsStream(resourcePath)) {
            if (is == null) {
                LOGGER.warn("Missing lang resource: {}", resourcePath);
                return Map.of();
            }
            try (InputStreamReader reader = new InputStreamReader(is, StandardCharsets.UTF_8)) {
                Map<String, String> loaded = GSON.fromJson(reader, MAP_TYPE);
                return loaded != null ? Collections.unmodifiableMap(loaded) : Map.of();
            }
        } catch (Exception e) {
            LOGGER.error("Failed to load lang resource {}", resourcePath, e);
            return Map.of();
        }
    }
}
