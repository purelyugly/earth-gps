package com.earthgps.client.ui;

import com.earthgps.client.MpClientState;
import com.earthgps.net.SoloRoundPayloads;
import com.earthgps.net.SoloRoundPayloads.ArenaSize;
import com.earthgps.net.SoloRoundPayloads.GameMode;
import com.earthgps.net.SoloRoundPayloads.LocationPool;
import com.earthgps.net.SoloRoundPayloads.MatchConfig;
import com.earthgps.net.SoloRoundPayloads.MovementRule;
import com.earthgps.net.SoloRoundPayloads.SoloEvent;

/**
 * Persisted client lobby configuration shared between the unified lobby view,
 * the "More rules" modal, and party invites.
 */
final class SoloLobbyConfig {
    private static boolean loaded = false;
    private static GameMode mode = GameMode.CLASSIC;
    private static LocationPool pool = LocationPool.WORLD;
    private static int rounds = SoloRoundPayloads.ROUNDS;
    private static int seconds = SoloRoundPayloads.ROUND_SECONDS;
    private static ArenaSize size = ArenaSize.SMALL;
    private static MovementRule movement = MovementRule.FREE;
    private static java.util.List<Integer> eventChances = SoloEvent.defaultChances();
    private static String seed = "";
    private static boolean coop = false;
    private static boolean showOpponents = false;
    private static int pressureSeconds = MatchConfig.DEFAULT_PRESSURE_SECONDS;
    private static int duelStartHp = MatchConfig.DEFAULT_DUEL_HP;
    private static boolean duelTeams = false;
    private static boolean shopEnabled = true;

    private SoloLobbyConfig() {}

    static void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        mode = ClientUiConfig.soloMode();
        pool = ClientUiConfig.soloPool();
        rounds = ClientUiConfig.soloRounds();
        seconds = ClientUiConfig.soloSeconds();
        size = ClientUiConfig.soloSize();
        movement = ClientUiConfig.soloMovement();
        eventChances = ClientUiConfig.soloEventChances();
        coop = ClientUiConfig.soloCoop();
        showOpponents = ClientUiConfig.soloShowOpponents();
        pressureSeconds = ClientUiConfig.soloPressureSeconds();
        duelStartHp = ClientUiConfig.soloDuelStartHp();
        duelTeams = ClientUiConfig.soloDuelTeams();
        shopEnabled = ClientUiConfig.soloShopEnabled();
    }

    static void persist() {
        ClientUiConfig.saveSoloConfig(mode, pool, rounds, seconds,
                size, movement, eventChances,
                coop, showOpponents, pressureSeconds,
                duelStartHp, duelTeams, shopEnabled);
    }

    static MatchConfig currentUnifiedConfig() {
        ensureLoaded();
        boolean squadMulti = MpClientState.isInActiveParty() && MpClientState.squadSize() >= 2;
        GameMode effectiveMode = (!squadMulti && mode == GameMode.DUELS) ? GameMode.CLASSIC : mode;
        return new MatchConfig(
                effectiveMode, pool, rounds, seconds, size, movement,
                SoloEvent.maskFromChances(eventChances),
                seed,
                squadMulti && effectiveMode != GameMode.DUELS && coop,
                squadMulti && showOpponents,
                squadMulti ? pressureSeconds : 0,
                duelStartHp,
                squadMulti && effectiveMode == GameMode.DUELS && duelTeams,
                eventChances,
                shopEnabled);
    }

    static MatchConfig currentPartyConfig() {
        ensureLoaded();
        return new MatchConfig(
                mode, pool, rounds, seconds, size, movement,
                SoloEvent.maskFromChances(eventChances),
                seed,
                mode != GameMode.DUELS && coop,
                showOpponents,
                pressureSeconds,
                duelStartHp,
                mode == GameMode.DUELS && duelTeams,
                eventChances,
                shopEnabled);
    }

    static String seed() { return seed; }

    static int eventChance(SoloEvent ev) {
        ensureLoaded();
        return SoloEvent.chanceOf(eventChances, ev);
    }

    static void setEventChance(SoloEvent ev, int chance) {
        ensureLoaded();
        java.util.List<Integer> next = new java.util.ArrayList<>(eventChances);
        while (next.size() < SoloEvent.values().length) next.add(0);
        next.set(ev.ordinal(), SoloEvent.snapChance(chance));
        eventChances = java.util.List.copyOf(next);
        persist();
    }

    static void setMode(GameMode next) {
        GameMode prev = mode;
        mode = next;
        if (next == GameMode.BULLSEYE && prev != GameMode.BULLSEYE) {
            coop = true;
            showOpponents = true;
            if (seconds == SoloRoundPayloads.ROUND_SECONDS) {
                seconds = 0;
            }
        }
        if (next.isLandmarkMode() && !prev.isLandmarkMode()) {
            size = ArenaSize.COMPACT;
        } else if (!next.isLandmarkMode() && prev.isLandmarkMode() && size == ArenaSize.COMPACT) {
            size = ArenaSize.SMALL;
        }
        persist();
    }
    static void setPool(LocationPool next) { pool = next; persist(); }
    static void setRounds(int next) { rounds = Math.clamp(next, SoloRoundPayloads.MIN_ROUNDS, SoloRoundPayloads.MAX_ROUNDS); persist(); }
    static void setSeconds(int next) { seconds = next; persist(); }
    static void setSize(ArenaSize next) { size = next; persist(); }
    static void setMovement(MovementRule next) { movement = next; persist(); }
    static void setSeed(String next) { seed = next == null ? "" : next; }
    static void setCoop(boolean next) { coop = next; showOpponents = next; persist(); }
    static void toggleShowOpponents() { showOpponents = !showOpponents; persist(); }
    static void setPressureSeconds(int next) { pressureSeconds = Math.clamp(next, 0, MatchConfig.MAX_PRESSURE_SECONDS); persist(); }
    static void setDuelStartHp(int next) { duelStartHp = Math.clamp(next, 1000, 20000); persist(); }
    static void setDuelTeams(boolean next) { duelTeams = next; persist(); }
    static boolean shopEnabled() { ensureLoaded(); return shopEnabled; }
    static void toggleShopEnabled() { ensureLoaded(); shopEnabled = !shopEnabled; persist(); }

    static void fallbackFromDuelsIfSolo() {
        if (!MpClientState.isInActiveParty() && mode == GameMode.DUELS) {
            mode = GameMode.CLASSIC;
        }
    }

    static void resetDefaults() {
        pool = LocationPool.WORLD;
        rounds = SoloRoundPayloads.ROUNDS;
        seconds = SoloRoundPayloads.ROUND_SECONDS;
        size = ArenaSize.SMALL;
        movement = MovementRule.FREE;
        eventChances = SoloEvent.defaultChances();
        seed = "";
        coop = false;
        showOpponents = false;
        pressureSeconds = MatchConfig.DEFAULT_PRESSURE_SECONDS;
        duelStartHp = MatchConfig.DEFAULT_DUEL_HP;
        duelTeams = false;
        shopEnabled = true;
        persist();
    }
}
