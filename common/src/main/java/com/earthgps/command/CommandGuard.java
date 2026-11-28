package com.earthgps.command;

import com.earthgps.EarthGpsContext;
import com.earthgps.config.WorldGeoConfig;
import com.earthgps.i18n.ModMessages;
import com.earthgps.net.ServerNotifier;
import com.earthgps.net.ToastNotifyPayload.Kind;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

public final class CommandGuard {
    public record PlayerWorld(ServerPlayer player, WorldGeoConfig.WorldInfo worldInfo, String lang) {}

    private final EarthGpsContext ctx;

    public CommandGuard(EarthGpsContext ctx) {
        this.ctx = ctx;
    }

    public ServerPlayer requirePlayer(CommandSourceStack source) {
        ModMessages msg = ctx.messages();
        String lang = msg.langOf(source);
        if (source.getEntity() instanceof ServerPlayer player) {
            return player;
        }
        ServerNotifier.notifyOrChatFailure(source, Kind.ERROR, "cmd",
                msg.text(lang, "earthgps.command.player_only", ChatFormatting.RED));
        return null;
    }

    public PlayerWorld requireOverworldWorld(CommandSourceStack source) {
        ModMessages msg = ctx.messages();
        String lang = msg.langOf(source);
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            ServerNotifier.notifyOrChatFailure(source, Kind.ERROR, "cmd",
                    msg.text(lang, "earthgps.command.player_only", ChatFormatting.RED));
            return null;
        }
        if (player.level().dimension() != Level.OVERWORLD) {
            ServerNotifier.notifyOrChatFailure(source, Kind.ERROR, "cmd",
                    msg.text(lang, "earthgps.command.overworld_only", ChatFormatting.RED));
            return null;
        }
        WorldGeoConfig.WorldInfo info = ctx.worldConfig().getWorldInfo(source.getServer());
        if (info == null) {
            ServerNotifier.notifyOrChatFailure(source, Kind.ERROR, "cmd",
                    msg.text(lang, "earthgps.command.no_config", ChatFormatting.RED));
            return null;
        }
        return new PlayerWorld(player, info, lang);
    }
}
