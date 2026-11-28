package com.earthgps.arnis;

import com.earthgps.i18n.ModMessages;
import com.earthgps.net.ServerNotifier;
import com.earthgps.net.ToastNotifyPayload.Kind;
import com.earthgps.net.WorkerPromptActionPayload;
import com.earthgps.net.WorkerPromptPayload;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import com.earthgps.platform.EarthGpsServices;
import com.earthgps.util.ServerMc;

import java.util.ArrayList;
import java.util.List;

final class WorkerOfferUi {
    private WorkerOfferUi() {}

    static String requestLabel(ModMessages msg, String lang, ArnisJobQueue.Request request) {
        if (request instanceof ArnisJobQueue.AreaRequest area) {
            String key = area.gridSpan() >= 9 ? "huge" : area.gridSpan() >= 6 ? "large" : area.gridSpan() >= 3 ? "medium" : "small";
            return msg.raw(lang, "earthgps.arnis.area." + key);
        }
        if (request instanceof ArnisJobQueue.RectRequest rect) {
            return rect.previewLabel();
        }
        return ((ArnisJobQueue.TpGenRequest) request).label();
    }

    static void sendWorkerChoice(
            ModMessages msg,
            CommandSourceStack source,
            String lang,
            RemoteWorkerRegistry.PendingChoice choice,
            boolean canRunOnSelf,
            List<RemoteWorkerRegistry.WorkerCandidate> others,
            int coopCount
    ) {
        String label = requestLabel(msg, lang, choice.request());
        if (source.getEntity() instanceof ServerPlayer sp && supportsPromptUi(sp)) {
            List<WorkerPromptPayload.Option> opts = new ArrayList<>();
            if (coopCount >= 2) {
                opts.add(new WorkerPromptPayload.Option(
                        "coop", "",
                        stripBrackets(msg.raw(lang, "earthgps.arnis.coop.btn_together", String.valueOf(coopCount))),
                        msg.raw(lang, "earthgps.arnis.coop.btn_together_hover", String.valueOf(coopCount)),
                        WorkerPromptPayload.STYLE_SUCCESS));
            }
            if (canRunOnSelf) {
                opts.add(new WorkerPromptPayload.Option(
                        "local", "",
                        stripBrackets(msg.raw(lang, "earthgps.arnis.worker.btn_self")),
                        msg.raw(lang, "earthgps.arnis.worker.btn_self_hover"),
                        WorkerPromptPayload.STYLE_ACCENT));
            }
            for (RemoteWorkerRegistry.WorkerCandidate candidate : others) {
                opts.add(new WorkerPromptPayload.Option(
                        "offer", candidate.displayName(),
                        stripBrackets(msg.raw(lang, "earthgps.arnis.worker.btn_offer", candidate.displayName())),
                        msg.raw(lang, "earthgps.arnis.worker.btn_offer_hover", candidate.displayName()),
                        WorkerPromptPayload.STYLE_DEFAULT));
            }
            EarthGpsServices.network().sendToPlayer(sp, new WorkerPromptPayload(
                    choice.id(),
                    msg.raw(lang, "earthgps.hub.world.arnis_title"),
                    msg.raw(lang, "earthgps.arnis.worker.choose", label),
                    opts));
            return;
        }

        source.sendSuccess(() -> msg.styled(lang, "earthgps.arnis.worker.choose",
                ChatFormatting.GRAY, ChatFormatting.WHITE, label), false);

        MutableComponent row = Component.empty();
        boolean first = true;
        if (canRunOnSelf) {
            row.append(msg.text(lang, "earthgps.arnis.worker.btn_self", ChatFormatting.AQUA)
                    .withStyle(s -> s.withUnderlined(true)
                            .withClickEvent(new ClickEvent.RunCommand("/gpsadmin worker local " + choice.id()))
                            .withHoverEvent(new HoverEvent.ShowText(
                                    msg.text(lang, "earthgps.arnis.worker.btn_self_hover", ChatFormatting.AQUA)))));
            first = false;
        }
        for (RemoteWorkerRegistry.WorkerCandidate candidate : others) {
            if (!first) row.append(Component.literal(" "));
            first = false;
            row.append(msg.text(lang, "earthgps.arnis.worker.btn_offer", ChatFormatting.AQUA, candidate.displayName())
                    .withStyle(s -> s.withUnderlined(true)
                            .withClickEvent(new ClickEvent.RunCommand(
                                    "/gpsadmin worker offer " + choice.id() + " " + candidate.displayName()))
                            .withHoverEvent(new HoverEvent.ShowText(
                                    msg.text(lang, "earthgps.arnis.worker.btn_offer_hover", ChatFormatting.AQUA, candidate.displayName())))));
        }
        if (coopCount >= 2) {
            if (!first) row.append(Component.literal(" "));
            row.append(msg.text(lang, "earthgps.arnis.coop.btn_together", ChatFormatting.GREEN, String.valueOf(coopCount))
                    .withStyle(s -> s.withUnderlined(true)
                            .withClickEvent(new ClickEvent.RunCommand("/gpsadmin worker coop " + choice.id()))
                            .withHoverEvent(new HoverEvent.ShowText(
                                    msg.text(lang, "earthgps.arnis.coop.btn_together_hover", ChatFormatting.GREEN, String.valueOf(coopCount))))));
        }
        source.sendSuccess(() -> row, false);
    }

