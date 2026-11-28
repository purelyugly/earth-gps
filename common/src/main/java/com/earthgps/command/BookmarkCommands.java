package com.earthgps.command;

import com.earthgps.EarthGpsContext;
import com.earthgps.bookmark.BookmarkManager;
import com.earthgps.geo.MercatorProjection;
import com.earthgps.http.GeoCacheManager;
import com.earthgps.http.NominatimGeocoder;
import com.earthgps.i18n.ModMessages;
import com.earthgps.net.ServerNotifier;
import com.earthgps.net.ToastNotifyPayload.Kind;
import com.earthgps.util.ServerMc;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.Locale;

public final class BookmarkCommands {
    private final EarthGpsContext ctx;

    public BookmarkCommands(EarthGpsContext ctx) {
        this.ctx = ctx;
    }

    public int handleAdd(CommandSourceStack source, String rawName) {
        CommandGuard.PlayerWorld pw = ctx.commandGuard().requireOverworldWorld(source);
        if (pw == null) return 0;

        ModMessages msg = ctx.messages();
        String name = rawName != null ? rawName.trim() : "";
        if (name.isEmpty()) {
            ServerNotifier.notifyOrChatFailure(source, Kind.ERROR, "bookmark",
                    msg.text(pw.lang(), "earthgps.bookmark.empty_name", ChatFormatting.RED));
            return 0;
        }
        if (name.length() > 32) {
            name = name.substring(0, 32).trim();
        }

        ServerPlayer player = pw.player();
        int bx = (int) Math.floor(player.getX());
        int bz = (int) Math.floor(player.getZ());
        MercatorProjection.GpsCoords gps = pw.worldInfo().toGpsAtWorld(player.getX(), player.getZ());

        String cachedAddr = "";
        GeoCacheManager.CacheLookup<NominatimGeocoder.ReverseResult> cached =
                ctx.geocoder().getCachedReverse(gps.lat(), gps.lon(), pw.lang());
        if (cached.hit() && cached.value() != null) {
            cachedAddr = cached.value().shortLabel();
        }

        BookmarkManager.Bookmark bookmark = new BookmarkManager.Bookmark(name, bx, bz, gps.lat(), gps.lon(), cachedAddr);
        BookmarkManager.AddResult result = ctx.bookmarks().add(source.getServer(), player.getUUID(), bookmark);

        if (result == BookmarkManager.AddResult.LIMIT_REACHED) {
            ServerNotifier.notifyOrChatFailure(source, Kind.ERROR, "bookmark",
                    msg.styled(pw.lang(), "earthgps.bookmark.limit", ChatFormatting.RED, ChatFormatting.WHITE,
                            String.valueOf(BookmarkManager.MAX_BOOKMARKS_PER_PLAYER)));
            return 0;
        }

        String finalName = name;
        String key = (result == BookmarkManager.AddResult.UPDATED)
                ? "earthgps.bookmark.updated" : "earthgps.bookmark.saved";
        ServerNotifier.notifyOrChatSuccess(source, Kind.BOOKMARK, "bookmark",
                msg.styled(pw.lang(), key, ChatFormatting.GREEN, ChatFormatting.WHITE, finalName), false);

        if (cachedAddr.isEmpty()) {
            ctx.httpClient().runAsync(() -> {
                NominatimGeocoder.ReverseResult rev = ctx.geocoder().reverse(gps.lat(), gps.lon(), pw.lang());
                if (rev != null && !rev.shortLabel().isBlank()) {
                    BookmarkManager.Bookmark enriched = new BookmarkManager.Bookmark(
                            finalName, bx, bz, gps.lat(), gps.lon(), rev.shortLabel());
                    ctx.bookmarks().add(source.getServer(), player.getUUID(), enriched);
                }
            });
        }
        return 1;
    }

