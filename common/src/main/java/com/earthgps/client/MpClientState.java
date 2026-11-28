package com.earthgps.client;

import com.earthgps.net.MpPayloads;
import com.earthgps.net.MpPayloads.InviteReply;
import com.earthgps.net.MpPayloads.LobbyAction;
import com.earthgps.net.MpPayloads.LobbyActionType;
import com.earthgps.net.MpPayloads.MapPing;
import com.earthgps.net.MpPayloads.MpRoundSync;
import com.earthgps.net.MpPayloads.PlayerRosterEntry;
import com.earthgps.net.MpPayloads.ProfileUpload;
import com.earthgps.net.MpPayloads.RosterSync;
import com.earthgps.net.SoloRoundPayloads.GameMode;
import com.earthgps.net.SoloRoundPayloads.MatchConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.player.Player;
import com.earthgps.platform.EarthGpsServices;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Client-side multiplayer state: synced lobby roster & career profiles, Party room invites/kicks,
 * live round standings/pins/pings, GeoGuessing inter-round countdown triggers, and true zero-leak
 * client-side opponent hiding (no model, no nameplate, no foot shadow, teammates always visible).
 */
public final class MpClientState {
    private static RosterSync roster = new RosterSync(List.of(), false, null, "", MatchConfig.DEFAULT);
    private static MpRoundSync roundSync = MpRoundSync.EMPTY;
    private static boolean prevInvitePendingForSelf = false;
    private static boolean prevPressureActive = false;
    private static int prevPingCount = 0;
    private static int prevInterStage = MpPayloads.STAGE_NORMAL;
    private static int prevCountdownSecond = -1;
    private static long countdownDigitNs = 0L;
    private static long resultStageStartNs = 0L;
    private static final Set<UUID> clientHiddenPlayers = new HashSet<>();

    private MpClientState() {}

    public static void onConnect() {
        Minecraft.getInstance().execute(MpClientState::uploadLocalProfile);
    }

    public static void onDisconnect() {
        roster = new RosterSync(List.of(), false, null, "", MatchConfig.DEFAULT);
        roundSync = MpRoundSync.EMPTY;
        prevInvitePendingForSelf = false;
        prevPressureActive = false;
        prevPingCount = 0;
        prevInterStage = MpPayloads.STAGE_NORMAL;
        prevCountdownSecond = -1;
        countdownDigitNs = 0L;
        resultStageStartNs = 0L;
        clientHiddenPlayers.clear();
    }

