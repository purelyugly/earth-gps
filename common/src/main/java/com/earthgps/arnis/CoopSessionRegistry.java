package com.earthgps.arnis;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class CoopSessionRegistry {
    static final long SESSION_TTL_MS = 60_000L;

    public record Participant(UUID workerId, String displayName, boolean isHost) {
        boolean matches(UUID playerId, boolean isSingleplayerHost) {
            if (RemoteWorkerRegistry.HOST_WORKER_ID.equals(workerId)) {
                return isSingleplayerHost;
            }
            return workerId.equals(playerId);
        }
    }

    public record CoopSession(
            String id,
            UUID requesterId,
            String requesterName,
            ArnisJobQueue.AreaRequest request,
            List<Participant> accepted,
            List<Participant> pending,
            long expiresAtMs
    ) {
        public CoopSession {
            accepted = List.copyOf(accepted);
            pending = List.copyOf(pending);
        }

        public int totalCount() {
            return accepted.size() + pending.size();
        }

        public boolean canStartNow() {
            return accepted.size() >= 2;
        }
    }

    public enum ResponseOutcome {
        IGNORED,
        JOINED_WAIT,
        READY_TO_START,
        DECLINED_WAIT,
        CANCELLED_NOT_ENOUGH
    }

    public record ResponseResult(ResponseOutcome outcome, CoopSession session, String responderName) {}

    private final Map<String, CoopSession> sessions = new ConcurrentHashMap<>();

    public synchronized CoopSession create(
            UUID requesterId,
            String requesterName,
            ArnisJobQueue.AreaRequest request,
            Participant selfParticipant,
            List<Participant> invitees,
            long nowMs
    ) {
        pruneExpired(nowMs);
        List<Participant> accepted = new ArrayList<>();
        if (selfParticipant != null) {
            accepted.add(selfParticipant);
        }
        List<Participant> pending = new ArrayList<>(invitees);
        if (accepted.size() + pending.size() < 2 || pending.isEmpty()) {
            return null;
        }
        String id = UUID.randomUUID().toString().replace("-", "").substring(0, 6);
        CoopSession session = new CoopSession(id, requesterId, requesterName, request, accepted, pending, nowMs + SESSION_TTL_MS);
        sessions.put(id, session);
        return session;
    }

    public synchronized ResponseResult accept(String id, UUID responderId, boolean responderIsHost, long nowMs) {
        pruneExpired(nowMs);
        CoopSession current = sessions.get(id);
        if (current == null) {
            return new ResponseResult(ResponseOutcome.IGNORED, null, null);
        }
        Participant matched = findPending(current, responderId, responderIsHost);
        if (matched == null) {
            return new ResponseResult(ResponseOutcome.IGNORED, null, null);
        }

        List<Participant> nextAccepted = new ArrayList<>(current.accepted());
        nextAccepted.add(matched);
        List<Participant> nextPending = new ArrayList<>(current.pending());
        nextPending.remove(matched);

        CoopSession updated = new CoopSession(current.id(), current.requesterId(), current.requesterName(),
                current.request(), nextAccepted, nextPending, current.expiresAtMs());

        if (nextPending.isEmpty()) {
            sessions.remove(id);
            ResponseOutcome outcome = updated.canStartNow()
                    ? ResponseOutcome.READY_TO_START
                    : ResponseOutcome.CANCELLED_NOT_ENOUGH;
            return new ResponseResult(outcome, updated, matched.displayName());
        }
        sessions.put(id, updated);
        return new ResponseResult(ResponseOutcome.JOINED_WAIT, updated, matched.displayName());
    }

    public synchronized ResponseResult decline(String id, UUID responderId, boolean responderIsHost, long nowMs) {
        pruneExpired(nowMs);
        CoopSession current = sessions.get(id);
        if (current == null) {
            return new ResponseResult(ResponseOutcome.IGNORED, null, null);
        }
        Participant matched = findPending(current, responderId, responderIsHost);
        if (matched == null) {
            return new ResponseResult(ResponseOutcome.IGNORED, null, null);
        }

        List<Participant> nextPending = new ArrayList<>(current.pending());
        nextPending.remove(matched);

        CoopSession updated = new CoopSession(current.id(), current.requesterId(), current.requesterName(),
                current.request(), current.accepted(), nextPending, current.expiresAtMs());

        if (updated.totalCount() < 2) {
            sessions.remove(id);
            return new ResponseResult(ResponseOutcome.CANCELLED_NOT_ENOUGH, updated, matched.displayName());
        }
        if (nextPending.isEmpty()) {
            sessions.remove(id);
            return new ResponseResult(ResponseOutcome.READY_TO_START, updated, matched.displayName());
        }
        sessions.put(id, updated);
        return new ResponseResult(ResponseOutcome.DECLINED_WAIT, updated, matched.displayName());
    }

    public synchronized CoopSession consumeForStart(String id, UUID requesterId, long nowMs) {
        pruneExpired(nowMs);
        CoopSession current = sessions.get(id);
        if (current == null || !current.requesterId().equals(requesterId) || !current.canStartNow()) {
            return null;
        }
        return sessions.remove(id);
    }

    public synchronized void removePlayer(UUID playerId, boolean isHost) {
        sessions.values().removeIf(s -> s.requesterId().equals(playerId));
        for (String id : List.copyOf(sessions.keySet())) {
            CoopSession s = sessions.get(id);
            if (s == null) continue;
            List<Participant> nextAccepted = s.accepted().stream().filter(p -> !p.matches(playerId, isHost)).toList();
            List<Participant> nextPending = s.pending().stream().filter(p -> !p.matches(playerId, isHost)).toList();
            if (nextAccepted.size() + nextPending.size() < 2) {
                sessions.remove(id);
            } else if (nextAccepted.size() != s.accepted().size() || nextPending.size() != s.pending().size()) {
                sessions.put(id, new CoopSession(s.id(), s.requesterId(), s.requesterName(),
                        s.request(), nextAccepted, nextPending, s.expiresAtMs()));
            }
        }
    }

    public synchronized void clear() {
        sessions.clear();
    }

    private void pruneExpired(long nowMs) {
        sessions.values().removeIf(s -> s.expiresAtMs() <= nowMs);
    }

    private static Participant findPending(CoopSession session, UUID responderId, boolean responderIsHost) {
        for (Participant p : session.pending()) {
            if (p.matches(responderId, responderIsHost)) {
                return p;
            }
        }
        return null;
    }
}
