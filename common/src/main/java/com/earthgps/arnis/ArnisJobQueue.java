package com.earthgps.arnis;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;

public final class ArnisJobQueue {
    public static final int MAX_TOTAL_QUEUED = 10;
    public static final int MAX_PER_PLAYER = 3;

    public sealed interface Request permits AreaRequest, RectRequest, TpGenRequest {
        UUID requesterId();
        String requesterName();
        String lang();
        String previewLabel();
    }

    public record AreaRequest(
            UUID requesterId,
            String requesterName,
            String lang,
            double x,
            double z,
            float yRot,
            int gridSpan,
            boolean aheadIfSingle,
            boolean forceRegenerate,
            String previewLabel
    ) implements Request {}

    public record RectRequest(
            UUID requesterId,
            String requesterName,
            String lang,
            int zoneId,
            WorldTileGrid.TileRect localRect,
            boolean forceRegenerate,
            String previewLabel,
            String barLabel
    ) implements Request {}

    public record TpGenRequest(
            UUID requesterId,
            String requesterName,
            String lang,
            double lat,
            double lon,
            String label,
            int gridSpan,
            String previewLabel
    ) implements Request {}

    public enum EnqueueStatus {
        QUEUED,
        QUEUE_FULL,
        PLAYER_LIMIT
    }

    public record EnqueueResult(EnqueueStatus status, int position) {}

    private final Deque<Request> queue = new ArrayDeque<>();

    public synchronized EnqueueResult enqueue(Request request) {
        return enqueue(request, false);
    }

    public synchronized EnqueueResult enqueue(Request request, boolean bypassLimits) {
        if (!bypassLimits) {
            if (queue.size() >= MAX_TOTAL_QUEUED) {
                return new EnqueueResult(EnqueueStatus.QUEUE_FULL, -1);
            }
            int playerCount = 0;
            for (Request r : queue) {
                if (r.requesterId().equals(request.requesterId())) {
                    playerCount++;
                }
            }
            if (playerCount >= MAX_PER_PLAYER) {
                return new EnqueueResult(EnqueueStatus.PLAYER_LIMIT, -1);
            }
        }
        queue.addLast(request);
        return new EnqueueResult(EnqueueStatus.QUEUED, queue.size());
    }

    public synchronized Request pollNext() {
        return queue.pollFirst();
    }

    public synchronized int cancelForPlayer(UUID playerId) {
        int removed = 0;
        Iterator<Request> it = queue.iterator();
        while (it.hasNext()) {
            if (it.next().requesterId().equals(playerId)) {
                it.remove();
                removed++;
            }
        }
        return removed;
    }

    public synchronized int size() {
        return queue.size();
    }

    public synchronized List<Request> snapshot() {
        return new ArrayList<>(queue);
    }

    public synchronized void clear() {
        queue.clear();
    }
}
