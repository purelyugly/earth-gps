package com.earthgps.arnis;

import com.earthgps.EarthGpsContext;
import com.earthgps.config.GeoZone;
import com.earthgps.config.WorldGeoConfig;
import com.earthgps.menu.GpsHubService;
import com.earthgps.net.AreaPreviewPayload;
import com.earthgps.net.AreaScreenActionPayload;
import com.earthgps.net.ServerNotifier;
import com.earthgps.net.ToastNotifyPayload.Kind;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import com.earthgps.platform.EarthGpsServices;
import com.earthgps.util.ServerMc;

import java.util.List;
import java.util.UUID;

public final class AreaPreviewService {
    public record State(AreaPreviewModel model, int span) {}

    private final EarthGpsContext ctx;
    private final AreaPreviewRegistry registry = new AreaPreviewRegistry();

    public AreaPreviewService(EarthGpsContext ctx) { this.ctx = ctx; }

    public int open(CommandSourceStack source, boolean regenerate, int selectedSpan) {
        if (selectedSpan != 0 && !AreaPreviewModel.validSpan(selectedSpan)) return 0;
        ServerPlayer player = player(source);
        if (player == null) return 0;
        var info = ctx.worldConfig().getWorldInfo(source.getServer());
        if (info == null) {
            ServerNotifier.notifyOrChatFailure(source, Kind.ERROR, "arnis",
                    ctx.messages().text(ctx.messages().langOf(player), "earthgps.command.no_config", ChatFormatting.RED));
            return 0;
        }
        GeoZone zone = info.zoneForBlock(player.getX(), player.getZ());
        int tile = ctx.hostGenConfig().defaultTileSize();
        int ox = zone.gridOriginX(tile);
        int oz = zone.gridOriginZ(tile);
        var anchor = WorldTileGrid.tileContaining((int) Math.floor(player.getX() - zone.offsetX()),
                (int) Math.floor(player.getZ() - zone.offsetZ()), tile, ox, oz);
        String token = UUID.randomUUID().toString().replace("-", "");
        var model = coverage(new AreaPreviewModel(token, anchor.centerX() + zone.offsetX(), anchor.centerZ() + zone.offsetZ(),
                zone.offsetX(), zone.offsetZ(), ox, oz, tile, regenerate, List.of()), info);
        if (model == null) return unavailable(source, "earthgps.preview.too_complex");
        int span = selectedSpan == 0 ? 1 : selectedSpan;
        registry.put(player.getUUID(), model, zone, System.currentTimeMillis());
        registry.select(player.getUUID(), token, span, System.currentTimeMillis());
        openUi(player, model, span);
        return 1;
    }

    public State state(ServerPlayer player, String token) {
        var selection = registry.get(player.getUUID(), token, System.currentTimeMillis());
        return selection == null ? null : new State(selection.model(), selection.selectedSpan());
    }

    public boolean resize(ServerPlayer player, String token, int span) {
        var selection = registry.select(player.getUUID(), token, span, System.currentTimeMillis());
        if (selection == null) return false;
        registry.touch(player.getUUID(), token, System.currentTimeMillis());
        sendPreview(player, selection.model(), selection.selectedSpan(), false, "");
        return true;
    }

    public boolean canUseHuge(MinecraftServer server) {
        return ctx.arnisService().availableWorkerCount(server) >= 2;
    }

    public boolean move(ServerPlayer player, String token, int dx, int dz) {
        var selection = registry.get(player.getUUID(), token, System.currentTimeMillis());
        if (selection == null || Math.abs(dx) + Math.abs(dz) != 1) return false;
        return updatePosition(player, token, selection, selection.model().shifted(dx, dz));
    }

    public boolean moveTo(ServerPlayer player, String token, int worldX, int worldZ) {
        var selection = registry.get(player.getUUID(), token, System.currentTimeMillis());
        if (selection == null) return false;
        var model = selection.model();
        var anchor = WorldTileGrid.tileContaining(worldX - model.offsetX(), worldZ - model.offsetZ(),
                model.tileSize(), model.gridOriginX(), model.gridOriginZ());
        double targetX = anchor.centerX() + model.offsetX();
        double targetZ = anchor.centerZ() + model.offsetZ();
        if (targetX == model.x() && targetZ == model.z()) return true;
        return updatePosition(player, token, selection, model.at(targetX, targetZ));
    }

    public void handleScreenAction(ServerPlayer player, AreaScreenActionPayload payload) {
        if (!ServerMc.hasOp(player) || player.level().dimension() != Level.OVERWORLD) return;
        String token = payload.token();
        switch (payload.action()) {
            case RESIZE -> {
                if (!resize(player, token, payload.arg1())) {
                    var current = state(player, token);
                    if (current != null && payload.arg1() == 9) {
                        sendPreview(player, current.model(), current.span(), false, "requires_two");
                    }
                }
            }
            case MOVE -> {
                if (!move(player, token, payload.arg1(), payload.arg2())) {
                    var current = state(player, token);
                    if (current != null) {
                        sendPreview(player, current.model(), current.span(), false, "move_blocked");
                    }
                }
            }
            case MOVE_TO -> {
                if (!moveTo(player, token, payload.arg1(), payload.arg2())) {
                    var current = state(player, token);
                    if (current != null) {
                        sendPreview(player, current.model(), current.span(), false, "move_blocked");
                    }
                }
            }
            case RESET -> {
                var current = state(player, token);
                if (current != null) {
                    open(player.createCommandSourceStack(), current.model().regenerate(), current.span());
                }
            }
            case CONFIRM -> confirm(player.createCommandSourceStack(), token, payload.arg1());
            case BACK -> {
                close(player, token);
                ctx.hubService().openMenu(player, GpsHubService.TAB_GENERATE);
            }
            case CLOSE -> close(player, token);
            case TOUCH -> touch(player, token);
        }
    }

