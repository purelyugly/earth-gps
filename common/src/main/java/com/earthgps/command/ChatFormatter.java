package com.earthgps.command;

import com.earthgps.geo.DistanceCalculator;
import com.earthgps.http.NominatimGeocoder;
import com.earthgps.http.WikipediaService;
import com.earthgps.i18n.ModMessages;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;

import java.net.URI;
import java.util.Locale;
import java.util.function.Consumer;

public final class ChatFormatter {
    private final ModMessages messages;

    public ChatFormatter(ModMessages messages) {
        this.messages = messages;
    }

    public static MutableComponent formatStreetHud(NominatimGeocoder.ReverseResult addr) {
        if (addr == null) return Component.empty();
        if (addr.road() != null && !addr.road().isBlank()) {
            MutableComponent comp = Component.literal(addr.road()).withStyle(ChatFormatting.YELLOW);
            if (addr.district() != null && !addr.district().isBlank()) {
                comp.append(Component.literal(" · ").withStyle(ChatFormatting.GRAY))
                        .append(Component.literal(addr.district()).withStyle(ChatFormatting.WHITE));
            }
            return comp;
        }
        if (addr.district() != null && !addr.district().isBlank()) {
            return Component.literal(addr.district()).withStyle(ChatFormatting.WHITE);
        }
        if (addr.city() != null && !addr.city().isBlank()) {
            return Component.literal(addr.city()).withStyle(ChatFormatting.GRAY);
        }
        return Component.empty();
    }

    public void sendMeasurementResult(Consumer<Component> sender, String lang, DistanceCalculator.DistanceResult res) {
        String compassLabel = messages.raw(lang, "earthgps." + res.compassDirKey());
        sender.accept(messages.text(lang, "earthgps.command.measure.result_header", ChatFormatting.GOLD));
        sender.accept(messages.styled(lang, "earthgps.command.measure.blocks", ChatFormatting.GRAY, ChatFormatting.WHITE,
                String.format(Locale.US, "%.1f", res.blocks3D()),
                String.format(Locale.US, "%.1f", res.blocksHoriz())));
        sender.accept(messages.styled(lang, "earthgps.command.measure.real", ChatFormatting.YELLOW, ChatFormatting.WHITE,
                DistanceCalculator.formatMetersOrKm(res.realGroundMeters()),
                DistanceCalculator.formatMetersOrKm(res.gpsMeters())));
        sender.accept(messages.styled(lang, "earthgps.command.measure.bearing", ChatFormatting.YELLOW, ChatFormatting.WHITE,
                String.format(Locale.US, "%.1f°", res.azimuthDegrees()),
                Component.literal(compassLabel).withStyle(ChatFormatting.AQUA)));
    }

    public void sendWikiSummary(
            Consumer<Component> sender,
            Consumer<Component> errorSender,
            String lang,
            WikipediaService.WikiSummary s
    ) {
        if (s == null) {
            errorSender.accept(messages.text(lang, "earthgps.command.wiki.not_found", ChatFormatting.RED));
            return;
        }

        MutableComponent header = Component.literal(s.title()).withStyle(ChatFormatting.GOLD);
        if (s.description() != null && !s.description().isBlank()) {
            header.append(Component.literal(" (" + s.description() + ")").withStyle(ChatFormatting.GRAY));
        }

        sender.accept(header);
        sender.accept(Component.literal(s.extract()).withStyle(ChatFormatting.WHITE));
        sendWikiLink(sender, lang, s.pageUrl());
        sender.accept(messages.text(lang, "earthgps.sources.short_notice", ChatFormatting.GRAY)
                .withStyle(style -> style.withClickEvent(new ClickEvent.OpenUrl(URI.create("https://creativecommons.org/licenses/by-sa/4.0/")))));
    }

    public void sendWikiLink(Consumer<Component> sender, String lang, String pageUrl) {
        if (pageUrl == null || pageUrl.isBlank()) return;
        MutableComponent link = messages.text(lang, "earthgps.command.wiki.open_article", ChatFormatting.AQUA)
                .withStyle(style -> style
                        .withUnderlined(true)
                        .withClickEvent(new ClickEvent.OpenUrl(URI.create(pageUrl)))
                        .withHoverEvent(new HoverEvent.ShowText(Component.literal(pageUrl))));
        sender.accept(link);
    }
}
