package com.earthgps.net;

import com.earthgps.net.ToastNotifyPayload.Kind;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.function.Supplier;

/**
 * Sends HUD toasts to EarthGPS clients instead of emitting chat messages.
 * Falls back to standard Minecraft chat only when the recipient is console/vanilla.
 */
public final class ServerNotifier {
    private static final int DEFAULT_DURATION_MS = 3200;
    private static final int ALERT_DURATION_MS = 4200;

    private ServerNotifier() {}

    public static boolean send(
            ServerPlayer player, Kind kind, String replaceKey, String title, String subtitle, int durationMs
    ) {
        if (player == null || player.hasDisconnected() || !EarthGpsNetworking.canSendToast(player)) {
            return false;
        }
        String cleanTitle = title != null ? title.trim() : "";
        String cleanSub = subtitle != null ? subtitle.trim() : "";
        if (cleanTitle.isEmpty() && cleanSub.isEmpty()) return true;
        EarthGpsNetworking.sendToastNotify(player, new ToastNotifyPayload(kind, replaceKey, cleanTitle, cleanSub, durationMs));
        return true;
    }

    public static boolean send(ServerPlayer player, Kind kind, String replaceKey, String rawMessage) {
        String[] parts = splitMessage(rawMessage);
        return send(player, kind, replaceKey, parts[0], parts[1], defaultDuration(kind));
    }

    public static boolean tryToast(
            CommandSourceStack source, Kind kind, String replaceKey, String title, String subtitle, int durationMs
    ) {
        if (source != null && source.getEntity() instanceof ServerPlayer player) {
            return send(player, kind, replaceKey, title, subtitle, durationMs);
        }
        return false;
    }

    public static boolean tryToast(CommandSourceStack source, Kind kind, String replaceKey, String rawMessage) {
        String[] parts = splitMessage(rawMessage);
        return tryToast(source, kind, replaceKey, parts[0], parts[1], defaultDuration(kind));
    }

    public static void notifyOrChatSuccess(
            CommandSourceStack source,
            Kind kind,
            String replaceKey,
            String title,
            String subtitle,
            int durationMs,
            Supplier<Component> fallbackChat,
            boolean broadcastOps
    ) {
        if (tryToast(source, kind, replaceKey, title, subtitle, durationMs)) return;
        if (source != null && fallbackChat != null) {
            source.sendSuccess(fallbackChat, broadcastOps);
        }
    }

    public static void notifyOrChatSuccess(
            CommandSourceStack source, Kind kind, String replaceKey, Component message, boolean broadcastOps
    ) {
        if (message == null) return;
        if (tryToast(source, kind, replaceKey, message.getString())) return;
        if (source != null) {
            source.sendSuccess(() -> message, broadcastOps);
        }
    }

    public static void notifyOrChatFailure(
            CommandSourceStack source, Kind kind, String replaceKey, Component message
    ) {
        if (message == null) return;
        if (tryToast(source, kind, replaceKey, message.getString())) return;
        if (source != null) {
            source.sendFailure(message);
        }
    }

    public static void notifyOrChatPlayer(
            ServerPlayer player, Kind kind, String replaceKey, Component message
    ) {
        if (player == null || player.hasDisconnected() || message == null) return;
        if (send(player, kind, replaceKey, message.getString())) return;
        player.sendSystemMessage(message);
    }

    public static void notifyOrChatPlayer(
            ServerPlayer player,
            Kind kind,
            String replaceKey,
            String title,
            String subtitle,
            int durationMs,
            Component fallbackChat
    ) {
        if (player == null || player.hasDisconnected()) return;
        if (send(player, kind, replaceKey, title, subtitle, durationMs)) return;
        if (fallbackChat != null) {
            player.sendSystemMessage(fallbackChat);
        }
    }

    private static int defaultDuration(Kind kind) {
        return (kind == Kind.ERROR || kind == Kind.WARNING) ? ALERT_DURATION_MS : DEFAULT_DURATION_MS;
    }

    private static String[] splitMessage(String raw) {
        if (raw == null) return new String[] { "", "" };
        String text = raw.replace('\r', ' ').replace('\n', ' ').trim();
        int colon = text.indexOf(": ");
        if (colon > 0 && colon <= 32 && colon + 2 < text.length()) {
            return new String[] { text.substring(0, colon).trim(), text.substring(colon + 2).trim() };
        }
        return new String[] { text, "" };
    }
}
