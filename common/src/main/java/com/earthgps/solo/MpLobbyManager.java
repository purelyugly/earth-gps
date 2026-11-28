package com.earthgps.solo;

import com.earthgps.game.MatchLobby;
import com.earthgps.net.MpPayloads.InviteReply;
import com.earthgps.net.MpPayloads.PlayerRosterEntry;
import com.earthgps.net.MpPayloads.RosterSync;
import com.earthgps.net.SoloRoundPayloads.GameMode;
import com.earthgps.net.SoloRoundPayloads.MatchConfig;
import com.earthgps.profile.PlayerProfile.ProfileSummary;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import com.earthgps.platform.EarthGpsServices;
import com.earthgps.util.ServerMc;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manages online player career profiles, pin colors, and explicit-invite Party rooms
 * (leader invites individual players, can kick pending/joined members, and manually clicks Start when all ready).
 */
final class MpLobbyManager {
    private static final int[] PLAYER_PALETTE = {
            0xFFA78BFA, 0xFF4ADE80, 0xFF38BDF8, 0xFFFBBF24, 0xFFFB7185,
            0xFF2DD4BF, 0xFFC084FC, 0xFFFB923C, 0xFFA3E635, 0xFFF472B6
    };

    private final Map<UUID, ProfileSummary> profiles = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> colors = new LinkedHashMap<>();

    private boolean inviteActive;
    private UUID initiatorId;
    private String initiatorName = "";
    private MatchConfig inviteConfig = MatchConfig.DEFAULT;
    private final Map<UUID, InviteReply> inviteReplies = new LinkedHashMap<>();
    private final Map<UUID, Integer> inviteTeams = new LinkedHashMap<>();

    void reset() {
        cancelInvite();
    }

    int colorOf(UUID id) {
        return colors.computeIfAbsent(id, k -> PLAYER_PALETTE[colors.size() % PLAYER_PALETTE.length]);
    }

    void updateProfile(ServerPlayer player, ProfileSummary summary) {
        if (player == null || summary == null) return;
        profiles.put(player.getUUID(), summary);
    }

    boolean isInviteActive() { return inviteActive; }
    UUID initiatorId() { return initiatorId; }
    MatchConfig inviteConfig() { return inviteConfig; }

    /** Opens a Party room with ONLY the initiator joined; other players start as NOT_INVITED. */
    void openParty(ServerPlayer initiator, MatchConfig config) {
        inviteActive = true;
        initiatorId = initiator.getUUID();
        initiatorName = ServerMc.playerName(initiator);
        inviteConfig = config == null ? MatchConfig.DEFAULT : config;
        inviteReplies.clear();
        inviteTeams.clear();
        inviteReplies.put(initiatorId, InviteReply.ACCEPTED);
        if (inviteConfig.mode() == GameMode.DUELS) {
            inviteTeams.put(initiatorId, 1);
        }
    }

    /** Restores an existing party intact (all previous members remain ACCEPTED with their teams). */
    void restoreParty(ServerPlayer leader, MatchConfig config, List<UUID> memberIds, Map<UUID, Integer> teams) {
        if (leader == null) return;
        inviteActive = true;
        initiatorId = leader.getUUID();
        initiatorName = ServerMc.playerName(leader);
        inviteConfig = config == null ? MatchConfig.DEFAULT : config;
        inviteReplies.clear();
        inviteTeams.clear();
        inviteReplies.put(initiatorId, InviteReply.ACCEPTED);
        for (UUID id : memberIds) {
            inviteReplies.put(id, InviteReply.ACCEPTED);
        }
        if (inviteConfig.mode() == GameMode.DUELS) {
            int idx = 0;
            for (UUID id : inviteReplies.keySet()) {
                int t = teams != null ? teams.getOrDefault(id, 0) : 0;
                inviteTeams.put(id, (t == 1 || t == 2) ? t : ((idx % 2 == 0) ? 1 : 2));
                idx++;
            }
        }
    }

