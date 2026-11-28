package com.earthgps.client.ui;

import com.earthgps.net.SoloRoundPayloads.ArenaSize;
import com.earthgps.net.SoloRoundPayloads.GameMode;
import com.earthgps.net.SoloRoundPayloads.LocationPool;
import com.earthgps.net.SoloRoundPayloads.MovementRule;
import com.earthgps.net.SoloRoundPayloads.SoloEvent;
import com.earthgps.platform.EarthGpsServices;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.Locale;

public final class ClientUiConfig {
    private static final Logger LOGGER = LoggerFactory.getLogger(ClientUiConfig.class);
    private static UiPreferences preferences = new UiPreferences();
    private static int accentColor = UiTheme.DEFAULT_ACCENT;
    private static int toneColor = UiTheme.DEFAULT_TONE;

    public enum HudCorner {
        TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT;

        public boolean isLeft() { return this == TOP_LEFT || this == BOTTOM_LEFT; }
        public boolean isBottom() { return this == BOTTOM_LEFT || this == BOTTOM_RIGHT; }

        public static HudCorner fromName(String raw) {
            for (HudCorner corner : values()) {
                if (raw != null && corner.name().equalsIgnoreCase(raw.trim())) return corner;
            }
            return TOP_RIGHT;
        }
    }

    private ClientUiConfig() {}

    public static int accentColor() { return accentColor; }
    public static int toneColor() { return toneColor; }
    public static HudCorner hudCorner() { return HudCorner.fromName(preferences.hudCorner); }
    public static int hudOpacityPercent() { return preferences.hudOpacity; }
    public static float hudOpacity() { return preferences.hudOpacity / 100.0f; }
    public static int hudBgOpacityPercent() { return preferences.hudBgOpacity; }
    public static float hudBgOpacity() { return (preferences.hudBgOpacity / 100.0f) * hudOpacity(); }
    public static boolean hudShowBackground() { return preferences.hudShowBackground; }
    public static boolean hudShowBorder() { return preferences.hudShowBorder; }
    public static int menuOpacityPercent() { return preferences.menuOpacity; }
    public static float menuOpacity() { return preferences.menuOpacity / 100.0f; }
    public static boolean menuBlurEnabled() { return preferences.menuBlur > 0; }
    public static boolean menuShowBackground() { return true; }
    public static boolean menuShowBorder() { return preferences.menuShowBorder; }
    public static boolean sidebarCollapsed() { return preferences.sidebarCollapsed; }
    public static int lastHubTab() { return preferences.lastHubTab; }
    public static boolean darkMap() { return preferences.darkMap; }

    public static void previewColors(int accent, int tone) {
        accentColor = UiColors.opaque(accent);
        toneColor = UiColors.opaque(tone);
        UiTheme.apply(accentColor, toneColor);
    }

    public static void setColors(int accent, int tone) {
        previewColors(accent, tone);
        preferences.accentHex = UiColors.hex(accentColor);
        preferences.toneHex = UiColors.hex(toneColor);
        save();
    }

    public static void setHudCorner(HudCorner corner) {
        preferences.hudCorner = corner.name();
        save();
    }

    public static void previewHudOpacityPercent(int percent) {
        preferences.hudOpacity = Math.clamp(percent, 20, 100);
    }

    public static void setHudOpacityPercent(int percent) {
        previewHudOpacityPercent(percent);
        save();
    }

    public static void previewHudBgOpacityPercent(int percent) {
        preferences.hudBgOpacity = Math.clamp(percent, 0, 100);
    }

    public static void setHudBgOpacityPercent(int percent) {
        previewHudBgOpacityPercent(percent);
        save();
    }

    public static void setHudShowBackground(boolean show) {
        preferences.hudShowBackground = show;
        save();
    }

    public static void setHudShowBorder(boolean show) {
        preferences.hudShowBorder = show;
        save();
    }

    public static void previewMenuOpacityPercent(int percent) {
        preferences.menuOpacity = Math.clamp(percent, 0, 100);
    }

    public static void setMenuOpacityPercent(int percent) {
        previewMenuOpacityPercent(percent);
        save();
    }

    public static void setMenuBlurEnabled(boolean enabled) {
        preferences.menuBlur = enabled ? 55 : 0;
        save();
    }

