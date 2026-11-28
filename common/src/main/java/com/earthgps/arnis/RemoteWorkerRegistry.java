package com.earthgps.arnis;

import com.earthgps.util.ServerMc;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class RemoteWorkerRegistry {
    public static final UUID HOST_WORKER_ID = new UUID(0L, 0L);
    private static final long CHOICE_TTL_MS = 90_000L;
    private static final long OFFER_TTL_MS = 60_000L;

    public record WorkerInfo(UUID playerId, String playerName, String version) {}

    public record WorkerCandidate(UUID workerId, String displayName, boolean isHost) {}

    public record PendingChoice(
            String id,
            UUID requesterId,
            String requesterName,
            ArnisJobQueue.Request request,
            long expiresAtMs
    ) {}

    public record PendingOffer(
            String id,
            UUID requesterId,
            String requesterName,
            UUID targetWorkerId,
            String targetWorkerName,
            ArnisJobQueue.Request request,
            long expiresAtMs
    ) {}

    private final Map<UUID, WorkerInfo> remoteWorkers = new ConcurrentHashMap<>();
    private final Map<String, PendingChoice> choices = new ConcurrentHashMap<>();
    private final Map<String, PendingOffer> offers = new ConcurrentHashMap<>();

    public void register(UUID playerId, String playerName, boolean available, String version) {
        if (!available) {
            remoteWorkers.remove(playerId);
            return;
        }
        remoteWorkers.put(playerId, new WorkerInfo(playerId, playerName, version != null ? version : ""));
    }

    public void unregister(UUID playerId) {
        remoteWorkers.remove(playerId);
        choices.values().removeIf(c -> c.requesterId().equals(playerId));
        offers.values().removeIf(o -> o.requesterId().equals(playerId) || o.targetWorkerId().equals(playerId));
    }

    public boolean hasRemoteWorker(UUID playerId) {
        return remoteWorkers.containsKey(playerId);
    }

    public WorkerInfo getRemoteWorker(UUID playerId) {
        return remoteWorkers.get(playerId);
    }

    public List<WorkerInfo> listRemoteWorkers() {
        return new ArrayList<>(remoteWorkers.values());
    }

    public List<WorkerCandidate> otherAvailableWorkers(MinecraftServer server, ServerPlayer requester, boolean hostHasArnis) {
        List<WorkerCandidate> result = new ArrayList<>();
        UUID requesterId = requester.getUUID();
        boolean requesterIsHost = ServerMc.isSingleplayerOwner(server, requester);

        if (!requesterIsHost && hostHasArnis) {
            ServerPlayer hostPlayer = findSingleplayerHost(server);
            if (hostPlayer != null) {
                result.add(new WorkerCandidate(HOST_WORKER_ID, ServerMc.playerName(hostPlayer), true));
            }
        }

        for (WorkerInfo info : remoteWorkers.values()) {
            if (info.playerId().equals(requesterId)) continue;
            if (server != null) {
                ServerPlayer online = server.getPlayerList().getPlayer(info.playerId());
                if (online == null || online.hasDisconnected()) continue;
                if (ServerMc.isSingleplayerOwner(server, online)) continue;
            }
            result.add(new WorkerCandidate(info.playerId(), info.playerName(), false));
        }
        return result;
    }

    public PendingChoice createChoice(UUID requesterId, String requesterName, ArnisJobQueue.Request request) {
        pruneExpired();
        String id = shortToken();
        PendingChoice choice = new PendingChoice(id, requesterId, requesterName, request, System.currentTimeMillis() + CHOICE_TTL_MS);
        choices.put(id, choice);
        return choice;
    }

    public PendingChoice consumeChoice(String choiceId, UUID expectedRequester) {
        pruneExpired();
        PendingChoice choice = choices.get(choiceId);
        if (choice == null || !choice.requesterId().equals(expectedRequester)) {
            return null;
        }
        return choices.remove(choiceId);
    }

    public PendingOffer createOffer(PendingChoice choice, UUID targetWorkerId, String targetWorkerName) {
        pruneExpired();
        String id = shortToken();
        PendingOffer offer = new PendingOffer(
                id, choice.requesterId(), choice.requesterName(),
                targetWorkerId, targetWorkerName, choice.request(),
                System.currentTimeMillis() + OFFER_TTL_MS);
        offers.put(id, offer);
        return offer;
    }

    public PendingOffer consumeOffer(String offerId, UUID expectedAcceptor, boolean acceptorIsSingleplayerHost) {
        pruneExpired();
        PendingOffer offer = offers.get(offerId);
        if (offer == null) return null;
        boolean matchesDirect = offer.targetWorkerId().equals(expectedAcceptor);
        boolean matchesHost = offer.targetWorkerId().equals(HOST_WORKER_ID) && acceptorIsSingleplayerHost;
        if (!matchesDirect && !matchesHost) {
            return null;
        }
        return offers.remove(offerId);
    }

    public ServerPlayer resolveTargetPlayer(MinecraftServer server, UUID workerId) {
        if (server == null) return null;
        if (HOST_WORKER_ID.equals(workerId)) {
            return findSingleplayerHost(server);
        }
        return server.getPlayerList().getPlayer(workerId);
    }

    public void clearAll() {
        remoteWorkers.clear();
        choices.clear();
        offers.clear();
    }

    private void pruneExpired() {
        long now = System.currentTimeMillis();
        choices.values().removeIf(c -> c.expiresAtMs() < now);
        offers.values().removeIf(o -> o.expiresAtMs() < now);
    }

    private static ServerPlayer findSingleplayerHost(MinecraftServer server) {
        if (server == null) return null;
        for (ServerPlayer sp : server.getPlayerList().getPlayers()) {
            if (!sp.hasDisconnected() && ServerMc.isSingleplayerOwner(server, sp)) {
                return sp;
            }
        }
        return null;
    }

    private static String shortToken() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 6);
    }
}
