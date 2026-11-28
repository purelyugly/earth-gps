package com.earthgps.client;

import com.earthgps.client.ui.SoloRoundScreen;
import com.earthgps.net.SoloShopPayloads.ShopItem;
import com.earthgps.net.SoloShopPayloads.Sync;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.Level;

/**
 * Client cache for current round GeoGuessing Shop status and purchased intel.
 */
public final class ClientShopState {
    private static Level boundLevel;
    private static Sync sync = Sync.EMPTY;

    private ClientShopState() {}

    public static void updateLevel(Level level) {
        if (boundLevel != level) {
            boundLevel = level;
            sync = Sync.EMPTY;
        }
    }

    public static void receive(Sync incoming) {
        Minecraft mc = Minecraft.getInstance();
        boundLevel = mc.level;
        sync = incoming == null ? Sync.EMPTY : incoming;
        SoloRoundScreen.onShopStateUpdated();
    }

    public static void clear() {
        sync = Sync.EMPTY;
    }

    public static Sync sync() {
        return sync;
    }

    public static boolean isShopEnabled() {
        return sync.shopEnabled();
    }

    public static boolean has(ShopItem item) {
        return item != null && item.isPurchased(sync.purchasedMask());
    }

    public static int penaltyPct() {
        return sync.penaltyPct();
    }

    public static boolean hasTimeZone() {
        return has(ShopItem.TIMEZONE);
    }

    public static int utcOffsetSeconds() {
        return sync.utcOffsetSeconds();
    }

    public static double tzCenterLon() {
        return sync.tzCenterLon();
    }

    public static boolean hasAnyIntel() {
        return sync.purchasedMask() != 0;
    }
}
