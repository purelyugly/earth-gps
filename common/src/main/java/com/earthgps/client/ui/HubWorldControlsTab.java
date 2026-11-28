package com.earthgps.client.ui;

import com.earthgps.net.HubActionPayload;
import com.earthgps.net.HubStatePayload;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

final class HubWorldControlsTab implements HubTab {
    private static final int[] TIME_TICKS = {1000, 6000, 12500, 18000};
    private static final String[] TIME_KEYS = {
            "world_ctrl.time.morning", "world_ctrl.time.day", "world_ctrl.time.sunset", "world_ctrl.time.night"
    };
    private static final String[] WEATHER_KEYS = {
            "world_ctrl.weather.clear", "world_ctrl.weather.rain", "world_ctrl.weather.thunder"
    };
    private static final String[] DIFFICULTY_KEYS = {
            "world_ctrl.diff.peaceful", "world_ctrl.diff.easy", "world_ctrl.diff.normal", "world_ctrl.diff.hard"
    };

    private int envSubTab = 0;
    private Runnable rebuildCallback;

    void setRebuildCallback(Runnable rebuildCallback) {
        this.rebuildCallback = rebuildCallback;
    }

    @Override
    public void init(Host host, int x, int y, int w, int h) {
        HubStatePayload s = host.state();
        HubStatePayload.WorldControlState wc = s.worldControls();
        boolean op = s.isOp();
        boolean showSync = wc.realTime() || wc.realWeather();
        int pad = 0;
        int innerW = w;
        int cardGap = 8;
        int card1H = showSync ? 74 : 52;
        int card2H = 72;

        // Card 1 header sub-tabs: [Time] [Weather]
        int subGap = 4;
        int timeTabW = Math.max(54, host.font().width(host.txt("world_ctrl.tab.time")) + 14);
        int weatherTabW = Math.max(54, host.font().width(host.txt("world_ctrl.tab.weather")) + 14);
        int weatherTabX = x + w - pad - weatherTabW;
        int timeTabX = weatherTabX - subGap - timeTabW;

        host.addFlat(new FlatButton(timeTabX, y + 2, timeTabW, 18, host.txt("world_ctrl.tab.time"), () -> {
            envSubTab = 0;
            if (rebuildCallback != null) rebuildCallback.run();
        })
                .accent(UiTheme::accent)
                .selected(envSubTab == 0)
                .showAccentBar(false));

        host.addFlat(new FlatButton(weatherTabX, y + 2, weatherTabW, 18, host.txt("world_ctrl.tab.weather"), () -> {
            envSubTab = 1;
            if (rebuildCallback != null) rebuildCallback.run();
        })
                .accent(UiTheme::accent)
                .selected(envSubTab == 1)
                .showAccentBar(false));

        // Card 1 active sub-tab controls
        int lockW = 20;
        int realW = 68;
        int gap = 4;
        int presetsW = innerW - lockW - realW - gap * 2;
        int realX = x + pad + presetsW + gap;
        int lockX = realX + realW + gap;
        int ctrlY = y + 24;

        if (envSubTab == 0) {
            int activeTimeIdx = timePresetIndex(wc.dayTime());
            int timeBtnW = (presetsW - gap * 3) / 4;
            int tx = x + pad;
            for (int i = 0; i < TIME_TICKS.length; i++) {
                int ticks = TIME_TICKS[i];
                int bw = (i == TIME_TICKS.length - 1) ? (x + pad + presetsW - tx) : timeBtnW;
                FlatButton b = new FlatButton(tx, ctrlY, bw, 20, host.txt(TIME_KEYS[i]),
                        () -> host.send(HubActionPayload.withTextInt(HubActionPayload.Action.WORLD_SET_TIME, "", ticks), false))
                        .accent(UiTheme::accent)
                        .selected(!wc.realTime() && activeTimeIdx == i)
                        .showAccentBar(false);
                applyOp(host, b, op, null);
                host.addFlat(b);
                tx += bw + gap;
            }

            Component realTimeHint = wc.realTime()
                    ? host.txt(wc.farFromSyncSource() ? "world_ctrl.real_switch_hint" : "world_ctrl.real_off_hint")
                    : host.txt("world_ctrl.real_time_hint");
            FlatButton realTimeBtn = new FlatButton(realX, ctrlY, realW, 20, host.txt("world_ctrl.real"),
                    () -> host.send(HubActionPayload.simple(HubActionPayload.Action.WORLD_TOGGLE_REAL_TIME), false))
                    .accent(UiTheme::accent)
                    .selected(wc.realTime())
                    .showAccentBar(false);
            applyOp(host, realTimeBtn, op, realTimeHint);
            host.addFlat(realTimeBtn);

            boolean timeFrozen = wc.timeLocked() && !wc.realTime();
            FlatButton timeLockBtn = new FlatButton(lockX, ctrlY, lockW, 20, Component.empty(),
                    () -> host.send(HubActionPayload.simple(HubActionPayload.Action.WORLD_TOGGLE_TIME_LOCK), false))
                    .icon(timeFrozen ? UiTheme.ICON.LOCK : UiTheme.ICON.UNLOCK, 12)
                    .accent(UiTheme::accent)
                    .selected(timeFrozen)
                    .showAccentBar(false);
            applyOp(host, timeLockBtn, op, host.txt("world_ctrl.freeze_time_hint"));
            host.addFlat(timeLockBtn);
        } else {
            int weatherBtnW = (presetsW - gap * 2) / 3;
            int wx = x + pad;
            for (int i = 0; i < WEATHER_KEYS.length; i++) {
                int mode = i;
                int bw = (i == WEATHER_KEYS.length - 1) ? (x + pad + presetsW - wx) : weatherBtnW;
                FlatButton b = new FlatButton(wx, ctrlY, bw, 20, host.txt(WEATHER_KEYS[i]),
                        () -> host.send(HubActionPayload.withTextInt(HubActionPayload.Action.WORLD_SET_WEATHER, "", mode), false))
                        .accent(UiTheme::accent)
                        .selected(!wc.realWeather() && wc.weather() == mode)
                        .showAccentBar(false);
                applyOp(host, b, op, null);
                host.addFlat(b);
                wx += bw + gap;
            }

            Component realWeatherHint = wc.realWeather()
                    ? host.txt(wc.farFromSyncSource() ? "world_ctrl.real_switch_hint" : "world_ctrl.real_off_hint")
                    : host.txt("world_ctrl.real_weather_hint");
            FlatButton realWeatherBtn = new FlatButton(realX, ctrlY, realW, 20, host.txt("world_ctrl.real"),
                    () -> host.send(HubActionPayload.simple(HubActionPayload.Action.WORLD_TOGGLE_REAL_WEATHER), false))
                    .accent(UiTheme::accent)
                    .selected(wc.realWeather())
                    .showAccentBar(false);
            applyOp(host, realWeatherBtn, op, realWeatherHint);
            host.addFlat(realWeatherBtn);

            boolean weatherFrozen = wc.weatherLocked() && !wc.realWeather();
            FlatButton weatherLockBtn = new FlatButton(lockX, ctrlY, lockW, 20, Component.empty(),
                    () -> host.send(HubActionPayload.simple(HubActionPayload.Action.WORLD_TOGGLE_WEATHER_LOCK), false))
                    .icon(weatherFrozen ? UiTheme.ICON.LOCK : UiTheme.ICON.UNLOCK, 12)
                    .accent(UiTheme::accent)
                    .selected(weatherFrozen)
                    .showAccentBar(false);
            applyOp(host, weatherLockBtn, op, host.txt("world_ctrl.freeze_weather_hint"));
            host.addFlat(weatherLockBtn);
        }

        // Card 2: Mobs & Rules
        int rulesY = y + card1H + cardGap;
        int colGap = 6;
        int halfW = (innerW - colGap) / 2;
        int rightW = innerW - halfW - colGap;

        FlatButton mobSpawnBtn = new FlatButton(x + pad, rulesY + 20, halfW, 20, host.txt("world_ctrl.mob_spawn"),
                () -> host.send(HubActionPayload.simple(HubActionPayload.Action.WORLD_TOGGLE_MOB_SPAWN), false))
                .alignLeft(true)
                .toggle(wc.mobSpawning(), UiTheme::accent);
        applyOp(host, mobSpawnBtn, op, null);
        host.addFlat(mobSpawnBtn);

        FlatButton clearMobsBtn = new FlatButton(x + pad + halfW + colGap, rulesY + 20, rightW, 20,
                host.txt("world_ctrl.clear_mobs"),
                () -> host.send(HubActionPayload.simple(HubActionPayload.Action.WORLD_CLEAR_MOBS), false))
                .alignLeft(true);
        applyOp(host, clearMobsBtn, op, host.txt("world_ctrl.clear_mobs_hint"));
        host.addFlat(clearMobsBtn);

        int diffId = Math.clamp(wc.difficulty(), 0, DIFFICULTY_KEYS.length - 1);
        FlatButton diffBtn = new FlatButton(x + pad, rulesY + 44, halfW, 20, host.txt("world_ctrl.difficulty"),
                () -> host.send(HubActionPayload.simple(HubActionPayload.Action.WORLD_CYCLE_DIFFICULTY), false))
                .alignLeft(true)
                .rightBadge(host.txt(DIFFICULTY_KEYS[diffId]), () -> diffId == 0 ? UiTheme.success()
                        : diffId == 3 ? UiTheme.warning() : UiTheme.accent());
        applyOp(host, diffBtn, op, null);
        host.addFlat(diffBtn);

        FlatButton fireBtn = new FlatButton(x + pad + halfW + colGap, rulesY + 44, rightW, 20,
                host.txt("world_ctrl.fire_protect"),
                () -> host.send(HubActionPayload.simple(HubActionPayload.Action.WORLD_TOGGLE_FIRE_PROTECT), false))
                .alignLeft(true)
                .toggle(wc.fireProtected(), UiTheme::accent);
        applyOp(host, fireBtn, op, null);
        host.addFlat(fireBtn);

        // Card 3: Vision
        int visionY = rulesY + card2H + cardGap;
        FlatButton nvBtn = new FlatButton(x + pad, visionY + 20, innerW, 20, host.txt("world_ctrl.night_vision"),
                () -> host.send(HubActionPayload.simple(HubActionPayload.Action.WORLD_TOGGLE_NIGHT_VISION), false))
                .icon(UiTheme.ICON.EYE, 12)
                .alignLeft(true)
                .toggle(wc.nightVision(), UiTheme::accent);
        applyOp(host, nvBtn, op, null);
        host.addFlat(nvBtn);
    }