    static void sendCoopInvite(ModMessages msg, ServerPlayer target, CoopSessionRegistry.CoopSession session) {
        String lang = msg.langOf(target);
        String label = requestLabel(msg, lang, session.request());
        ServerMc.playPlayerSound(target, SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.7f, 1.3f);
        if (supportsPromptUi(target)) {
            List<WorkerPromptPayload.Option> opts = List.of(
                    new WorkerPromptPayload.Option("coop_accept", "",
                            stripBrackets(msg.raw(lang, "earthgps.arnis.worker.btn_accept")),
                            msg.raw(lang, "earthgps.arnis.coop.btn_accept_hover"),
                            WorkerPromptPayload.STYLE_SUCCESS),
                    new WorkerPromptPayload.Option("coop_decline", "",
                            stripBrackets(msg.raw(lang, "earthgps.arnis.worker.btn_decline")),
                            msg.raw(lang, "earthgps.arnis.coop.btn_decline_hover"),
                            WorkerPromptPayload.STYLE_DANGER)
            );
            EarthGpsServices.network().sendToPlayer(target, new WorkerPromptPayload(
                    session.id(),
                    msg.raw(lang, "earthgps.hub.world.arnis_title"),
                    msg.raw(lang, "earthgps.arnis.coop.incoming", session.requesterName(), label, String.valueOf(session.totalCount())),
                    opts));
            return;
        }
        target.sendSystemMessage(msg.styled(lang, "earthgps.arnis.coop.incoming",
                ChatFormatting.GRAY, ChatFormatting.WHITE,
                session.requesterName(), label, String.valueOf(session.totalCount())));

        MutableComponent buttons = Component.empty()
                .append(msg.text(lang, "earthgps.arnis.worker.btn_accept", ChatFormatting.AQUA)
                        .withStyle(s -> s.withUnderlined(true)
                                .withClickEvent(new ClickEvent.RunCommand("/gpsadmin worker coop_accept " + session.id()))
                                .withHoverEvent(new HoverEvent.ShowText(
                                        msg.text(lang, "earthgps.arnis.coop.btn_accept_hover", ChatFormatting.AQUA)))))
                .append(Component.literal(" "))
                .append(msg.text(lang, "earthgps.arnis.worker.btn_decline", ChatFormatting.RED)
                        .withStyle(s -> s.withUnderlined(true)
                                .withClickEvent(new ClickEvent.RunCommand("/gpsadmin worker coop_decline " + session.id()))
                                .withHoverEvent(new HoverEvent.ShowText(
                                        msg.text(lang, "earthgps.arnis.coop.btn_decline_hover", ChatFormatting.RED)))));
        target.sendSystemMessage(buttons);
        ServerMc.playPlayerSound(target, SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.7f, 1.3f);
    }

    static void sendCoopJoined(ModMessages msg, ServerPlayer requester, String responderName, CoopSessionRegistry.CoopSession session) {
        String lang = msg.langOf(requester);
        MutableComponent summary = msg.styled(lang, "earthgps.arnis.coop.joined_notify",
                ChatFormatting.GRAY, ChatFormatting.WHITE,
                responderName, String.valueOf(session.accepted().size()), String.valueOf(session.totalCount()));
        MutableComponent line = summary;
        if (session.canStartNow()) {
            line = summary.copy().append(Component.literal(" "))
                    .append(msg.text(lang, "earthgps.arnis.coop.btn_start_now", ChatFormatting.GREEN)
                            .withStyle(s -> s.withUnderlined(true)
                                    .withClickEvent(new ClickEvent.RunCommand("/gpsadmin worker coop_start " + session.id()))
                                    .withHoverEvent(new HoverEvent.ShowText(
                                            msg.text(lang, "earthgps.arnis.coop.btn_start_now_hover", ChatFormatting.GREEN)))));
        }
        ServerNotifier.notifyOrChatPlayer(requester, Kind.INFO, "arnis", summary.getString(), "", 3200, line);
    }