    public static void setMenuShowBackground(boolean show) {
        preferences.menuShowBackground = show;
        save();
    }

    public static void setMenuShowBorder(boolean show) {
        preferences.menuShowBorder = show;
        save();
    }

    public static void setSidebarCollapsed(boolean collapsed) {
        if (preferences.sidebarCollapsed == collapsed) return;
        preferences.sidebarCollapsed = collapsed;
        save();
    }

    public static void setLastHubTab(int tab) {
        int clamped = Math.clamp(tab, 0, 5);
        if (preferences.lastHubTab == clamped) return;
        preferences.lastHubTab = clamped;
        save();
    }

    public static void setDarkMap(boolean dark) {
        if (preferences.darkMap == dark) return;
        preferences.darkMap = dark;
        save();
    }

    public static GameMode soloMode() { return parseEnum(preferences.soloMode, GameMode.CLASSIC); }
    public static LocationPool soloPool() { return parseEnum(preferences.soloPool, LocationPool.WORLD); }
    public static int soloRounds() { return preferences.soloRounds; }
    public static int soloSeconds() { return preferences.soloSeconds; }
    public static ArenaSize soloSize() { return parseEnum(preferences.soloSize, ArenaSize.SMALL); }
    public static MovementRule soloMovement() { return parseEnum(preferences.soloMovement, MovementRule.FREE); }
    public static boolean soloEventsEnabled() { return soloEventMask() != 0; }
    public static int soloEventMask() { return SoloEvent.maskFromChances(preferences.soloEventChances); }
    public static java.util.List<Integer> soloEventChances() {
        return SoloEvent.normalizeChances(preferences.soloEventChances);
    }
    public static boolean soloCoop() { return preferences.soloCoop; }
    public static boolean soloShowOpponents() { return preferences.soloShowOpponents; }
    public static int soloPressureSeconds() { return preferences.soloPressureSeconds; }
    public static int soloDuelStartHp() { return preferences.soloDuelStartHp; }
    public static boolean soloDuelTeams() { return preferences.soloDuelTeams; }
    public static boolean soloShopEnabled() { return preferences.soloShopEnabled; }

    public static void saveSoloConfig(GameMode mode, LocationPool pool, int rounds, int seconds,
                                      ArenaSize size, MovementRule movement, java.util.List<Integer> eventChances,
                                      boolean coop, boolean showOpponents, int pressureSeconds,
                                      int duelStartHp, boolean duelTeams, boolean shopEnabled) {
        preferences.soloMode = mode.name();
        preferences.soloPool = pool.name();
        preferences.soloRounds = Math.clamp(rounds, 1, 10);
        preferences.soloSeconds = Math.clamp(seconds, 0, 600);
        preferences.soloSize = size.name();
        preferences.soloMovement = movement.name();
        preferences.soloEventChances = SoloEvent.normalizeChances(eventChances);
        preferences.soloEventMask = SoloEvent.maskFromChances(preferences.soloEventChances);
        preferences.soloEventsEnabled = preferences.soloEventMask != 0;
        preferences.soloCoop = coop;
        preferences.soloShowOpponents = showOpponents;
        preferences.soloPressureSeconds = Math.clamp(pressureSeconds, 0, 30);
        preferences.soloDuelStartHp = Math.clamp(duelStartHp, 1000, 20000);
        preferences.soloDuelTeams = duelTeams;
        preferences.soloShopEnabled = shopEnabled;
        save();
    }

    private static <E extends Enum<E>> E parseEnum(String raw, E fallback) {
        if (raw == null || raw.isBlank()) return fallback;
        try {
            return Enum.valueOf(fallback.getDeclaringClass(), raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return fallback;
        }
    }

    public static void load() {
        try {
            preferences = UiPreferences.read(configPath());
            previewColors(UiColors.parse(preferences.accentHex), UiColors.parse(preferences.toneHex));
        } catch (Exception exception) {
            LOGGER.warn("Failed reading client UI config {}", configPath(), exception);
        }
    }

    private static void save() {
        try {
            preferences.write(configPath());
        } catch (Exception exception) {
            LOGGER.warn("Failed saving client UI config {}", configPath(), exception);
        }
    }

    private static Path configPath() {
        return EarthGpsServices.platform().configDir().resolve("earthgps_client.json");
    }
}
