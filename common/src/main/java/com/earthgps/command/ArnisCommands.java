package com.earthgps.command;

import com.earthgps.EarthGpsContext;
import com.earthgps.i18n.ModMessages;
import com.earthgps.net.ServerNotifier;
import com.earthgps.net.ToastNotifyPayload.Kind;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;

import java.nio.file.Path;

public final class ArnisCommands {
    private final EarthGpsContext ctx;

    public ArnisCommands(EarthGpsContext ctx) {
        this.ctx = ctx;
    }

    public int handleExpand(CommandSourceStack source, int gridSpan) {
        return ctx.areaPreviews().open(source, false, gridSpan);
    }

    public int handleExpandMenuPrompt(CommandSourceStack source) {
        return ctx.areaPreviews().open(source, false, 0);
    }

    public int handleExpandCancel(CommandSourceStack source) {
        return ctx.arnisService().cancelActiveJob(source);
    }

    public int handleRegenPrompt(CommandSourceStack source, int gridSpan) {
        return ctx.areaPreviews().open(source, true, gridSpan);
    }

    public int handleRegenMenuPrompt(CommandSourceStack source) {
        return ctx.areaPreviews().open(source, true, 0);
    }

    public int handleTpGen(CommandSourceStack source, double lat, double lon, String label) {
        return handleTpGen(source, lat, lon, label, 1);
    }

    public int handleTpGen(CommandSourceStack source, double lat, double lon, String label, int gridSpan) {
        return ctx.arnisService().generateAndTeleport(source, lat, lon, label, gridSpan);
    }

    public int handleWorkerLocal(CommandSourceStack source, String choiceId) {
        return ctx.arnisService().handleWorkerChoiceLocal(source, choiceId);
    }

    public int handleWorkerOffer(CommandSourceStack source, String choiceId, String targetName) {
        return ctx.arnisService().handleWorkerOffer(source, choiceId, targetName);
    }

    public int handleWorkerAccept(CommandSourceStack source, String offerId) {
        return ctx.arnisService().handleWorkerAccept(source, offerId);
    }

    public int handleWorkerDecline(CommandSourceStack source, String offerId) {
        return ctx.arnisService().handleWorkerDecline(source, offerId);
    }

    public int handleWorkerCoop(CommandSourceStack source, String choiceId) {
        return ctx.arnisService().handleWorkerCoop(source, choiceId);
    }

    public int handleWorkerCoopAccept(CommandSourceStack source, String sessionId) {
        return ctx.arnisService().handleWorkerCoopAccept(source, sessionId);
    }

    public int handleWorkerCoopDecline(CommandSourceStack source, String sessionId) {
        return ctx.arnisService().handleWorkerCoopDecline(source, sessionId);
    }

    public int handleWorkerCoopStart(CommandSourceStack source, String sessionId) {
        return ctx.arnisService().handleWorkerCoopStart(source, sessionId);
    }

    public int handleSetPath(CommandSourceStack source, String rawPath) {
        ModMessages msg = ctx.messages();
        String lang = msg.langOf(source);
        if (!ctx.hostGenConfig().setExecutablePath(rawPath)) {
            ServerNotifier.notifyOrChatFailure(source, Kind.ERROR, "arnis",
                    msg.styled(lang, "earthgps.arnis.path.invalid",
                            ChatFormatting.RED, ChatFormatting.WHITE, rawPath));
            return 0;
        }
        Path resolved = ctx.hostGenConfig().resolveExecutable();
        if (resolved != null) {
            ServerNotifier.notifyOrChatSuccess(source, Kind.SUCCESS, "arnis",
                    msg.styled(lang, "earthgps.arnis.path.saved",
                            ChatFormatting.GREEN, ChatFormatting.WHITE, resolved.toString()), true);
        } else {
            ServerNotifier.notifyOrChatSuccess(source, Kind.WARNING, "arnis",
                    msg.text(lang, "earthgps.arnis.path.cleared", ChatFormatting.YELLOW), true);
        }
        return 1;
    }

}