    public void touch(ServerPlayer player, String token) { registry.touch(player.getUUID(), token, System.currentTimeMillis()); }

    public int choices(CommandSourceStack source, String token) {
        ServerPlayer player = player(source);
        if (player == null) return 0;
        var state = state(player, token);
        if (state == null) return unavailable(source, "earthgps.preview.expired");
        openUi(player, state.model(), state.span());
        return 1;
    }

    public int select(CommandSourceStack source, String token, int span) {
        ServerPlayer player = player(source);
        if (player == null) return 0;
        if (!resize(player, token, span)) return unavailable(source, "earthgps.preview.expired");
        return choices(source, token);
    }

    public int confirm(CommandSourceStack source, String token, int span) {
        ServerPlayer player = player(source);
        if (player == null) return 0;
        var selection = registry.consume(player.getUUID(), token, span, System.currentTimeMillis());
        if (selection == null) return unavailable(source, "earthgps.preview.expired");
        var info = ctx.worldConfig().getWorldInfo(source.getServer());
        var model = selection.model();
        if (info == null || !sameProjection(selection.zone(), info.zoneForBlock(model.x(), model.z()))
                || model.tileSize() != ctx.hostGenConfig().defaultTileSize()) return unavailable(source, "earthgps.preview.changed");
        var request = new ArnisJobQueue.AreaRequest(player.getUUID(), ServerMc.playerName(player), ctx.messages().langOf(player),
                model.x(), model.z(), 0, span, false, model.regenerate(), model.area(span).width() + "x" + model.area(span).depth());
        return ctx.arnisService().submitPreview(source, request);
    }

    public int cancel(CommandSourceStack source, String token) {
        ServerPlayer player = player(source);
        if (player == null) return 0;
        registry.remove(player.getUUID(), token);
        return 1;
    }

    public void close(ServerPlayer player, String token) { registry.remove(player.getUUID(), token); }
    public void remove(UUID player) { registry.remove(player); }
    public void clear() { registry.clear(); }

    private boolean updatePosition(ServerPlayer player, String token, AreaPreviewRegistry.Selection selection, AreaPreviewModel proposed) {
        var info = ctx.worldConfig().getWorldInfo(ServerMc.serverOf(player));
        if (info == null || Math.abs(proposed.x()) > 29_990_000 || Math.abs(proposed.z()) > 29_990_000
                || !selection.zone().containsWorldSpan(proposed.x(), proposed.z())
                || !sameProjection(selection.zone(), info.zoneForBlock(proposed.x(), proposed.z()))) return false;
        proposed = coverage(proposed, info);
        if (proposed == null || !registry.update(player.getUUID(), token, proposed, System.currentTimeMillis())) return false;
        sendPreview(player, proposed, selection.selectedSpan(), false, "");
        return true;
    }

    private void openUi(ServerPlayer player, AreaPreviewModel model, int span) {
        if (supportsNativeScreen(player)) {
            sendPreview(player, model, span, true, "");
            return;
        }
        ServerNotifier.notifyOrChatPlayer(player, Kind.WARNING, "arnis",
                ctx.messages().text(ctx.messages().langOf(player), "earthgps.client_required", ChatFormatting.GRAY));
    }

    private boolean supportsNativeScreen(ServerPlayer player) {
        return EarthGpsServices.network().canSendToPlayer(player, AreaPreviewPayload.TYPE);
    }

    private AreaPreviewModel coverage(AreaPreviewModel model, WorldGeoConfig.WorldInfo info) {
        var bounds = boundsInView(info, model.view(AreaPreviewModel.MAX_VIEW_SPAN));
        if (bounds.size() > AreaPreviewPayload.MAX_BOUNDS) {
            bounds = boundsInView(info, model.view(9));
        }
        return bounds.size() > AreaPreviewPayload.MAX_BOUNDS ? null : model.withCoverage(bounds);
    }

    private static List<WorldGeoConfig.BlockBounds> boundsInView(WorldGeoConfig.WorldInfo info, WorldTileGrid.TileRect view) {
        return info.blockBounds().stream().filter(b -> b.minX() <= view.maxX() && b.maxX() >= view.minX()
                && b.minZ() <= view.maxZ() && b.maxZ() >= view.minZ()).toList();
    }

    private ServerPlayer player(CommandSourceStack source) {
        ServerPlayer player = ctx.commandGuard().requirePlayer(source);
        if (player == null) return null;
        String key = !ServerMc.hasOp(player) ? "earthgps.command.no_permission"
                : player.level().dimension() != Level.OVERWORLD ? "earthgps.command.overworld_only" : null;
        if (key != null) {
            unavailable(source, key);
            return null;
        }
        return player;
    }

    private void sendPreview(ServerPlayer player, AreaPreviewModel model, int span, boolean openScreen, String noticeKey) {
        EarthGpsServices.network().sendToPlayerIfSupported(player, new AreaPreviewPayload(
                model, span, canUseHuge(ServerMc.serverOf(player)), openScreen, noticeKey));
    }

    private int unavailable(CommandSourceStack source, String key) {
        ServerNotifier.notifyOrChatFailure(source, Kind.WARNING, "arnis",
                ctx.messages().text(ctx.messages().langOf(source), key, ChatFormatting.GRAY));
        return 0;
    }

    private static boolean sameProjection(GeoZone a, GeoZone b) {
        return a.id() == b.id() && a.offsetX() == b.offsetX() && a.offsetZ() == b.offsetZ()
                && a.originLat() == b.originLat() && a.originLon() == b.originLon() && a.scale() == b.scale();
    }
}