    static void sendOfferToTarget(ModMessages msg, ServerPlayer target, RemoteWorkerRegistry.PendingOffer offer) {
        String lang = msg.langOf(target);
        String label = requestLabel(msg, lang, offer.request());
        ServerMc.playPlayerSound(target, SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.7f, 1.3f);
        if (supportsPromptUi(target)) {
            List<WorkerPromptPayload.Option> opts = List.of(
                    new WorkerPromptPayload.Option("accept", "",
                            stripBrackets(msg.raw(lang, "earthgps.arnis.worker.btn_accept")),
                            msg.raw(lang, "earthgps.arnis.worker.btn_accept_hover"),
                            WorkerPromptPayload.STYLE_SUCCESS),
                    new WorkerPromptPayload.Option("decline", "",
                            stripBrackets(msg.raw(lang, "earthgps.arnis.worker.btn_decline")),
                            msg.raw(lang, "earthgps.arnis.worker.btn_decline_hover"),
                            WorkerPromptPayload.STYLE_DANGER)
            );
            EarthGpsServices.network().sendToPlayer(target, new WorkerPromptPayload(
                    offer.id(),
                    msg.raw(lang, "earthgps.hub.world.arnis_title"),
                    msg.raw(lang, "earthgps.arnis.worker.incoming", offer.requesterName(), label),
                    opts));
            return;
        }
        target.sendSystemMessage(msg.styled(lang, "earthgps.arnis.worker.incoming",
                ChatFormatting.GRAY, ChatFormatting.WHITE,
                offer.requesterName(), label));

        MutableComponent buttons = Component.empty()
                .append(msg.text(lang, "earthgps.arnis.worker.btn_accept", ChatFormatting.AQUA)
                        .withStyle(s -> s.withUnderlined(true)
                                .withClickEvent(new ClickEvent.RunCommand("/gpsadmin worker accept " + offer.id()))
                                .withHoverEvent(new HoverEvent.ShowText(
                                        msg.text(lang, "earthgps.arnis.worker.btn_accept_hover", ChatFormatting.AQUA)))))
                .append(Component.literal(" "))
                .append(msg.text(lang, "earthgps.arnis.worker.btn_decline", ChatFormatting.RED)
                        .withStyle(s -> s.withUnderlined(true)
                                .withClickEvent(new ClickEvent.RunCommand("/gpsadmin worker decline " + offer.id()))
                                .withHoverEvent(new HoverEvent.ShowText(
                                        msg.text(lang, "earthgps.arnis.worker.btn_decline_hover", ChatFormatting.RED)))));
        target.sendSystemMessage(buttons);
        ServerMc.playPlayerSound(target, SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.7f, 1.3f);
    }

    static void sendDeclinedWithFallback(
            ModMessages msg,
            ServerPlayer requester,
            String targetName,
            RemoteWorkerRegistry.PendingChoice fallbackChoice
    ) {
        String lang = msg.langOf(requester);
        MutableComponent summary = msg.styled(lang, "earthgps.arnis.worker.declined_notify",
                ChatFormatting.YELLOW, ChatFormatting.WHITE, targetName);
        MutableComponent line = summary;
        if (fallbackChoice != null) {
            line = summary.copy().append(Component.literal(" "))
                    .append(msg.text(lang, "earthgps.arnis.worker.btn_self", ChatFormatting.AQUA)
                            .withStyle(s -> s.withUnderlined(true)
                                    .withClickEvent(new ClickEvent.RunCommand("/gpsadmin worker local " + fallbackChoice.id()))
                                    .withHoverEvent(new HoverEvent.ShowText(
                                            msg.text(lang, "earthgps.arnis.worker.btn_self_hover", ChatFormatting.AQUA)))));
        }
        ServerNotifier.notifyOrChatPlayer(requester, Kind.WARNING, "arnis", summary.getString(), "", 3800, line);
    }

    private static boolean supportsPromptUi(ServerPlayer player) {
        return player != null && !player.hasDisconnected()
                && EarthGpsServices.network().canSendToPlayer(player, WorkerPromptPayload.TYPE);
    }

    private static String stripBrackets(String raw) {
        if (raw == null) return "";
        String t = raw.trim();
        if (t.length() >= 2 && t.startsWith("[") && t.endsWith("]")) {
            return t.substring(1, t.length() - 1).trim();
        }
        return t;
    }
}