    void invitePlayer(UUID targetId) {
        if (!inviteActive || targetId == null || targetId.equals(initiatorId)) return;
        InviteReply cur = inviteReplies.getOrDefault(targetId, InviteReply.NOT_INVITED);
        if (cur == InviteReply.NOT_INVITED || cur == InviteReply.DECLINED) {
            inviteReplies.put(targetId, InviteReply.PENDING);
            if (inviteConfig.mode() == GameMode.DUELS) {
                int countA = countTeam(1);
                int countB = countTeam(2);
                inviteTeams.put(targetId, countB < countA ? 2 : 1);
            }
        }
    }

    void kickPlayer(UUID targetId) {
        if (!inviteActive || targetId == null || targetId.equals(initiatorId)) return;
        inviteReplies.remove(targetId);
        inviteTeams.remove(targetId);
        dissolveIfSolo();
    }

    void transferLeader(MinecraftServer server, UUID newLeaderId) {
        if (!inviteActive || server == null || newLeaderId == null || newLeaderId.equals(initiatorId)) return;
        if (inviteReplies.get(newLeaderId) != InviteReply.ACCEPTED) return;
        ServerPlayer next = server.getPlayerList().getPlayer(newLeaderId);
        if (next == null || next.hasDisconnected()) return;
        initiatorId = newLeaderId;
        initiatorName = ServerMc.playerName(next);
    }

    void leaveParty(UUID playerId) {
        if (!inviteActive || playerId == null) return;
        if (playerId.equals(initiatorId)) {
            cancelInvite();
            return;
        }
        inviteReplies.remove(playerId);
        inviteTeams.remove(playerId);
        dissolveIfSolo();
    }

    private void dissolveIfSolo() {
        if (!inviteActive) return;
        for (Map.Entry<UUID, InviteReply> e : inviteReplies.entrySet()) {
            if (e.getKey().equals(initiatorId)) continue;
            if (e.getValue() == InviteReply.PENDING || e.getValue() == InviteReply.ACCEPTED) {
                return;
            }
        }
        cancelInvite();
    }

    /** Updates mode/format/settings inside an active party without disbanding or re-inviting members. */
    void updateConfig(MatchConfig newConfig) {
        if (!inviteActive || newConfig == null) return;
        inviteConfig = newConfig;
        if (inviteConfig.mode() == GameMode.DUELS) {
            int idx = 0;
            for (Map.Entry<UUID, InviteReply> e : inviteReplies.entrySet()) {
                if (e.getValue() == InviteReply.ACCEPTED || e.getValue() == InviteReply.PENDING) {
                    int existing = inviteTeams.getOrDefault(e.getKey(), 0);
                    if (existing != 1 && existing != 2) {
                        inviteTeams.put(e.getKey(), (idx % 2 == 0) ? 1 : 2);
                    }
                    idx++;
                }
            }
            // Ensure Team A and Team B are both populated if 2+ players are in party
            if (countTeam(1) == 0 || countTeam(2) == 0) {
                int i = 0;
                for (Map.Entry<UUID, InviteReply> e : inviteReplies.entrySet()) {
                    if (e.getValue() == InviteReply.ACCEPTED || e.getValue() == InviteReply.PENDING) {
                        inviteTeams.put(e.getKey(), (i % 2 == 0) ? 1 : 2);
                        i++;
                    }
                }
            }
        }
    }

    void recordReply(UUID playerId, InviteReply reply) {
        if (!inviteActive || playerId == null || playerId.equals(initiatorId)) return;
        if (!inviteReplies.containsKey(playerId)) return;
        inviteReplies.put(playerId, reply);
        if (reply == InviteReply.DECLINED) {
            inviteReplies.remove(playerId);
            inviteTeams.remove(playerId);
            dissolveIfSolo();
        }
    }

    void setTeam(UUID playerId, int team) {
        if (!inviteActive || playerId == null || (team != 1 && team != 2)) return;
        if (inviteConfig.mode() != GameMode.DUELS) return;
        InviteReply cur = inviteReplies.getOrDefault(playerId, InviteReply.NOT_INVITED);
        if (cur == InviteReply.NOT_INVITED) return;
        inviteTeams.put(playerId, team);
        if (cur == InviteReply.PENDING) {
            inviteReplies.put(playerId, InviteReply.ACCEPTED);
        }
    }

    int teamOf(UUID playerId) {
        return inviteTeams.getOrDefault(playerId, 0);
    }

