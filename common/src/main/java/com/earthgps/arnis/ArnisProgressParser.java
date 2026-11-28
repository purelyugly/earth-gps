package com.earthgps.arnis;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

public final class ArnisProgressParser {
    public sealed interface Event permits Phase, Progress, Done, Error {}

    public record Phase(String name, Double progress) implements Event {}
    public record Progress(double progress) implements Event {}
    public record Done(long chunks, double wallSeconds) implements Event {}
    public record Error(String message, String kind) implements Event {}

    private ArnisProgressParser() {}

    public static Event parseLine(String line) {
        if (line == null) return null;
        String trimmed = line.trim();
        if (!trimmed.startsWith("{\"v\":")) return null;

        try {
            JsonElement parsed = JsonParser.parseString(trimmed);
            if (!(parsed instanceof JsonObject obj)) return null;
            String type = getString(obj, "type");
            if (type == null) return null;

            return switch (type) {
                case "phase" -> new Phase(
                        orEmpty(getString(obj, "name")),
                        getDouble(obj, "progress")
                );
                case "progress" -> {
                    Double pct = getDouble(obj, "progress");
                    yield pct != null ? new Progress(pct) : null;
                }
                case "done" -> new Done(
                        getLong(obj, "chunks", 0L),
                        getDouble(obj, "wall_s") != null ? getDouble(obj, "wall_s") : 0.0
                );
                case "error" -> new Error(
                        orEmpty(getString(obj, "message")),
                        orEmpty(getString(obj, "kind"))
                );
                default -> null;
            };
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String orEmpty(String s) {
        return s != null ? s : "";
    }

    private static String getString(JsonObject obj, String key) {
        JsonElement el = obj.get(key);
        if (el == null || el.isJsonNull() || !el.isJsonPrimitive()) return null;
        return el.getAsString();
    }

    private static Double getDouble(JsonObject obj, String key) {
        JsonElement el = obj.get(key);
        if (el == null || el.isJsonNull() || !el.isJsonPrimitive() || !el.getAsJsonPrimitive().isNumber()) {
            return null;
        }
        return el.getAsDouble();
    }

    private static long getLong(JsonObject obj, String key, long fallback) {
        JsonElement el = obj.get(key);
        if (el == null || el.isJsonNull() || !el.isJsonPrimitive() || !el.getAsJsonPrimitive().isNumber()) {
            return fallback;
        }
        return el.getAsLong();
    }
}
