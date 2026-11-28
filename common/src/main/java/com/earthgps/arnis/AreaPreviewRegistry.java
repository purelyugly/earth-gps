package com.earthgps.arnis;

import com.earthgps.config.GeoZone;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** One short-lived selection per player; confirmation consumes it exactly once. */
final class AreaPreviewRegistry {
    static final long LIFETIME_MS = 120_000;
    record Selection(AreaPreviewModel model, GeoZone zone, long expiresAt, int selectedSpan) {
        Selection select(int span) { return new Selection(model, zone, expiresAt, span); }
    }
    private final Map<UUID, Selection> selections = new HashMap<>();

    void put(UUID owner, AreaPreviewModel model, GeoZone zone, long now) {
        selections.put(owner, new Selection(model, zone, now + LIFETIME_MS, 0));
    }

    Selection get(UUID owner, String token, long now) {
        Selection selection = selections.get(owner);
        if (selection != null && now >= selection.expiresAt()) {
            selections.remove(owner);
            return null;
        }
        return selection != null && selection.model().token().equals(token) ? selection : null;
    }

    Selection select(UUID owner, String token, int span, long now) {
        Selection selection = get(owner, token, now);
        if (selection == null || !AreaPreviewModel.validSpan(span)) return null;
        selection = selection.select(span);
        selections.put(owner, selection);
        return selection;
    }

    Selection consume(UUID owner, String token, int span, long now) {
        Selection selection = get(owner, token, now);
        if (selection == null || selection.selectedSpan() != span || !AreaPreviewModel.validSpan(span)) return null;
        selections.remove(owner);
        return selection;
    }

    boolean update(UUID owner, String token, AreaPreviewModel model, long now) {
        Selection selection = get(owner, token, now);
        if (selection == null || !model.token().equals(token)) return false;
        selections.put(owner, new Selection(model, selection.zone(), now + LIFETIME_MS, selection.selectedSpan()));
        return true;
    }

    void touch(UUID owner, String token, long now) {
        Selection selection = get(owner, token, now);
        if (selection != null) selections.put(owner, new Selection(selection.model(), selection.zone(), now + LIFETIME_MS, selection.selectedSpan()));
    }

    void remove(UUID owner, String token) {
        Selection selection = selections.get(owner);
        if (selection != null && selection.model().token().equals(token)) selections.remove(owner);
    }

    void remove(UUID owner) { selections.remove(owner); }
    void clear() { selections.clear(); }
}
