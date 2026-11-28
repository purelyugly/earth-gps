package com.earthgps.client.ui;

import com.earthgps.net.SoloRoundPayloads;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

final class UiPreferences {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    static final int CURRENT_VERSION = 6;

    int configVersion = 1;
    String accentHex = UiColors.hex(UiPalette.DEFAULT_ACCENT);
    String toneHex = UiColors.hex(UiPalette.DEFAULT_TONE);
    String hudCorner = "TOP_RIGHT";
    int hudOpacity = 100;
    int hudBgOpacity = 90;
    boolean hudShowBackground = true;
    boolean hudShowBorder = true;
    int menuOpacity = 90;
    int menuBlur = 55;
    boolean menuShowBackground = true;
    boolean menuShowBorder = true;
    boolean sidebarCollapsed = false;
    int lastHubTab = 0;
    boolean darkMap = false;

    String soloMode = "CLASSIC";
    String soloPool = "WORLD";
    int soloRounds = SoloRoundPayloads.ROUNDS;
    int soloSeconds = SoloRoundPayloads.ROUND_SECONDS;
    String soloSize = "SMALL";
    String soloMovement = "FREE";
    boolean soloEventsEnabled = true;
    int soloEventMask = SoloRoundPayloads.SoloEvent.ALL_MASK;
    java.util.List<Integer> soloEventChances = SoloRoundPayloads.SoloEvent.defaultChances();
    boolean soloCoop = false;
    boolean soloShowOpponents = false;
    int soloPressureSeconds = SoloRoundPayloads.MatchConfig.DEFAULT_PRESSURE_SECONDS;
    int soloDuelStartHp = SoloRoundPayloads.MatchConfig.DEFAULT_DUEL_HP;
    boolean soloDuelTeams = false;
    boolean soloShopEnabled = true;

    static UiPreferences read(Path file) throws IOException {
        if (!Files.isRegularFile(file)) {
            UiPreferences fresh = new UiPreferences();
            fresh.configVersion = CURRENT_VERSION;
            return fresh;
        }
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            UiPreferences data = GSON.fromJson(reader, UiPreferences.class);
            if (data == null) throw new IOException("UI config must contain an object");
            data.accentHex = validatedHex(data.accentHex);
            data.toneHex = validatedHex(data.toneHex);
            if (data.configVersion < 2) {
                if ("65D9CF".equalsIgnoreCase(data.accentHex)) {
                    data.accentHex = UiColors.hex(UiPalette.DEFAULT_ACCENT);
                }
                if ("E8DFC5".equalsIgnoreCase(data.toneHex)) {
                    data.toneHex = UiColors.hex(UiPalette.DEFAULT_TONE);
                }
            }
            if (data.configVersion < 3) {
                data.darkMap = false;
            }
            if (data.configVersion < 4) {
                data.soloMode = "CLASSIC";
                data.soloPool = "WORLD";
                data.soloRounds = SoloRoundPayloads.ROUNDS;
                data.soloSeconds = SoloRoundPayloads.ROUND_SECONDS;
                data.soloSize = "SMALL";
                data.soloMovement = "FREE";
                data.soloEventsEnabled = false;
                data.soloEventMask = SoloRoundPayloads.SoloEvent.ALL_MASK;
            }
            if (data.configVersion < 5) {
                if (!data.soloEventsEnabled) {
                    data.soloEventChances = SoloRoundPayloads.SoloEvent.chancesFromMask(0);
                } else {
                    int legacyMask = data.soloEventMask & (SoloRoundPayloads.SoloEvent.REAL_TIME.bit()
                            | SoloRoundPayloads.SoloEvent.REAL_WEATHER.bit());
                    java.util.List<Integer> migrated = new java.util.ArrayList<>(SoloRoundPayloads.SoloEvent.defaultChances());
                    for (int i = 0; i < 2; i++) {
                        SoloRoundPayloads.SoloEvent ev = SoloRoundPayloads.SoloEvent.values()[i];
                        if (!ev.enabledIn(legacyMask)) migrated.set(i, 0);
                    }
                    data.soloEventChances = java.util.List.copyOf(migrated);
                }
            }
            if (data.configVersion < 6) {
                data.soloShopEnabled = true;
            }
            data.soloEventChances = SoloRoundPayloads.SoloEvent.normalizeChances(data.soloEventChances);
            data.soloEventMask = SoloRoundPayloads.SoloEvent.maskFromChances(data.soloEventChances);
            data.soloEventsEnabled = data.soloEventMask != 0;
            data.configVersion = CURRENT_VERSION;
            data.hudOpacity = Math.clamp(data.hudOpacity, 20, 100);
            data.hudBgOpacity = Math.clamp(data.hudBgOpacity, 0, 100);
            data.menuOpacity = Math.clamp(data.menuOpacity, 0, 100);
            data.menuBlur = Math.clamp(data.menuBlur, 0, 100);
            data.lastHubTab = Math.clamp(data.lastHubTab, 0, 5);
            data.soloRounds = Math.clamp(data.soloRounds, SoloRoundPayloads.MIN_ROUNDS, SoloRoundPayloads.MAX_ROUNDS);
            data.soloSeconds = Math.clamp(data.soloSeconds, 0, 600);
            data.soloEventMask &= SoloRoundPayloads.SoloEvent.ALL_MASK;
            data.soloPressureSeconds = Math.clamp(data.soloPressureSeconds, 0, SoloRoundPayloads.MatchConfig.MAX_PRESSURE_SECONDS);
            data.soloDuelStartHp = data.soloDuelStartHp <= 0
                    ? SoloRoundPayloads.MatchConfig.DEFAULT_DUEL_HP
                    : Math.clamp(data.soloDuelStartHp, 1000, 20000);
            return data;
        }
    }

    void write(Path file) throws IOException {
        configVersion = CURRENT_VERSION;
        Files.createDirectories(file.getParent());
        Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
        try (Writer writer = Files.newBufferedWriter(temporary, StandardCharsets.UTF_8)) {
            GSON.toJson(this, writer);
        }
        Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
    }

    private static String validatedHex(String value) {
        try {
            return UiColors.hex(UiColors.parse(value));
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("Invalid UI color: expected RRGGBB", exception);
        }
    }
}
