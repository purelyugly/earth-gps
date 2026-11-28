package com.earthgps.i18n;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Objects;

public final class LocalizedTestData {
    private static final Map<String, String> VALUES = load();

    private LocalizedTestData() {}

    public static String text(String key) {
        return Objects.requireNonNull(VALUES.get(key), "Missing localized test fixture: " + key);
    }

    private static Map<String, String> load() {
        try (var input = Objects.requireNonNull(
                LocalizedTestData.class.getResourceAsStream("/localization/ru_ru.json"));
             var reader = new InputStreamReader(input, StandardCharsets.UTF_8)) {
            Map<String, String> values = new Gson().fromJson(reader,
                    new TypeToken<Map<String, String>>() {}.getType());
            return Map.copyOf(values);
        } catch (Exception exception) {
            throw new IllegalStateException("Could not load localized test fixtures", exception);
        }
    }
}
