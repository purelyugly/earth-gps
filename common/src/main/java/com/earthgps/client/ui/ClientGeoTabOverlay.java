package com.earthgps.client.ui;

import com.earthgps.client.ClientPlayerProfile;
import com.earthgps.client.MpClientState;
import com.earthgps.game.MatchLobby;
import com.earthgps.net.MpPayloads.InviteReply;
import com.earthgps.net.MpPayloads.LobbyActionType;
import com.earthgps.net.MpPayloads.PlayerRosterEntry;
import com.earthgps.net.MpPayloads.RosterSync;
import com.earthgps.profile.PlayerProfile.ProfileSummary;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Custom GeoGuessing Tab player list overlay showing heads, online status, and career profile stats,
 * plus interactive Invite / Kick / Profile actions when Alt cursor mode is active.
 */
public final class ClientGeoTabOverlay {
    private static final int GOLD = 0xFFF4CC77;

    record HitZone(int x, int y, int w, int h, Runnable action, Component tooltip) {
        boolean contains(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    private ClientGeoTabOverlay() {}

    public static boolean shouldReplaceVanillaTab() {
        Minecraft mc = Minecraft.getInstance();
        return mc.level != null && MatchLobby.contains(mc.level);
    }

    public static void renderPassive(GuiGraphicsExtractor g, int screenW, int screenH) {
        renderPanel(g, screenW, screenH, -1000, -1000, false, null, null);
    }

    static int[] renderInteractive(
            GuiGraphicsExtractor g, int screenW, int screenH,
            int mouseX, int mouseY, List<HitZone> outZones, Runnable onClose
    ) {
        return renderPanel(g, screenW, screenH, mouseX, mouseY, true, outZones, onClose);
    }

    private static int[] renderPanel(
            GuiGraphicsExtractor g, int screenW, int screenH, int mouseX, int mouseY,
            boolean interactive, List<HitZone> outZones, Runnable onClose
    ) {
        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;
        String lang = mc.options.languageCode;
        RosterSync roster = MpClientState.roster();
        UUID selfId = UiPlayerHeads.localPlayerId();

        List<PlayerRosterEntry> players = new ArrayList<>(roster.players());
        if (players.isEmpty() && selfId != null) {
            players.add(new PlayerRosterEntry(
                    selfId,
                    UiPlayerHeads.localPlayerName(Component.translatable("earthgps.solo.player_fallback").getString()),
                    UiTheme.accent(), false, false, false, InviteReply.NOT_INVITED, 0,
                    ClientPlayerProfile.get().toSummary()));
        }

        boolean inParty = MpClientState.isInActiveParty();
        boolean isLeader = MpClientState.isSelfInitiator();
        boolean isGuest = MpClientState.isJoinedPartyGuest();
        boolean pendingSelf = MpClientState.isPendingInviteForSelf();

        int maxRows = Math.min(players.size(), 10);
        int rowH = 28;
        int rowGap = 4;
        int headerH = 26;
        int pad = 8;

        int pw = Math.min(356, screenW - 20);
        int rowsH = maxRows > 0 ? (maxRows * rowH + (maxRows - 1) * rowGap) : 24;
        int ph = headerH + pad + rowsH + pad;
        int px = (screenW - pw) / 2;
        int py = (screenH - ph) / 2;

        UiDraw.cutPanel(g, px, py, pw, ph,
                UiAnim.scaleAlpha(UiTheme.bgWindow(), 0.92f),
                interactive ? UiTheme.accent() : UiTheme.borderOuter());
        UiDraw.cornerTicks(g, px, py, pw, ph, 4, UiAnim.scaleAlpha(UiTheme.accent(), 0.85f));
        g.horizontalLine(px + 1, px + pw - 2, py + headerH, UiTheme.borderSubtle());

        // Header (icon 12px at py+7 -> center py+13; text cap-height 7px at py+10 -> center py+13.5)
        UiDraw.icon(g, UiTheme.ICON.GLOBE, px + 9, py + 7, 12, UiTheme.accent());
        Component headTitle = Component.translatable("earthgps.solo.tab.title", players.size());
        g.text(font, headTitle, px + 26, py + 10, UiTheme.textPrimary(), false);

        Component hoveredTip = null;
        if (interactive) {
            int closeSize = 16;
            int closeX = px + pw - 6 - closeSize;
            int closeY = py + (headerH - closeSize) / 2;
            boolean closeHov = inside(mouseX, mouseY, closeX, closeY, closeSize, closeSize);
            if (closeHov) {
                UiCursor.requestPointer();
                hoveredTip = Component.translatable("earthgps.area_menu.cancel");
            }
            UiDraw.cutPanel(g, closeX, closeY, closeSize, closeSize,
                    closeHov ? UiTheme.bgButtonHover() : UiTheme.bgInput(),
                    closeHov ? UiTheme.borderHover() : UiTheme.borderSubtle());
            UiDraw.icon(g, UiTheme.ICON.CLOSE, closeX + 3, closeY + 3, 10,
                    closeHov ? UiTheme.textPrimary() : UiTheme.textMuted());
            if (outZones != null && onClose != null) {
                outZones.add(new HitZone(closeX, closeY, closeSize, closeSize, () -> {
                    clickSound(0.95f);
                    onClose.run();
                }, null));
            }
        } else {
            String modeHint = Component.translatable("earthgps.solo.tab.alt_hint").getString();
            int hintW = font.width(modeHint);
            g.text(font, modeHint, px + pw - 9 - hintW, py + 10, UiTheme.textMuted(), false);
        }

        // Rows
        int ry = py + headerH + pad;
        int rw = pw - pad * 2;

        for (int i = 0; i < maxRows; i++) {
            PlayerRosterEntry e = players.get(i);
            boolean isSelf = selfId != null && selfId.equals(e.id());
            boolean accepted = inParty && (e.inviteReply() == InviteReply.ACCEPTED || e.id().equals(roster.initiatorId()));
            boolean pending = inParty && e.inviteReply() == InviteReply.PENDING;
            boolean isInviter = pendingSelf && e.id().equals(roster.initiatorId());

            int rowBg = isSelf ? UiColors.mix(UiTheme.bgSection(), UiTheme.accent(), 0.12f) : UiTheme.bgSection();
            int rowRim = isSelf ? UiAnim.scaleAlpha(UiTheme.accent(), 0.55f) : UiTheme.borderSubtle();
            UiDraw.cutPanel(g, px + pad, ry, rw, rowH, rowBg, rowRim);

            UiPlayerHeads.drawHead(g, e.id(), px + pad + 6, ry + 6, 16, e.color());

            int rightEdge = px + pad + rw - 6;
            if (interactive && outZones != null) {
                int btnSize = 18;
                int btnY = ry + (rowH - btnSize) / 2;
                UUID pid = e.id();

                // Profile icon button
                int profX = rightEdge - btnSize;
                if (drawActionIconBtn(g, profX, btnY, btnSize, UiTheme.ICON.STAR, UiTheme.accent(),
                        false, mouseX, mouseY)) {
                    hoveredTip = Component.translatable("earthgps.solo.mp.open_profile_tip");
                }
                outZones.add(new HitZone(profX, btnY, btnSize, btnSize, () -> {
                    clickSound(1.15f);
                    SoloRoundScreen.openPlayerProfileGlobal(mc, pid);
                }, null));
                rightEdge = profX - 4;

                if (!isSelf && !e.inMatch()) {
                    if (isInviter) {
                        int accX = rightEdge - btnSize;
                        if (drawActionIconBtn(g, accX, btnY, btnSize, UiTheme.ICON.CHECK, UiTheme.success(),
                                true, mouseX, mouseY)) {
                            hoveredTip = Component.translatable("earthgps.solo.mp.invite_accept");
                        }
                        outZones.add(new HitZone(accX, btnY, btnSize, btnSize, () -> {
                            clickSound(1.25f);
                            MpClientState.sendAction(LobbyActionType.ACCEPT_INVITE);
                        }, null));
                        rightEdge = accX - 4;
                    } else if (!isGuest && !accepted && !pending) {
                        int invX = rightEdge - btnSize;
                        if (drawActionIconBtn(g, invX, btnY, btnSize, UiTheme.ICON.PLUS, UiTheme.success(),
                                true, mouseX, mouseY)) {
                            hoveredTip = Component.translatable("earthgps.solo.mp.invite_btn");
                        }
                        outZones.add(new HitZone(invX, btnY, btnSize, btnSize, () -> {
                            clickSound(1.25f);
                            MpClientState.sendTargetAction(LobbyActionType.INVITE_PLAYER, pid, SoloLobbyConfig.currentPartyConfig());
                        }, null));
                        rightEdge = invX - 4;
                    } else if (isLeader && inParty && (accepted || pending)) {
                        int kickX = rightEdge - btnSize;
                        if (drawActionIconBtn(g, kickX, btnY, btnSize, UiTheme.ICON.CLOSE, UiTheme.danger(),
                                false, mouseX, mouseY)) {
                            hoveredTip = Component.translatable("earthgps.solo.mp.kick_tip");
                        }
                        outZones.add(new HitZone(kickX, btnY, btnSize, btnSize, () -> {
                            clickSound(0.95f);
                            MpClientState.sendTargetAction(LobbyActionType.KICK_PLAYER, pid);
                        }, null));
                        rightEdge = kickX - 4;

                        if (accepted) {
                            int leadX = rightEdge - btnSize;
                            if (drawActionIconBtn(g, leadX, btnY, btnSize, UiTheme.ICON.TROPHY, GOLD,
                                    false, mouseX, mouseY)) {
                                hoveredTip = Component.translatable("earthgps.solo.mp.transfer_leader_tip");
                            }
                            outZones.add(new HitZone(leadX, btnY, btnSize, btnSize, () -> {
                                clickSound(1.15f);
                                MpClientState.sendTargetAction(LobbyActionType.TRANSFER_LEADER, pid);
                            }, null));
                            rightEdge = leadX - 4;
                        }
                    }
                }
            }

            // Player name + status tag (top line)
            int tx = px + pad + 28;
            String name = e.name().isBlank() ? Component.translatable("earthgps.solo.player_fallback").getString() : e.name();
            String status = statusLabel(e, accepted, pending);
            int statusCol = e.inMatch() ? UiTheme.accent()
                    : (pending ? GOLD : (accepted ? UiTheme.success() : UiTheme.textDim()));
            int statusW = font.width(status);
            int maxNameW = Math.max(36, rightEdge - tx - statusW - 10);
            String clippedName = font.plainSubstrByWidth(name, maxNameW);
            g.text(font, clippedName, tx, ry + 5, isSelf ? UiTheme.accent() : UiTheme.textPrimary(), false);
            g.text(font, status, tx + font.width(clippedName) + 6, ry + 5, statusCol, false);

            // Inline career profile stats (bottom line)
            ProfileSummary prof = e.profile() != null ? e.profile() : (isSelf ? ClientPlayerProfile.get().toSummary() : null);
            String statLine = formatStats(prof, lang);
            g.text(font, font.plainSubstrByWidth(statLine, Math.max(40, rightEdge - tx - 4)),
                    tx, ry + 16, UiTheme.textMuted(), false);

            ry += rowH + rowGap;
        }

        if (interactive && hoveredTip != null) {
            g.setTooltipForNextFrame(font, hoveredTip, mouseX, mouseY);
        }

        return new int[]{px, py, pw, ph};
    }

    private static boolean drawActionIconBtn(
            GuiGraphicsExtractor g, int x, int y, int size,
            UiTheme.ICON icon, int accent, boolean tintedIdle, int mx, int my
    ) {
        boolean hov = inside(mx, my, x, y, size, size);
        if (hov) UiCursor.requestPointer();
        int bg = hov ? UiAnim.scaleAlpha(accent, 0.26f)
                : (tintedIdle ? UiAnim.scaleAlpha(accent, 0.14f) : UiTheme.bgInput());
        int rim = hov ? accent : (tintedIdle ? UiAnim.scaleAlpha(accent, 0.72f) : UiTheme.borderSubtle());
        int iconCol = hov ? UiTheme.textPrimary() : (tintedIdle ? accent : UiTheme.textMuted());
        UiDraw.cutPanel(g, x, y, size, size, bg, rim);
        UiDraw.icon(g, icon, x + (size - 10) / 2, y + (size - 10) / 2, 10, iconCol);
        return hov;
    }

    private static String statusLabel(PlayerRosterEntry e, boolean inSquad, boolean pending) {
        if (e.inMatch()) return Component.translatable("earthgps.solo.tab.status_match").getString();
        if (pending) return Component.translatable("earthgps.solo.tab.status_pending").getString();
        if (inSquad) return Component.translatable("earthgps.solo.tab.status_party").getString();
        return Component.translatable("earthgps.solo.mp.reply_online").getString();
    }

    private static String formatStats(ProfileSummary p, String lang) {
        if (p == null || p.matchesPlayed() <= 0) {
            return Component.translatable("earthgps.solo.tab.stats_new").getString();
        }
        String avg = SoloResultsView.format(p.avgRoundPoints(), lang);
        return Component.translatable("earthgps.solo.tab.stats_line",
                p.matchesPlayed(), avg, p.bestStreak()).getString();
    }

    private static boolean inside(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private static void clickSound(float pitch) {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, pitch));
    }
}
