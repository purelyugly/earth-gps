package com.earthgps.net;

import com.earthgps.net.SoloRoundPayloads.MatchConfig;
import com.earthgps.profile.PlayerProfile.CountryMasterySummary;
import com.earthgps.profile.PlayerProfile.ProfileSummary;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Multiplayer payloads for Party room invitations/kicks, roster + career profile sync,
 * team assignment, live pins & pings, Duels HP state, and GeoGuessing inter-round countdown stage.
 */
public final class MpPayloads {
    public static final int STAGE_NORMAL = 0;
    public static final int STAGE_RESULT_VIEW = 1;
    public static final int STAGE_COUNTDOWN = 2;
    public static final int STAGE_WAITING_GEN = 3;

    public enum InviteReply { NOT_INVITED, PENDING, ACCEPTED, DECLINED }
    public enum LobbyActionType {
        OPEN_PARTY, INVITE_PLAYER, KICK_PLAYER, LEAVE_PARTY, UPDATE_CONFIG,
        ACCEPT_INVITE, DECLINE_INVITE, START_PARTY, CANCEL_INVITE,
        MAP_PING, JOIN_TEAM_A, JOIN_TEAM_B, TELEPORT_TO_TEAMMATE, TRANSFER_LEADER
    }

    public record PlayerRosterEntry(
            UUID id,
            String name,
            int color,
            boolean inMatch,
            boolean lockedIn,
            boolean readyNext,
            InviteReply inviteReply,
            int team, // 0 = none, 1 = Team A, 2 = Team B
            ProfileSummary profile
    ) {}

    public record LivePin(UUID playerId, String playerName, int color, double lat, double lon, boolean confirmed,
                          double radiusMeters, int bullseyeState) {
        public LivePin(UUID playerId, String playerName, int color, double lat, double lon, boolean confirmed) {
            this(playerId, playerName, color, lat, lon, confirmed, 0.0, 0);
        }
    }

    public record MapPing(UUID senderId, String senderName, int color, double lat, double lon, long createdAtMs) {}

    public record PlayerStanding(
            UUID id,
            String name,
            int color,
            boolean hasGuess,
            double guessLat,
            double guessLon,
            double meters,
            int roundPoints,
            int totalPoints,
            int streak,
            boolean countryCorrect,
            boolean expanded,
            boolean bestTeamPin,
            int team,
            double bullseyeRadiusMeters
    ) {
        public PlayerStanding(UUID id, String name, int color, boolean hasGuess, double guessLat, double guessLon,
                              double meters, int roundPoints, int totalPoints, int streak,
                              boolean countryCorrect, boolean expanded, boolean bestTeamPin, int team) {
            this(id, name, color, hasGuess, guessLat, guessLon, meters, roundPoints, totalPoints, streak,
                    countryCorrect, expanded, bestTeamPin, team, 0.0);
        }
    }

    public record DuelState(
            boolean active,
            int maxHp,
            int hpA,
            int hpB,
            int prevHpA,
            int prevHpB,
            int lastDamageA,
            int lastDamageB,
            double multiplier,
            int selfTeam,
            int winningTeam,
            boolean lockedA,
            boolean lockedB,
            String labelA,
            String labelB,
            UUID primaryIdA,
            UUID primaryIdB
    ) {
        public static final DuelState INACTIVE = new DuelState(
                false, 6000, 6000, 6000, 6000, 6000, 0, 0, 1.0, 0, 0, false, false, "", "", null, null);
    }

    public record ProfileUpload(ProfileSummary summary) implements CustomPacketPayload {
        public static final Type<ProfileUpload> TYPE = new Type<>(Identifier.fromNamespaceAndPath("earthgps", "mp_profile_upload_v1"));
        public static final StreamCodec<FriendlyByteBuf, ProfileUpload> CODEC = StreamCodec.of(
                (buf, p) -> writeSummary(buf, p.summary),
                buf -> new ProfileUpload(readSummary(buf)));

        @Override
        public Type<ProfileUpload> type() { return TYPE; }
    }