    public int handleAddAt(CommandSourceStack source, String rawName, double lat, double lon) {
        CommandGuard.PlayerWorld pw = ctx.commandGuard().requireOverworldWorld(source);
        if (pw == null) return 0;

        ModMessages msg = ctx.messages();
        String name = rawName != null ? rawName.trim() : "";
        if (name.isEmpty()) {
            name = String.format(Locale.US, "%.4f, %.4f", lat, lon);
        }
        if (name.length() > 32) {
            name = name.substring(0, 32).trim();
        }

        ServerPlayer player = pw.player();
        var zone = pw.worldInfo().zoneForGps(lat, lon);
        if (zone == null) zone = pw.worldInfo().zoneForBlock(player.getX(), player.getZ());
        MercatorProjection.BlockPos2D pos = zone.toWorldBlock(lat, lon);

        String cachedAddr = "";
        GeoCacheManager.CacheLookup<NominatimGeocoder.ReverseResult> cached =
                ctx.geocoder().getCachedReverse(lat, lon, pw.lang());
        if (cached.hit() && cached.value() != null) {
            cachedAddr = cached.value().shortLabel();
        }

        BookmarkManager.Bookmark bookmark = new BookmarkManager.Bookmark(name, pos.x(), pos.z(), lat, lon, cachedAddr);
        BookmarkManager.AddResult result = ctx.bookmarks().add(source.getServer(), player.getUUID(), bookmark);
        if (result == BookmarkManager.AddResult.LIMIT_REACHED) {
            ServerNotifier.notifyOrChatFailure(source, Kind.ERROR, "bookmark",
                    msg.styled(pw.lang(), "earthgps.bookmark.limit", ChatFormatting.RED, ChatFormatting.WHITE,
                            String.valueOf(BookmarkManager.MAX_BOOKMARKS_PER_PLAYER)));
            return 0;
        }

        String finalName = name;
        String key = (result == BookmarkManager.AddResult.UPDATED)
                ? "earthgps.bookmark.updated" : "earthgps.bookmark.saved";
        ServerNotifier.notifyOrChatSuccess(source, Kind.BOOKMARK, "bookmark",
                msg.styled(pw.lang(), key, ChatFormatting.GREEN, ChatFormatting.WHITE, finalName), false);
        return 1;
    }

    public int handleList(CommandSourceStack source) {
        ServerPlayer player = ctx.commandGuard().requirePlayer(source);
        if (player == null) return 0;

        ModMessages msg = ctx.messages();
        String lang = msg.langOf(player);
        List<BookmarkManager.Bookmark> list = ctx.bookmarks().list(source.getServer(), player.getUUID());
        if (list.isEmpty()) {
            ServerNotifier.notifyOrChatSuccess(source, Kind.INFO, "bookmark",
                    msg.text(lang, "earthgps.bookmark.empty", ChatFormatting.YELLOW), false);
            return 1;
        }

        String header = msg.raw(lang, "earthgps.bookmark.list_header", String.valueOf(list.size()));
        if (ServerNotifier.tryToast(source, Kind.BOOKMARK, "bookmark", header, list.get(0).name(), 3800)) {
            return 1;
        }

        boolean canTp = ServerMc.hasOp(source);
        source.sendSuccess(() -> msg.styled(lang, "earthgps.bookmark.list_header", ChatFormatting.GOLD, ChatFormatting.WHITE,
                String.valueOf(list.size())), false);

        for (int i = 0; i < list.size(); i++) {
            BookmarkManager.Bookmark b = list.get(i);
            MutableComponent row = Component.literal(" " + (i + 1) + ". ").withStyle(ChatFormatting.YELLOW)
                    .append(Component.literal(b.name()).withStyle(ChatFormatting.WHITE));
            if (b.address() != null && !b.address().isBlank()) {
                row.append(Component.literal(" (" + b.address() + ")").withStyle(ChatFormatting.GRAY));
            }
            if (canTp) {
                row.append(Component.literal(" ").append(
                        msg.text(lang, "earthgps.command.nearby.btn_tp", ChatFormatting.GREEN)
                                .withStyle(s -> s.withUnderlined(true)
                                        .withClickEvent(new ClickEvent.RunCommand(
                                                String.format(Locale.US, "/gps tpll %.6f %.6f", b.lat(), b.lon())))
                                        .withHoverEvent(new HoverEvent.ShowText(
                                                msg.text(lang, "earthgps.command.nearby.click_tp", ChatFormatting.GREEN))))));
            }
            row.append(Component.literal(" ").append(
                    msg.text(lang, "earthgps.command.nearby.btn_route", ChatFormatting.GOLD)
                            .withStyle(s -> s.withUnderlined(true)
                                    .withClickEvent(new ClickEvent.RunCommand(
                                            String.format(Locale.US, "/gps route ll %.6f %.6f", b.lat(), b.lon())))
                                    .withHoverEvent(new HoverEvent.ShowText(
                                            msg.text(lang, "earthgps.command.nearby.click_route", ChatFormatting.GOLD))))));
            source.sendSuccess(() -> row, false);
        }
        return 1;
    }

    public int handleRemove(CommandSourceStack source, String name) {
        ServerPlayer player = ctx.commandGuard().requirePlayer(source);
        if (player == null) return 0;

        ModMessages msg = ctx.messages();
        String lang = msg.langOf(player);
        if (ctx.bookmarks().remove(source.getServer(), player.getUUID(), name)) {
            ServerNotifier.notifyOrChatSuccess(source, Kind.INFO, "bookmark",
                    msg.styled(lang, "earthgps.bookmark.removed",
                            ChatFormatting.GREEN, ChatFormatting.WHITE, name), false);
            return 1;
        }
        ServerNotifier.notifyOrChatFailure(source, Kind.ERROR, "bookmark",
                msg.styled(lang, "earthgps.bookmark.not_found",
                        ChatFormatting.RED, ChatFormatting.WHITE, name));
        return 0;
    }
}