    /**
     * Strict start readiness check:
     * - Zero PENDING invites (leader must wait or kick pending players)
     * - At least 2 ACCEPTED online players
     * - For DUELS: at least 1 ACCEPTED player on Team A and 1 on Team B
     */
    boolean canStartParty(MinecraftServer server) {
        if (!inviteActive || server == null) return false;
        int accepted = 0;
        int teamA = 0;
        int teamB = 0;
        for (Map.Entry<UUID, InviteReply> e : inviteReplies.entrySet()) {
            ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
            if (p == null || !MatchLobby.contains(p.level())) continue;
            if (e.getValue() == InviteReply.PENDING) return false;
            if (e.getValue() == InviteReply.ACCEPTED) {
                accepted++;
                int t = inviteTeams.getOrDefault(e.getKey(), 0);
                if (t == 1) teamA++;
                else if (t == 2) teamB++;
            }
        }
        if (accepted < 2) return false;
        return inviteConfig.mode() != GameMode.DUELS || (teamA >= 1 && teamB >= 1);
    }

    List<ServerPlayer> collectAccepted(MinecraftServer server) {
        List<ServerPlayer> out = new ArrayList<>();
        if (server == null) return out;
        if (initiatorId != null) {
            ServerPlayer init = server.getPlayerList().getPlayer(initiatorId);
            if (init != null && MatchLobby.contains(init.level())) out.add(init);
        }
        for (Map.Entry<UUID, InviteReply> e : inviteReplies.entrySet()) {
            if (e.getKey().equals(initiatorId) || e.getValue() != InviteReply.ACCEPTED) continue;
            ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
            if (p != null && MatchLobby.contains(p.level())) out.add(p);
        }
        return out;
    }

    void cancelInvite() {
        inviteActive = false;
        initiatorId = null;
        initiatorName = "";
        inviteConfig = MatchConfig.DEFAULT;
        inviteReplies.clear();
        inviteTeams.clear();
    }

    void onPlayerLogout(UUID id) {
        profiles.remove(id);
        if (!inviteActive) return;
        if (id.equals(initiatorId)) {
            cancelInvite();
            return;
        }
        inviteReplies.remove(id);
        inviteTeams.remove(id);
        dissolveIfSolo();
    }

    private int countTeam(int team) {
        int c = 0;
        for (Map.Entry<UUID, InviteReply> e : inviteReplies.entrySet()) {
            if ((e.getValue() == InviteReply.ACCEPTED || e.getValue() == InviteReply.PENDING)
                    && inviteTeams.getOrDefault(e.getKey(), 0) == team) {
                c++;
            }
        }
        return c;
    }

    void broadcastRoster(MinecraftServer server, Map<UUID, PlayerMatchState> participants) {
        if (server == null) return;
        List<ServerPlayer> online = lobbyPlayers(server);
        List<PlayerRosterEntry> entries = new ArrayList<>(online.size());
        for (ServerPlayer p : online) {
            UUID id = p.getUUID();
            PlayerMatchState ps = participants.get(id);
            InviteReply reply = inviteActive
                    ? inviteReplies.getOrDefault(id, InviteReply.NOT_INVITED)
                    : InviteReply.NOT_INVITED;
            int team = ps != null ? ps.team : (inviteActive ? inviteTeams.getOrDefault(id, 0) : 0);
            entries.add(new PlayerRosterEntry(
                    id,
                    ServerMc.playerName(p),
                    colorOf(id),
                    ps != null,
                    ps != null && ps.confirmed,
                    ps != null && ps.readyNext,
                    reply,
                    team,
                    profiles.get(id)
            ));
        }
        RosterSync pkt = new RosterSync(
                List.copyOf(entries),
                inviteActive,
                initiatorId,
                initiatorName,
                inviteConfig
        );
        for (ServerPlayer p : online) {
            EarthGpsServices.network().sendToPlayerIfSupported(p, pkt);
        }
    }

    static List<ServerPlayer> lobbyPlayers(MinecraftServer server) {
        if (server == null) return List.of();
        List<ServerPlayer> out = new ArrayList<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (MatchLobby.contains(p.level())) out.add(p);
        }
        return out;
    }
}