    public record LobbyAction(LobbyActionType action, UUID targetId, double lat, double lon, MatchConfig config) implements CustomPacketPayload {
        public LobbyAction(LobbyActionType action) { this(action, null, 0.0, 0.0, null); }
        public LobbyAction(LobbyActionType action, UUID targetId) { this(action, targetId, 0.0, 0.0, null); }
        public LobbyAction(LobbyActionType action, double lat, double lon) { this(action, null, lat, lon, null); }
        public LobbyAction(LobbyActionType action, MatchConfig config) { this(action, null, 0.0, 0.0, config); }

        public static final Type<LobbyAction> TYPE = new Type<>(Identifier.fromNamespaceAndPath("earthgps", "mp_lobby_action_v6"));
        public static final StreamCodec<FriendlyByteBuf, LobbyAction> CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeEnum(p.action);
                    buf.writeBoolean(p.targetId != null);
                    if (p.targetId != null) buf.writeUUID(p.targetId);
                    buf.writeDouble(p.lat);
                    buf.writeDouble(p.lon);
                    buf.writeBoolean(p.config != null);
                    if (p.config != null) p.config.write(buf);
                },
                buf -> {
                    LobbyActionType act = buf.readEnum(LobbyActionType.class);
                    UUID target = buf.readBoolean() ? buf.readUUID() : null;
                    double lat = buf.readDouble();
                    double lon = buf.readDouble();
                    MatchConfig cfg = buf.readBoolean() ? MatchConfig.read(buf) : null;
                    return new LobbyAction(act, target, lat, lon, cfg);
                });

        @Override
        public Type<LobbyAction> type() { return TYPE; }
    }

    public record RosterSync(
            List<PlayerRosterEntry> players,
            boolean inviteActive,
            UUID initiatorId,
            String initiatorName,
            MatchConfig inviteConfig
    ) implements CustomPacketPayload {
        public static final Type<RosterSync> TYPE = new Type<>(Identifier.fromNamespaceAndPath("earthgps", "mp_roster_sync_v5"));
        public static final StreamCodec<FriendlyByteBuf, RosterSync> CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeVarInt(p.players.size());
                    for (PlayerRosterEntry e : p.players) {
                        buf.writeUUID(e.id);
                        buf.writeUtf(e.name == null ? "" : e.name, 32);
                        buf.writeInt(e.color);
                        buf.writeBoolean(e.inMatch);
                        buf.writeBoolean(e.lockedIn);
                        buf.writeBoolean(e.readyNext);
                        buf.writeEnum(e.inviteReply == null ? InviteReply.NOT_INVITED : e.inviteReply);
                        buf.writeVarInt(e.team);
                        buf.writeBoolean(e.profile != null);
                        if (e.profile != null) writeSummary(buf, e.profile);
                    }
                    buf.writeBoolean(p.inviteActive);
                    buf.writeBoolean(p.initiatorId != null);
                    if (p.initiatorId != null) buf.writeUUID(p.initiatorId);
                    buf.writeUtf(p.initiatorName == null ? "" : p.initiatorName, 32);
                    (p.inviteConfig == null ? MatchConfig.DEFAULT : p.inviteConfig).write(buf);
                },
                buf -> {
                    int n = buf.readVarInt();
                    if (n < 0 || n > 64) throw new IllegalArgumentException("Invalid roster count");
                    List<PlayerRosterEntry> list = new ArrayList<>(n);
                    for (int i = 0; i < n; i++) {
                        UUID id = buf.readUUID();
                        String name = buf.readUtf(32);
                        int color = buf.readInt();
                        boolean inMatch = buf.readBoolean();
                        boolean lockedIn = buf.readBoolean();
                        boolean readyNext = buf.readBoolean();
                        InviteReply reply = buf.readEnum(InviteReply.class);
                        int team = buf.readVarInt();
                        ProfileSummary prof = buf.readBoolean() ? readSummary(buf) : null;
                        list.add(new PlayerRosterEntry(id, name, color, inMatch, lockedIn, readyNext, reply, team, prof));
                    }
                    boolean invActive = buf.readBoolean();
                    UUID initId = buf.readBoolean() ? buf.readUUID() : null;
                    String initName = buf.readUtf(32);
                    MatchConfig cfg = MatchConfig.read(buf);
                    return new RosterSync(List.copyOf(list), invActive, initId, initName, cfg);
                });

        @Override
        public Type<RosterSync> type() { return TYPE; }
    }

    public record MpRoundSync(
            boolean multiplayer,
            boolean coop,
            boolean hideOpponents,
            boolean selfLockedIn,
            boolean pressureActive,
            int lockedCount,
            int totalParticipants,
            int interStage,       // STAGE_NORMAL / RESULT_VIEW / COUNTDOWN / WAITING_GEN
            int stageSecondsLeft, // countdown seconds
            int nextRoundNumber,
            UUID leaderId,
            List<LivePin> livePins,
            List<MapPing> mapPings,
            List<PlayerStanding> standings,
            List<List<PlayerStanding>> roundHistory,
            DuelState duel
    ) implements CustomPacketPayload {
        public static final MpRoundSync EMPTY = new MpRoundSync(
                false, false, false, false, false, 0, 0, STAGE_NORMAL, 0, 1, null,
                List.of(), List.of(), List.of(), List.of(), DuelState.INACTIVE);

        public List<PlayerStanding> standingsForRound(int index) {
            if (index >= 0 && index < roundHistory.size()) {
                return roundHistory.get(index);
            }
            return standings;
        }

        public static final Type<MpRoundSync> TYPE = new Type<>(Identifier.fromNamespaceAndPath("earthgps", "mp_round_sync_v6"));
        public static final StreamCodec<FriendlyByteBuf, MpRoundSync> CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeBoolean(p.multiplayer);
                    buf.writeBoolean(p.coop);
                    buf.writeBoolean(p.hideOpponents);
                    buf.writeBoolean(p.selfLockedIn);
                    buf.writeBoolean(p.pressureActive);
                    buf.writeVarInt(p.lockedCount);
                    buf.writeVarInt(p.totalParticipants);
                    buf.writeVarInt(p.interStage);
                    buf.writeVarInt(p.stageSecondsLeft);
                    buf.writeVarInt(p.nextRoundNumber);
                    buf.writeBoolean(p.leaderId != null);
                    if (p.leaderId != null) buf.writeUUID(p.leaderId);
                    buf.writeVarInt(p.livePins.size());
                    for (LivePin lp : p.livePins) {
                        buf.writeUUID(lp.playerId);
                        buf.writeUtf(lp.playerName, 32);
                        buf.writeInt(lp.color);
                        buf.writeDouble(lp.lat);
                        buf.writeDouble(lp.lon);
                        buf.writeBoolean(lp.confirmed);
                        buf.writeDouble(lp.radiusMeters);
                        buf.writeVarInt(lp.bullseyeState);
                    }
                    buf.writeVarInt(p.mapPings.size());
                    for (MapPing mp : p.mapPings) {
                        buf.writeUUID(mp.senderId);
                        buf.writeUtf(mp.senderName, 32);
                        buf.writeInt(mp.color);
                        buf.writeDouble(mp.lat);
                        buf.writeDouble(mp.lon);
                        buf.writeLong(mp.createdAtMs);
                    }
                    writeStandingsList(buf, p.standings);
                    buf.writeVarInt(p.roundHistory.size());
                    for (List<PlayerStanding> roundList : p.roundHistory) {
                        writeStandingsList(buf, roundList);
                    }
                    DuelState d = p.duel == null ? DuelState.INACTIVE : p.duel;
                    buf.writeBoolean(d.active);
                    if (d.active) {
                        buf.writeVarInt(d.maxHp);
                        buf.writeVarInt(d.hpA);
                        buf.writeVarInt(d.hpB);
                        buf.writeVarInt(d.prevHpA);
                        buf.writeVarInt(d.prevHpB);
                        buf.writeVarInt(d.lastDamageA);
                        buf.writeVarInt(d.lastDamageB);
                        buf.writeDouble(d.multiplier);
                        buf.writeVarInt(d.selfTeam);
                        buf.writeVarInt(d.winningTeam);
                        buf.writeBoolean(d.lockedA);
                        buf.writeBoolean(d.lockedB);
                        buf.writeUtf(d.labelA == null ? "" : d.labelA, 32);
                        buf.writeUtf(d.labelB == null ? "" : d.labelB, 32);
                        buf.writeBoolean(d.primaryIdA != null);
                        if (d.primaryIdA != null) buf.writeUUID(d.primaryIdA);
                        buf.writeBoolean(d.primaryIdB != null);
                        if (d.primaryIdB != null) buf.writeUUID(d.primaryIdB);
                    }
                },
                buf -> {
                    boolean mp = buf.readBoolean();
                    boolean coop = buf.readBoolean();
                    boolean hide = buf.readBoolean();
                    boolean selfLocked = buf.readBoolean();
                    boolean pressure = buf.readBoolean();
                    int locked = buf.readVarInt();
                    int total = buf.readVarInt();
                    int stage = buf.readVarInt();
                    int stageSecs = buf.readVarInt();
                    int nextRound = buf.readVarInt();
                    UUID leaderId = buf.readBoolean() ? buf.readUUID() : null;
                    int lpCount = buf.readVarInt();
                    if (lpCount < 0 || lpCount > 64) throw new IllegalArgumentException("Invalid live pin count");
                    List<LivePin> livePins = new ArrayList<>(lpCount);
                    for (int i = 0; i < lpCount; i++) {
                        livePins.add(new LivePin(buf.readUUID(), buf.readUtf(32), buf.readInt(),
                                buf.readDouble(), buf.readDouble(), buf.readBoolean(),
                                buf.readDouble(), buf.readVarInt()));
                    }
                    int pingCount = buf.readVarInt();
                    if (pingCount < 0 || pingCount > 32) throw new IllegalArgumentException("Invalid ping count");
                    List<MapPing> pings = new ArrayList<>(pingCount);
                    for (int i = 0; i < pingCount; i++) {
                        pings.add(new MapPing(buf.readUUID(), buf.readUtf(32), buf.readInt(),
                                buf.readDouble(), buf.readDouble(), buf.readLong()));
                    }
                    List<PlayerStanding> standings = readStandingsList(buf);
                    int histCount = buf.readVarInt();
                    if (histCount < 0 || histCount > 64) throw new IllegalArgumentException("Invalid round history count");
                    List<List<PlayerStanding>> history = new ArrayList<>(histCount);
                    for (int i = 0; i < histCount; i++) {
                        history.add(readStandingsList(buf));
                    }
                    DuelState duel = DuelState.INACTIVE;
                    if (buf.readBoolean()) {
                        int maxHp = buf.readVarInt(), hpA = buf.readVarInt(), hpB = buf.readVarInt();
                        int prevA = buf.readVarInt(), prevB = buf.readVarInt();
                        int dmgA = buf.readVarInt(), dmgB = buf.readVarInt();
                        double mult = buf.readDouble();
                        int selfT = buf.readVarInt(), winT = buf.readVarInt();
                        boolean lockA = buf.readBoolean(), lockB = buf.readBoolean();
                        String lblA = buf.readUtf(32), lblB = buf.readUtf(32);
                        UUID idA = buf.readBoolean() ? buf.readUUID() : null;
                        UUID idB = buf.readBoolean() ? buf.readUUID() : null;
                        duel = new DuelState(true, maxHp, hpA, hpB, prevA, prevB, dmgA, dmgB,
                                mult, selfT, winT, lockA, lockB, lblA, lblB, idA, idB);
                    }
                    return new MpRoundSync(mp, coop, hide, selfLocked, pressure, locked, total,
                            stage, stageSecs, nextRound, leaderId,
                            List.copyOf(livePins), List.copyOf(pings), standings, List.copyOf(history), duel);
                });

        @Override
        public Type<MpRoundSync> type() { return TYPE; }
    }

    private static void writeStandingsList(FriendlyByteBuf buf, List<PlayerStanding> list) {
        buf.writeVarInt(list.size());
        for (PlayerStanding st : list) {
            buf.writeUUID(st.id);
            buf.writeUtf(st.name, 32);
            buf.writeInt(st.color);
            buf.writeBoolean(st.hasGuess);
            buf.writeDouble(st.guessLat);
            buf.writeDouble(st.guessLon);
            buf.writeDouble(st.meters);
            buf.writeVarInt(st.roundPoints);
            buf.writeVarInt(st.totalPoints);
            buf.writeVarInt(st.streak);
            buf.writeBoolean(st.countryCorrect);
            buf.writeBoolean(st.expanded);
            buf.writeBoolean(st.bestTeamPin);
            buf.writeVarInt(st.team);
            buf.writeDouble(st.bullseyeRadiusMeters);
        }
    }

    private static List<PlayerStanding> readStandingsList(FriendlyByteBuf buf) {
        int stCount = buf.readVarInt();
        if (stCount < 0 || stCount > 64) throw new IllegalArgumentException("Invalid standings count");
        List<PlayerStanding> standings = new ArrayList<>(stCount);
        for (int i = 0; i < stCount; i++) {
            standings.add(new PlayerStanding(
                    buf.readUUID(), buf.readUtf(32), buf.readInt(),
                    buf.readBoolean(), buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readVarInt(), buf.readVarInt(), buf.readVarInt(),
                    buf.readBoolean(), buf.readBoolean(), buf.readBoolean(), buf.readVarInt(), buf.readDouble()));
        }
        return List.copyOf(standings);
    }

    private static void writeSummary(FriendlyByteBuf buf, ProfileSummary s) {
        buf.writeUtf(s.profileId() == null ? "" : s.profileId(), 48);
        buf.writeUtf(s.displayName() == null ? "" : s.displayName(), 32);
        buf.writeVarInt(s.matchesPlayed());
        buf.writeVarInt(s.roundsPlayed());
        buf.writeVarLong(s.totalPlaySeconds());
        buf.writeVarInt(s.avgRoundPoints());
        buf.writeVarInt(s.perfect5kRounds());
        buf.writeVarInt(s.bestStreak());
        buf.writeUtf(s.favoriteMode() == null ? "" : s.favoriteMode(), 24);
        buf.writeUtf(s.favoritePool() == null ? "" : s.favoritePool(), 24);
        buf.writeVarInt(s.mpWins());
        buf.writeVarInt(s.mpLosses());
        writeCountryList(buf, s.bestCountries());
        writeCountryList(buf, s.worstCountries());
    }

    private static ProfileSummary readSummary(FriendlyByteBuf buf) {
        return new ProfileSummary(
                buf.readUtf(48), buf.readUtf(32),
                buf.readVarInt(), buf.readVarInt(), buf.readVarLong(),
                buf.readVarInt(), buf.readVarInt(), buf.readVarInt(),
                buf.readUtf(24), buf.readUtf(24),
                buf.readVarInt(), buf.readVarInt(),
                readCountryList(buf), readCountryList(buf));
    }

    private static void writeCountryList(FriendlyByteBuf buf, List<CountryMasterySummary> list) {
        int n = list == null ? 0 : Math.min(8, list.size());
        buf.writeVarInt(n);
        for (int i = 0; i < n; i++) {
            CountryMasterySummary c = list.get(i);
            buf.writeUtf(c.iso2() == null ? "" : c.iso2(), 4);
            buf.writeVarInt(c.seen());
            buf.writeVarInt(c.hits());
            buf.writeVarInt(c.avgPoints());
        }
    }

    private static List<CountryMasterySummary> readCountryList(FriendlyByteBuf buf) {
        int n = buf.readVarInt();
        if (n < 0 || n > 16) throw new IllegalArgumentException("Invalid country summary count");
        List<CountryMasterySummary> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            out.add(new CountryMasterySummary(buf.readUtf(4), buf.readVarInt(), buf.readVarInt(), buf.readVarInt()));
        }
        return List.copyOf(out);
    }

    private MpPayloads() {}
}
