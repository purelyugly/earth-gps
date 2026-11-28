package com.earthgps.command;

import com.earthgps.EarthGpsContext;
import com.earthgps.game.MatchLobby;
import com.earthgps.net.ServerNotifier;
import com.earthgps.net.ToastNotifyPayload.Kind;
import com.earthgps.util.ServerMc;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;

import java.util.Locale;

public final class GpsCommand {
    private final EarthGpsContext ctx;

    public GpsCommand(EarthGpsContext ctx) {
        this.ctx = ctx;
    }

    public void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        TeleportHandler tp = ctx.teleportHandler();
        GpsNavCommands nav = ctx.navCommands();
        ArnisCommands arnis = ctx.arnisCommands();

        dispatcher.register(
            Commands.literal("gps")
                .requires(source -> source.getServer() == null
                        || (!MatchLobby.contains(source.getServer().overworld())
                        && !MatchLobby.isUndecided(source.getServer().overworld())))
                .executes(c -> {
                    var player = ctx.commandGuard().requirePlayer(c.getSource());
                    if (player == null) return 0;
                    ctx.hubService().openMenu(player);
                    return 1;
                })
                .then(Commands.literal("tp")
                    .requires(ServerMc::hasOp)
                    .then(Commands.argument("target", StringArgumentType.greedyString())
                        .executes(c -> tp.handleAddressTeleport(c.getSource(), StringArgumentType.getString(c, "target")))
                    )
                )
                .then(Commands.literal("tpll")
                    .requires(ServerMc::hasOp)
                    .then(Commands.argument("lat", DoubleArgumentType.doubleArg(-85.0, 85.0))
                        .then(Commands.argument("lon", DoubleArgumentType.doubleArg(-180.0, 180.0))
                            .executes(c -> tp.handleCoordsTeleport(c.getSource(),
                                    DoubleArgumentType.getDouble(c, "lat"),
                                    DoubleArgumentType.getDouble(c, "lon"), null))
                        )
                    )
                )
                .then(Commands.literal("route")
                    .then(Commands.literal("clear")
                        .executes(c -> nav.handleRouteClear(c.getSource()))
                    )
                    .then(Commands.literal("ll")
                        .then(Commands.argument("destLat", DoubleArgumentType.doubleArg(-85.0, 85.0))
                            .then(Commands.argument("destLon", DoubleArgumentType.doubleArg(-180.0, 180.0))
                                .executes(c -> nav.handleRouteCoords(c.getSource(),
                                        DoubleArgumentType.getDouble(c, "destLat"),
                                        DoubleArgumentType.getDouble(c, "destLon")))
                            )
                        )
                    )
                    .then(Commands.literal("to")
                        .then(Commands.argument("address", StringArgumentType.greedyString())
                            .executes(c -> nav.handleRouteAddress(c.getSource(), StringArgumentType.getString(c, "address")))
                        )
                    )
                )
                .then(Commands.literal("random")
                    .executes(c -> tp.handleRandomLocation(c.getSource()))
                )
        );