    /**
     * Client-side entity invisibility removes vanilla ground shadows for hidden opponents
     * without affecting 2v2 teammates or leaking translucency.
     */
    public static void onClientTick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            clientHiddenPlayers.clear();
            return;
        }
        UUID selfId = mc.player.getUUID();
        for (Player other : mc.level.players()) {
            if (other == null || selfId.equals(other.getUUID())) continue;
            boolean hide = shouldHideOtherPlayer(other);
            if (hide) {
                if (!other.isInvisible()) other.setInvisible(true);
                clientHiddenPlayers.add(other.getUUID());
            } else if (clientHiddenPlayers.remove(other.getUUID())) {
                other.setInvisible(false);
            }
        }
    }

    public static boolean shouldHideOtherPlayer(Player entity) {
        return entity != null && shouldHidePlayerId(entity.getUUID());
    }

    public static boolean shouldHidePlayerId(UUID otherId) {
        if (otherId == null || !roundSync.multiplayer() || !roundSync.hideOpponents()) return false;
        // Once you confirm your guess and enter flying inspect mode (or during result/countdown), see everyone!
        if (roundSync.selfLockedIn() || roundSync.interStage() != MpPayloads.STAGE_NORMAL) return false;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || otherId.equals(mc.player.getUUID())) return false;
        var duel = roundSync.duel();
        if (duel != null && duel.active() && duel.selfTeam() != 0) {
            int otherTeam = teamOf(otherId);
            if (otherTeam == duel.selfTeam()) return false;
        }
        return true;
    }

    public static int teamOf(UUID playerId) {
        if (playerId == null) return 0;
        for (PlayerRosterEntry e : roster.players()) {
            if (playerId.equals(e.id())) return e.team();
        }
        return 0;
    }

    public static void uploadLocalProfile() {
        EarthGpsServices.network().sendToServerIfSupported(new ProfileUpload(ClientPlayerProfile.get().toSummary()));
    }

    public static void sendAction(LobbyActionType type) {
        sendTargetAction(type, null);
    }

    public static void sendTargetAction(LobbyActionType type, UUID targetId) {
        sendTargetAction(type, targetId, null);
    }

    public static void sendTargetAction(LobbyActionType type, UUID targetId, MatchConfig config) {
        EarthGpsServices.network().sendToServerIfSupported(new LobbyAction(type, targetId, 0.0, 0.0, config));
    }

    public static void sendAction(LobbyActionType type, double lat, double lon) {
        EarthGpsServices.network().sendToServerIfSupported(new LobbyAction(type, null, lat, lon, null));
    }

    public static void sendConfigAction(LobbyActionType type, MatchConfig config) {
        EarthGpsServices.network().sendToServerIfSupported(new LobbyAction(type, null, 0.0, 0.0, config));
    }

    public static boolean isMatchLeader() {
        if (!roundSync.multiplayer()) return true;
        if (roundSync.leaderId() == null) return true;
        Minecraft mc = Minecraft.getInstance();
        return mc.player != null && mc.player.getUUID().equals(roundSync.leaderId());
    }

    public static void receiveRoster(RosterSync incoming) {
        if (incoming == null) return;
        roster = incoming;
        boolean pendingNow = isPendingInviteForSelf();
        if (pendingNow && !prevInvitePendingForSelf) {
            Minecraft.getInstance().getSoundManager().play(
                    SimpleSoundInstance.forUI(SoundEvents.EXPERIENCE_ORB_PICKUP, 1.25f, 0.35f));
        }
        prevInvitePendingForSelf = pendingNow;
        com.earthgps.client.ui.SoloRoundScreen.onMpStateUpdated();
    }

    public static void receiveRoundSync(MpRoundSync incoming) {
        if (incoming == null) return;
        Minecraft mc = Minecraft.getInstance();
        if (incoming.pressureActive() && !prevPressureActive) {
            mc.getSoundManager().play(
                    SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_PLING.value(), 1.35f, 0.55f));
        }
        if (incoming.mapPings().size() > prevPingCount && !incoming.mapPings().isEmpty()) {
            mc.getSoundManager().play(
                    SimpleSoundInstance.forUI(SoundEvents.AMETHYST_BLOCK_CHIME, 1.3f, 0.45f));
        }

        int newStage = incoming.interStage();
        if (newStage == MpPayloads.STAGE_RESULT_VIEW && prevInterStage != MpPayloads.STAGE_RESULT_VIEW) {
            resultStageStartNs = System.nanoTime();
            if (incoming.duel() != null && incoming.duel().active()
                    && (incoming.duel().lastDamageA() > 0 || incoming.duel().lastDamageB() > 0)) {
                mc.getSoundManager().play(
                        SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_BASS.value(), 0.72f, 0.55f));
            }
        }
        if (newStage == MpPayloads.STAGE_COUNTDOWN) {
            if (prevInterStage != MpPayloads.STAGE_COUNTDOWN) {
                if (mc.gui.screen() instanceof com.earthgps.client.ui.SoloRoundScreen) {
                    mc.gui.setScreen(null);
                }
            }
            int sec = incoming.stageSecondsLeft();
            if (sec > 0 && sec != prevCountdownSecond) {
                prevCountdownSecond = sec;
                countdownDigitNs = System.nanoTime();
                float pitch = 1.0f + (5 - Math.clamp(sec, 1, 5)) * 0.11f;
                mc.getSoundManager().play(
                        SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_HAT.value(), pitch, 0.55f));
                if (sec <= 3) {
                    mc.getSoundManager().play(
                            SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_CHIME.value(), 0.92f + (3 - sec) * 0.18f, 0.35f));
                }
            }
        } else {
            prevCountdownSecond = -1;
            if (newStage == MpPayloads.STAGE_WAITING_GEN && prevInterStage == MpPayloads.STAGE_RESULT_VIEW
                    && mc.gui.screen() instanceof com.earthgps.client.ui.SoloRoundScreen) {
                mc.gui.setScreen(null);
            }
        }

        prevInterStage = newStage;
        prevPressureActive = incoming.pressureActive();
        prevPingCount = incoming.mapPings().size();
        roundSync = incoming;
        com.earthgps.client.ui.SoloRoundScreen.onMpStateUpdated();
    }

    public static RosterSync roster() { return roster; }
    public static MpRoundSync roundSync() { return roundSync; }
    public static List<PlayerRosterEntry> players() { return roster.players(); }
    public static boolean hasMultiplePlayers() { return roster.players().size() >= 2; }
    public static boolean isInviteActive() { return roster.inviteActive(); }

    /**
     * Only the leader and players who are actively invited (PENDING) or joined (ACCEPTED)
     * should see the Party room screen. Uninvited players stay undisturbed in the normal lobby.
     */
    public static boolean isPartyVisibleToSelf() {
        if (!roster.inviteActive()) return false;
        if (isSelfInitiator()) return true;
        InviteReply self = selfInviteReply();
        return self == InviteReply.PENDING || self == InviteReply.ACCEPTED;
    }

    /** True when the player is an accepted guest (non-leader) inside an active party. */
    public static boolean isJoinedPartyGuest() {
        return roster.inviteActive() && !isSelfInitiator() && selfInviteReply() == InviteReply.ACCEPTED;
    }

    /** True when the local player is in an active party (either as leader or accepted member). */
    public static boolean isInActiveParty() {
        return roster.inviteActive() && (isSelfInitiator() || selfInviteReply() == InviteReply.ACCEPTED);
    }

    /** Number of accepted + pending members in the current squad (1 when solo). */
    public static int squadSize() {
        if (!isInActiveParty()) return 1;
        int count = 0;
        for (PlayerRosterEntry e : roster.players()) {
            if (e.inviteReply() == InviteReply.ACCEPTED || e.inviteReply() == InviteReply.PENDING) {
                count++;
            }
        }
        return Math.max(1, count);
    }
    public static long countdownDigitNs() { return countdownDigitNs; }
    public static long resultStageStartNs() { return resultStageStartNs; }

    public static boolean isSelfInitiator() {
        Minecraft mc = Minecraft.getInstance();
        return roster.inviteActive() && mc.player != null && mc.player.getUUID().equals(roster.initiatorId());
    }

    public static boolean isPendingInviteForSelf() {
        if (!roster.inviteActive() || isSelfInitiator()) return false;
        return selfInviteReply() == InviteReply.PENDING;
    }

    public static InviteReply selfInviteReply() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return InviteReply.NOT_INVITED;
        UUID self = mc.player.getUUID();
        for (PlayerRosterEntry e : roster.players()) {
            if (self.equals(e.id())) return e.inviteReply();
        }
        return InviteReply.NOT_INVITED;
    }

    public static boolean canStartParty() {
        return startBlockReasonKey() == null;
    }

    public static String startBlockReasonKey() {
        if (!roster.inviteActive()) return "mp.start_blocked_players";
        int pending = 0;
        int accepted = 0;
        int teamA = 0;
        int teamB = 0;
        boolean duel = roster.inviteConfig().mode() == GameMode.DUELS;
        for (PlayerRosterEntry e : roster.players()) {
            if (e.inviteReply() == InviteReply.PENDING) pending++;
            if (e.inviteReply() == InviteReply.ACCEPTED) {
                accepted++;
                if (e.team() == 1) teamA++;
                else if (e.team() == 2) teamB++;
            }
        }
        if (pending > 0) return "mp.start_blocked_pending";
        if (accepted < 2) return "mp.start_blocked_players";
        if (duel && (teamA < 1 || teamB < 1)) return "mp.start_blocked_teams";
        return null;
    }

    public static List<MapPing> activePings() {
        long now = System.currentTimeMillis();
        return roundSync.mapPings().stream()
                .filter(p -> now - p.createdAtMs() <= 4500L)
                .toList();
    }
}