    @Override
    public void render(Host host, GuiGraphicsExtractor g, int x, int y, int w, int h, int mouseX, int mouseY, float dt) {
        HubStatePayload.WorldControlState wc = host.state().worldControls();
        boolean showSync = wc.realTime() || wc.realWeather();
        int card1H = showSync ? 74 : 52;
        int cardGap = 8;
        int card2H = 72;
        int card3H = 48;

        boolean shadow = UiDraw.menuTextShadow();
        g.text(host.font(), host.txt("world_ctrl.time_weather"), x, y + 6, UiTheme.textMuted(), shadow);

        if (showSync && !wc.syncSourceSummary().isBlank()) {
            int chipX = x;
            int chipY = y + 50;
            int chipW = w;
            if (ClientUiConfig.menuShowBackground()) {
                UiDraw.cutPanel(g, chipX, chipY, chipW, 16, UiTheme.bgChip(), UiTheme.borderSubtle());
            }
            UiDraw.icon(g, UiTheme.ICON.MAP_PIN, chipX + 4, chipY + 2, 12, UiTheme.accent());
            String clipped = host.font().plainSubstrByWidth(wc.syncSourceSummary(), chipW - 24);
            g.text(host.font(), clipped, chipX + 20, chipY + 4, UiTheme.textMuted(), shadow);
        }

        int rulesY = y + card1H + cardGap;
        UiDraw.sectionPanel(g, x, rulesY, w, card2H);
        g.text(host.font(), host.txt("world_ctrl.mobs_rules"), x, rulesY + 6, UiTheme.textMuted(), shadow);

        int visionY = rulesY + card2H + cardGap;
        UiDraw.sectionPanel(g, x, visionY, w, card3H);
        g.text(host.font(), host.txt("world_ctrl.vision_title"), x, visionY + 6, UiTheme.textMuted(), shadow);
    }

    private static void applyOp(Host host, FlatButton btn, boolean op, Component normalHint) {
        if (!op) {
            btn.active = false;
            btn.hoverNote(host.txt("menu.explore.expand.need_op"));
        } else if (normalHint != null) {
            btn.hoverNote(normalHint);
        }
    }

    private static int timePresetIndex(int dayTime) {
        int t = Math.floorMod(dayTime, 24_000);
        if (t < 5_000) return 0;
        if (t < 11_500) return 1;
        if (t < 15_000) return 2;
        return 3;
    }
}