        dispatcher.register(
            Commands.literal("gpsadmin")
                .requires(ServerMc::hasOp)
                .then(Commands.literal("tpgen")
                    .then(Commands.argument("lat", DoubleArgumentType.doubleArg(-85.0, 85.0))
                        .then(Commands.argument("lon", DoubleArgumentType.doubleArg(-180.0, 180.0))
                            .executes(c -> arnis.handleTpGen(c.getSource(),
                                    DoubleArgumentType.getDouble(c, "lat"),
                                    DoubleArgumentType.getDouble(c, "lon"), null))
                            .then(Commands.argument("label", StringArgumentType.greedyString())
                                .executes(c -> arnis.handleTpGen(c.getSource(),
                                        DoubleArgumentType.getDouble(c, "lat"),
                                        DoubleArgumentType.getDouble(c, "lon"),
                                        StringArgumentType.getString(c, "label")))
                            )
                        )
                    )
                )
                .then(Commands.literal("arnis")
                    .then(Commands.literal("expand")
                        .executes(c -> arnis.handleExpandMenuPrompt(c.getSource()))
                    )
                    .then(Commands.literal("cancel")
                        .executes(c -> arnis.handleExpandCancel(c.getSource()))
                    )
                    .then(Commands.literal("path")
                        .then(Commands.argument("executable", StringArgumentType.greedyString())
                            .executes(c -> arnis.handleSetPath(c.getSource(), StringArgumentType.getString(c, "executable")))
                        )
                    )
                )
                .then(Commands.literal("worker")
                    .then(Commands.literal("local")
                        .then(Commands.argument("id", StringArgumentType.word())
                            .executes(c -> arnis.handleWorkerLocal(c.getSource(), StringArgumentType.getString(c, "id")))
                        )
                    )
                    .then(Commands.literal("offer")
                        .then(Commands.argument("id", StringArgumentType.word())
                            .then(Commands.argument("target", StringArgumentType.word())
                                .executes(c -> arnis.handleWorkerOffer(c.getSource(),
                                        StringArgumentType.getString(c, "id"),
                                        StringArgumentType.getString(c, "target")))
                            )
                        )
                    )
                    .then(Commands.literal("accept")
                        .then(Commands.argument("id", StringArgumentType.word())
                            .executes(c -> arnis.handleWorkerAccept(c.getSource(), StringArgumentType.getString(c, "id")))
                        )
                    )
                    .then(Commands.literal("decline")
                        .then(Commands.argument("id", StringArgumentType.word())
                            .executes(c -> arnis.handleWorkerDecline(c.getSource(), StringArgumentType.getString(c, "id")))
                        )
                    )
                    .then(Commands.literal("coop")
                        .then(Commands.argument("id", StringArgumentType.word())
                            .executes(c -> arnis.handleWorkerCoop(c.getSource(), StringArgumentType.getString(c, "id")))
                        )
                    )
                    .then(Commands.literal("coop_accept")
                        .then(Commands.argument("id", StringArgumentType.word())
                            .executes(c -> arnis.handleWorkerCoopAccept(c.getSource(), StringArgumentType.getString(c, "id")))
                        )
                    )
                    .then(Commands.literal("coop_decline")
                        .then(Commands.argument("id", StringArgumentType.word())
                            .executes(c -> arnis.handleWorkerCoopDecline(c.getSource(), StringArgumentType.getString(c, "id")))
                        )
                    )
                    .then(Commands.literal("coop_start")
                        .then(Commands.argument("id", StringArgumentType.word())
                            .executes(c -> arnis.handleWorkerCoopStart(c.getSource(), StringArgumentType.getString(c, "id")))
                        )
                    )
                )
                .then(Commands.literal("reload")
                    .executes(c -> handleReload(c.getSource()))
                )
                .then(Commands.literal("setorigin")
                    .then(Commands.argument("lat", DoubleArgumentType.doubleArg(-85.0, 85.0))
                        .then(Commands.argument("lon", DoubleArgumentType.doubleArg(-180.0, 180.0))
                            .then(Commands.argument("scale", DoubleArgumentType.doubleArg(0.01, 100.0))
                                .executes(c -> handleSetOrigin(c.getSource(),
                                        DoubleArgumentType.getDouble(c, "lat"),
                                        DoubleArgumentType.getDouble(c, "lon"),
                                        DoubleArgumentType.getDouble(c, "scale")))
                            )
                        )
                    )
                )
        );
    }

    private int handleReload(CommandSourceStack source) {
        String lang = ctx.messages().langOf(source);
        ctx.worldConfig().reload(source.getServer());
        ServerNotifier.notifyOrChatSuccess(source, Kind.SUCCESS, "admin",
                ctx.messages().text(lang, "earthgps.command.reload.success", ChatFormatting.GREEN), true);
        return 1;
    }

    private int handleSetOrigin(CommandSourceStack source, double lat, double lon, double scale) {
        String lang = ctx.messages().langOf(source);
        ctx.worldConfig().setCustomOrigin(source.getServer(), lat, lon, scale);
        ServerNotifier.notifyOrChatSuccess(source, Kind.SUCCESS, "admin",
                ctx.messages().styled(lang, "earthgps.command.setorigin.success", ChatFormatting.GREEN, ChatFormatting.WHITE,
                        String.format(Locale.US, "%.5f", lat), String.format(Locale.US, "%.5f", lon), String.format(Locale.US, "%.2f", scale)), true);
        return 1;
    }
}
