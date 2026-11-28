package com.earthgps.client.ui;

import com.earthgps.i18n.LangBundle;
import com.earthgps.client.ClientPlayerProfile;
import com.mojang.blaze3d.platform.InputConstants;
import com.earthgps.geo.OfflineCountryLocator;
import com.earthgps.profile.PlayerProfile;
import com.earthgps.profile.PlayerProfile.CountryMasterySummary;
import com.earthgps.profile.PlayerProfile.CountryStats;
import com.earthgps.profile.PlayerProfile.ModeStats;
import com.earthgps.profile.PlayerProfile.ProfileSummary;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Portable out-of-world player career profile tab with live 3D player avatar, country mastery, and JSON export/import.
 */
final class SoloProfileView {
    private static final LangBundle BUNDLE = new LangBundle();
    private static final int GOLD = 0xFFF4CC77;
    private static final int SKY = 0xFF66C2FF;
    private static final int AVATAR_W = 82;
    private static final int HERO_H = 104;
    private static final int ACTION_EXPORT = 1;
    private static final int ACTION_IMPORT_TOGGLE = 2;
    private static final int ACTION_FOLDER = 3;
    private static final int ACTION_IMPORT_MERGE = 4;
    private static final int ACTION_IMPORT_REPLACE = 5;

    private float scroll;
    private float targetScroll;
    private float maxScroll;
    private int lastX, lastY, lastW, lastH;
    private boolean importPickerOpen;
    private String statusKey = "";
    private boolean statusOk = true;
    private long statusUntilNs;
    private final List<int[]> actionRects = new ArrayList<>();

    void resetScroll() {
        scroll = 0f;
        targetScroll = 0f;
        importPickerOpen = false;
    }

    void render(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h, String lang, int mouseX, int mouseY, float dt) {
        lastX = x;
        lastY = y;
        lastW = w;
        lastH = h;
        actionRects.clear();

        PlayerProfile p = ClientPlayerProfile.get();
        String name = (p.displayName == null || p.displayName.isBlank())
                ? text("player_fallback").getString() : p.displayName;

        // Top header row: Title left | [Export] [Import] [Folder] right
        int folderW = 20;
        Component importLbl = text("profile.import_btn");
        Component exportLbl = text("profile.export_btn");
        int importW = Math.min(74, font.width(importLbl) + 14);
        int exportW = Math.min(74, font.width(exportLbl) + 14);
        int gap = 4;
        int controlsW = exportW + gap + importW + gap + folderW;

        UiDraw.icon(g, UiTheme.ICON.STAR, x + 2, y + 3, 13, UiTheme.accent());
        String headerName = ellipsize(font, name, Math.max(36, w - controlsW - 24));
        g.text(font, headerName, x + 19, y + 6, UiTheme.textPrimary(), false);

        int folderX = x + w - folderW;
        int importX = folderX - gap - importW;
        int exportX = importX - gap - exportW;
        renderPill(g, font, exportX, y + 1, exportW, 17, exportLbl, false, ACTION_EXPORT, mouseX, mouseY);
        renderPill(g, font, importX, y + 1, importW, 17, importLbl, importPickerOpen, ACTION_IMPORT_TOGGLE, mouseX, mouseY);
        renderIconPill(g, folderX, y + 1, folderW, 17, UiTheme.ICON.BOOKMARK, ACTION_FOLDER, mouseX, mouseY);

        int contentTop = y + 23;
        if (importPickerOpen) {
            renderImportChoiceBar(g, font, x, contentTop, w, mouseX, mouseY);
            contentTop += 26;
        }
        if (!statusKey.isEmpty() && System.nanoTime() < statusUntilNs) {
            int col = statusOk ? UiTheme.success() : UiTheme.danger();
            UiDraw.cutPanel(g, x, contentTop, w, 18, UiAnim.scaleAlpha(col, 0.14f), UiAnim.scaleAlpha(col, 0.65f));
            String msg = ellipsize(font, Component.translatable(statusKey).getString(), w - 14);
            g.text(font, msg, x + 7, contentTop + 5, col, false);
            contentTop += 22;
        }

        int listH = Math.max(0, y + h - contentTop);
        boolean empty = p.lifetime.roundsPlayed == 0 && p.lifetime.matchesPlayed == 0;
        if (empty) {
            renderHeroEmpty(g, font, x, contentTop, w, Math.min(HERO_H + 14, listH), Minecraft.getInstance().player, mouseX, mouseY);
            maxScroll = 0f;
            return;
        }

        int totalCountries = p.countries.size();
        int bestCap = totalCountries >= 2 ? Math.min(5, (totalCountries + 1) / 2) : 5;
        var best = p.bestCountries(bestCap);
        List<String> bestIsos = best.stream().map(Map.Entry::getKey).toList();
        var worst = p.worstCountries(5, bestIsos);

        int countryRows = Math.max(1, Math.max(best.size(), worst.size()));
        int countryCardH = 24 + countryRows * 18 + 6;
        int modesRows = Math.max(1, p.modes.size());
        int modesCardH = 24 + modesRows * 17 + 6;
        int totalH = HERO_H + 8 + countryCardH + 8 + modesCardH + 4;

        maxScroll = Math.max(0f, totalH - listH);
        targetScroll = Math.clamp(targetScroll, 0f, maxScroll);
        scroll = UiAnim.approach(scroll, targetScroll, 18.0f, dt);

        int cardW = maxScroll > 0.5f ? (w - 6) : w;
        int cy = contentTop - Math.round(scroll);

        g.enableScissor(x, contentTop, x + w, contentTop + listH);

        // Hero showcase: Large 3D character avatar left | 2x2 KPI stat cards right
        renderHeroAvatar(g, x, cy, AVATAR_W, HERO_H, contentTop, contentTop + listH,
                Minecraft.getInstance().player, mouseX, mouseY);

        int kpiX = x + AVATAR_W + 7;
        int kpiW = cardW - AVATAR_W - 7;
        int tileGap = 6;
        int tileW = (kpiW - tileGap) / 2;
        int rightTileW = kpiW - tileGap - tileW;
        int tileH = (HERO_H - tileGap) / 2;

        String avgVal = SoloResultsView.format(p.averageRoundPoints(), lang);
        String bestRndSub = text("profile.best_round_sub", SoloResultsView.format(p.lifetime.bestRoundPoints, lang)).getString();
        renderStatTile(g, font, kpiX, cy, tileW, tileH, UiTheme.ICON.TARGET, UiTheme.accent(),
                text("profile.stat_avg").getString(), avgVal, bestRndSub);

        String p5kVal = Integer.toString(p.lifetime.perfect5kRounds);
        String pearlsSub = text("profile.bonus_pearls_sub", p.lifetime.speedBonusPearls).getString();
        renderStatTile(g, font, kpiX + tileW + tileGap, cy, rightTileW, tileH, UiTheme.ICON.TROPHY, GOLD,
                text("profile.stat_5k").getString(), p5kVal, pearlsSub);

        int row2Y = cy + tileH + tileGap;
        String streakVal = Integer.toString(p.bestOverallStreak());
        String gamesSub = text("profile.games_rounds_sub", p.lifetime.matchesPlayed, p.lifetime.roundsPlayed).getString();
        renderStatTile(g, font, kpiX, row2Y, tileW, HERO_H - tileH - tileGap, UiTheme.ICON.FLAG, UiTheme.success(),
                text("profile.stat_streak").getString(), streakVal, gamesSub);

        String timeVal = formatPlaytime(p.lifetime.totalPlaySeconds, lang);
        String favSub = formatFavorites(p);
        renderStatTile(g, font, kpiX + tileW + tileGap, row2Y, rightTileW, HERO_H - tileH - tileGap, UiTheme.ICON.CLOCK, SKY,
                text("profile.stat_time").getString(), timeVal, favSub);
        cy += HERO_H + 8;

        // Country mastery 2-column cards with accuracy bars
        int colW = (cardW - tileGap) / 2;
        int rightColW = cardW - tileGap - colW;
        renderCountryCard(g, font, x, cy, colW, countryCardH, UiTheme.ICON.CHECK,
                text("profile.best_countries").getString(), UiTheme.success(),
                toMasteryList(best), lang);
        renderCountryCard(g, font, x + colW + tileGap, cy, rightColW, countryCardH, UiTheme.ICON.FLAG,
                text("profile.hardest_countries").getString(), UiTheme.danger(),
                toMasteryList(worst), lang);
        cy += countryCardH + 8;

        // Modes breakdown
        renderModesCard(g, font, x, cy, cardW, modesCardH, p, lang);

        g.disableScissor();
        if (maxScroll > 0.5f) {
            UiDraw.scrollbar(g, x + w - 3, contentTop + 2, listH - 4, scroll, (int) Math.ceil(maxScroll), listH);
        }
    }

    /**
     * Reusable read-only renderer for inspecting any player's ProfileSummary (used by the Players tab modal).
     */
    static void renderSummaryCard(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h,
                                  ProfileSummary s, LivingEntity avatarEntity, String lang, int mouseX, int mouseY) {
        renderHeroAvatar(g, x, y, AVATAR_W, HERO_H, y, y + h, avatarEntity, mouseX, mouseY);
        int kpiX = x + AVATAR_W + 7;
        int kpiW = w - AVATAR_W - 7;
        int tileGap = 6;
        int tileW = (kpiW - tileGap) / 2;
        int rightTileW = kpiW - tileGap - tileW;
        int tileH = (HERO_H - tileGap) / 2;

        renderStatTile(g, font, kpiX, y, tileW, tileH, UiTheme.ICON.TARGET, UiTheme.accent(),
                text("profile.stat_avg").getString(), SoloResultsView.format(s.avgRoundPoints(), lang),
                s.mpWins() + s.mpLosses() > 0 ? (s.mpWins() + "W/" + s.mpLosses() + "L") : "");
        renderStatTile(g, font, kpiX + tileW + tileGap, y, rightTileW, tileH, UiTheme.ICON.TROPHY, GOLD,
                text("profile.stat_5k").getString(), Integer.toString(s.perfect5kRounds()), "");

        int row2Y = y + tileH + tileGap;
        renderStatTile(g, font, kpiX, row2Y, tileW, HERO_H - tileH - tileGap, UiTheme.ICON.FLAG, UiTheme.success(),
                text("profile.stat_streak").getString(), Integer.toString(s.bestStreak()),
                text("profile.games_rounds_sub", s.matchesPlayed(), s.roundsPlayed()).getString());
        String fav = formatFavorites(s.favoriteMode(), s.favoritePool());
        renderStatTile(g, font, kpiX + tileW + tileGap, row2Y, rightTileW, HERO_H - tileH - tileGap, UiTheme.ICON.CLOCK, SKY,
                text("profile.stat_time").getString(), formatPlaytime(s.totalPlaySeconds(), lang), fav);

        int cy = y + HERO_H + 8;
        int countryH = Math.max(48, y + h - cy);
        int colW = (w - tileGap) / 2;
        int rightColW = w - tileGap - colW;
        renderCountryCard(g, font, x, cy, colW, countryH, UiTheme.ICON.CHECK,
                text("profile.best_countries").getString(), UiTheme.success(), s.bestCountries(), lang);
        renderCountryCard(g, font, x + colW + tileGap, cy, rightColW, countryH, UiTheme.ICON.FLAG,
                text("profile.hardest_countries").getString(), UiTheme.danger(), s.worstCountries(), lang);
    }

    private static void renderHeroAvatar(GuiGraphicsExtractor g, int x, int y, int w, int h,
                                         int clipTop, int clipBot, LivingEntity entity, int mouseX, int mouseY) {
        int bg = UiColors.mix(UiTheme.bgInput(), UiTheme.accent(), 0.08f);
        UiDraw.cutPanel(g, x, y, w, h, bg, UiAnim.scaleAlpha(UiTheme.accent(), 0.45f));

        if (y + h <= clipTop || y >= clipBot) return;
        if (entity != null) {
            extractAvatarNoNametag(g, x + 2, y + 2, x + w - 2, y + h - 2, 42, 0.0625f, (float) mouseX, (float) mouseY, entity);
        } else {
            UiDraw.icon(g, UiTheme.ICON.STAR, x + (w - 22) / 2, y + (h - 22) / 2, 22, UiTheme.textDim());
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void extractAvatarNoNametag(
            GuiGraphicsExtractor g, int x0, int y0, int x1, int y1,
            int scale, float yOffset, float mouseX, float mouseY, LivingEntity entity
    ) {
        float cx = (x0 + x1) / 2.0f;
        float cy = (y0 + y1) / 2.0f;
        float yaw = (float) Math.atan((cx - mouseX) / 40.0f);
        float pitch = (float) Math.atan((cy - mouseY) / 40.0f);
        Quaternionf bodyAngle = new Quaternionf().rotateZ((float) Math.PI);
        Quaternionf cameraAngle = new Quaternionf().rotateX(pitch * 20.0f * ((float) Math.PI / 180.0f));
        bodyAngle.mul(cameraAngle);

        EntityRenderDispatcher dispatcher = Minecraft.getInstance().getEntityRenderDispatcher();
        EntityRenderer renderer = dispatcher.getRenderer(entity);
        EntityRenderState state = renderer.createRenderState(entity, 1.0f);
        state.shadowPieces.clear();
        state.outlineColor = 0;
        state.nameTag = null;
        state.scoreText = null;

        if (state instanceof LivingEntityRenderState living) {
            living.bodyRot = 180.0f + yaw * 20.0f;
            living.yRot = yaw * 20.0f;
            living.xRot = living.pose == Pose.FALL_FLYING ? 0.0f : -pitch * 20.0f;
            living.boundingBoxWidth /= living.scale;
            living.boundingBoxHeight /= living.scale;
            living.scale = 1.0f;
        }
        Vector3f translation = new Vector3f(0.0f, state.boundingBoxHeight / 2.0f + yOffset, 0.0f);
        g.entity(state, scale, translation, bodyAngle, cameraAngle, x0, y0, x1, y1);
    }

    private void renderHeroEmpty(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h,
                                 LivingEntity entity, int mouseX, int mouseY) {
        if (h < 60) return;
        renderHeroAvatar(g, x, y, AVATAR_W, h, y, y + h, entity, mouseX, mouseY);
        int rx = x + AVATAR_W + 7;
        int rw = w - AVATAR_W - 7;
        UiDraw.cutPanel(g, rx, y, rw, h, UiTheme.bgInput(), UiTheme.borderSubtle());
        int cy = y + Math.max(10, (h - 46) / 2);
        Component title = text("profile.empty_title");
        g.text(font, title, rx + 12, cy, UiTheme.textPrimary(), false);
        int ly = cy + 14;
        for (var line : font.split(text("profile.empty_desc"), Math.max(60, rw - 24))) {
            g.text(font, line, rx + 12, ly, UiTheme.textMuted(), false);
            ly += 10;
        }
    }

    private void renderImportChoiceBar(GuiGraphicsExtractor g, Font font, int x, int y, int w, int mouseX, int mouseY) {
        UiDraw.cutPanel(g, x, y, w, 22, UiTheme.bgInput(), UiTheme.accent());
        Component mergeLbl = text("profile.import_merge");
        Component replaceLbl = text("profile.import_replace");
        int replaceW = Math.min(92, font.width(replaceLbl) + 14);
        int mergeW = Math.min(92, font.width(mergeLbl) + 14);
        int replaceX = x + w - 4 - replaceW;
        int mergeX = replaceX - 4 - mergeW;
        String prompt = ellipsize(font, text("profile.import_mode_prompt").getString(), Math.max(20, mergeX - (x + 7) - 6));
        g.text(font, prompt, x + 7, y + 7, UiTheme.textMuted(), false);
        renderPill(g, font, mergeX, y + 2, mergeW, 18, mergeLbl, true, ACTION_IMPORT_MERGE, mouseX, mouseY);
        renderPill(g, font, replaceX, y + 2, replaceW, 18, replaceLbl, false, ACTION_IMPORT_REPLACE, mouseX, mouseY);
    }

    private static void renderStatTile(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h,
                                       UiTheme.ICON icon, int accent, String label, String value, String sub) {
        UiDraw.cutPanel(g, x, y, w, h, UiTheme.bgInput(), UiTheme.borderSubtle());
        UiDraw.leftAccentBar(g, x, y, h, UiAnim.scaleAlpha(accent, 0.85f));
        UiDraw.icon(g, icon, x + 8, y + 6, 10, accent);
        g.text(font, ellipsize(font, label, Math.max(20, w - 26)), x + 21, y + 7, UiTheme.textMuted(), false);
        g.text(font, value, x + 9, y + 21, UiTheme.textPrimary(), false);
        if (sub != null && !sub.isEmpty()) {
            g.text(font, ellipsize(font, sub, Math.max(20, w - 16)), x + 9, y + 34, UiTheme.textDim(), false);
        }
    }

    private static void renderCountryCard(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h,
                                          UiTheme.ICON icon, String title, int accent,
                                          List<CountryMasterySummary> entries, String lang) {
        UiDraw.cutPanel(g, x, y, w, h, UiTheme.bgInput(), UiTheme.borderSubtle());
        UiDraw.icon(g, icon, x + 7, y + 6, 10, accent);
        g.text(font, ellipsize(font, title, w - 24), x + 20, y + 7, accent, false);
        g.horizontalLine(x + 7, x + w - 8, y + 19, UiTheme.borderSubtle());
        int ry = y + 24;
        if (entries == null || entries.isEmpty()) {
            g.text(font, ellipsize(font, text("profile.no_countries").getString(), w - 14),
                    x + 8, ry + 2, UiTheme.textDim(), false);
            return;
        }
        for (CountryMasterySummary cs : entries) {
            if (ry + 16 > y + h) break;
            int pct = cs.seen() > 0 ? (int) Math.round(100.0 * cs.hits() / cs.seen()) : 0;
            String ptsStr = SoloResultsView.format(cs.avgPoints(), lang);
            String right = pct > 0 ? (pct + "% · " + ptsStr) : ptsStr;
            int rightW = font.width(right);
            String countryName = OfflineCountryLocator.localizedCountryName(cs.iso2(), lang);
            int nameMaxW = Math.max(24, w - 20 - rightW);
            g.text(font, ellipsize(font, countryName, nameMaxW), x + 8, ry, UiTheme.textPrimary(), false);
            g.text(font, right, x + w - 8 - rightW, ry, accent, false);

            int barX = x + 8;
            int barW = w - 16;
            int barY = ry + 11;
            g.fill(barX, barY, barX + barW, barY + 2, UiTheme.bgChip());
            int fill = Math.clamp(Math.round(barW * (cs.avgPoints() / 5000.0f)), 2, barW);
            if (cs.avgPoints() > 0) {
                g.fill(barX, barY, barX + fill, barY + 2, UiAnim.scaleAlpha(accent, 0.78f));
            }
            ry += 18;
        }
    }

    private static void renderModesCard(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h, PlayerProfile p, String lang) {
        UiDraw.cutPanel(g, x, y, w, h, UiTheme.bgInput(), UiTheme.borderSubtle());
        UiDraw.icon(g, UiTheme.ICON.GLOBE, x + 7, y + 6, 10, UiTheme.accent());
        g.text(font, text("profile.modes_title"), x + 20, y + 7, UiTheme.textPrimary(), false);
        g.horizontalLine(x + 7, x + w - 8, y + 19, UiTheme.borderSubtle());
        int ry = y + 24;
        if (p.modes.isEmpty()) {
            g.text(font, text("profile.no_modes"), x + 8, ry + 1, UiTheme.textDim(), false);
            return;
        }
        for (Map.Entry<String, ModeStats> e : p.modes.entrySet()) {
            ModeStats ms = e.getValue();
            String modeName = modeDisplayName(e.getKey());
            String bestPart = "COUNTRY_STREAK".equals(e.getKey())
                    ? text("streak.hud", ms.bestStreak).getString()
                    : SoloResultsView.format(ms.bestMatchScore, lang);
            String wlPart = (ms.wins + ms.losses > 0) ? (" · " + ms.wins + "W/" + ms.losses + "L") : "";
            String right = text("profile.mode_row_stats", ms.matches, bestPart,
                    SoloResultsView.format(ms.avgRoundPoints(), lang)).getString() + wlPart;
            int rightW = font.width(right);
            g.fill(x + 8, ry + 3, x + 11, ry + 8, UiTheme.accent());
            int nameMaxW = Math.max(30, w - 26 - rightW);
            g.text(font, ellipsize(font, modeName, nameMaxW), x + 15, ry + 2, UiTheme.textPrimary(), false);
            g.text(font, right, x + w - 8 - rightW, ry + 2, UiTheme.textMuted(), false);
            ry += 17;
        }
    }

    private void renderPill(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h,
                            Component label, boolean active, int actionId, int mouseX, int mouseY) {
        boolean hovered = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
        if (hovered) UiCursor.requestPointer();
        int bg = active ? UiAnim.scaleAlpha(UiTheme.accent(), 0.22f)
                : (hovered ? UiTheme.bgButtonHover() : UiTheme.bgInput());
        int border = active ? UiTheme.accent() : (hovered ? UiTheme.borderHover() : UiTheme.borderSubtle());
        int fg = (active || hovered) ? UiTheme.textPrimary() : UiTheme.textMuted();
        UiDraw.cutPanel(g, x, y, w, h, bg, border);
        String txt = ellipsize(font, label.getString(), Math.max(10, w - 8));
        g.text(font, txt, x + (w - font.width(txt)) / 2, y + (h - font.lineHeight) / 2 + 1, fg, false);
        actionRects.add(new int[]{x, y, w, h, actionId});
    }

    private void renderIconPill(GuiGraphicsExtractor g, int x, int y, int w, int h,
                                UiTheme.ICON icon, int actionId, int mouseX, int mouseY) {
        boolean hovered = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
        if (hovered) UiCursor.requestPointer();
        UiDraw.cutPanel(g, x, y, w, h, hovered ? UiTheme.bgButtonHover() : UiTheme.bgInput(),
                hovered ? UiTheme.borderHover() : UiTheme.borderSubtle());
        UiDraw.icon(g, icon, x + (w - 10) / 2, y + (h - 10) / 2, 10,
                hovered ? UiTheme.textPrimary() : UiTheme.textMuted());
        actionRects.add(new int[]{x, y, w, h, actionId});
    }

    boolean mouseClicked(double mx, double my, int button) {
        if (button != InputConstants.MOUSE_BUTTON_LEFT) return false;
        for (int[] r : actionRects) {
            if (mx >= r[0] && mx < r[0] + r[2] && my >= r[1] && my < r[1] + r[3]) {
                Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.15f));
                switch (r[4]) {
                    case ACTION_EXPORT -> ClientPlayerProfile.exportWithDialog(this::showStatus);
                    case ACTION_IMPORT_TOGGLE -> importPickerOpen = !importPickerOpen;
                    case ACTION_FOLDER -> ClientPlayerProfile.openProfileFolder();
                    case ACTION_IMPORT_MERGE -> {
                        importPickerOpen = false;
                        ClientPlayerProfile.importWithDialog(true, this::showStatus);
                    }
                    case ACTION_IMPORT_REPLACE -> {
                        importPickerOpen = false;
                        ClientPlayerProfile.importWithDialog(false, this::showStatus);
                    }
                }
                return true;
            }
        }
        return false;
    }

    boolean mouseScrolled(double mx, double my, double scrollY) {
        if (maxScroll <= 0.5f) return false;
        if (mx < lastX || mx >= lastX + lastW || my < lastY || my >= lastY + lastH) return false;
        targetScroll = Math.clamp(targetScroll - (float) (scrollY * 24.0), 0.0f, maxScroll);
        return true;
    }

    private void showStatus(String key) {
        statusKey = key == null ? "" : key;
        statusOk = statusKey.endsWith("_ok") || statusKey.endsWith("_merged") || statusKey.endsWith("_replaced");
        statusUntilNs = System.nanoTime() + 4_000_000_000L;
    }

    private static List<CountryMasterySummary> toMasteryList(List<Map.Entry<String, CountryStats>> entries) {
        List<CountryMasterySummary> out = new ArrayList<>(entries.size());
        for (Map.Entry<String, CountryStats> e : entries) {
            out.add(new CountryMasterySummary(e.getKey(), e.getValue().seen, e.getValue().countryHits, e.getValue().avgPoints()));
        }
        return out;
    }

    private static String ellipsize(Font font, String s, int maxW) {
        if (s == null || maxW <= 0) return "";
        if (font.width(s) <= maxW) return s;
        int ellW = font.width("…");
        if (maxW <= ellW) return font.plainSubstrByWidth(s, maxW);
        return font.plainSubstrByWidth(s, maxW - ellW) + "…";
    }

    private static String modeDisplayName(String key) {
        return switch (key) {
            case "CLASSIC" -> text("mode.classic").getString();
            case "COUNTRY_STREAK" -> text("mode.country_streak").getString();
            case "DUELS" -> text("mode.duels").getString();
            case "BULLSEYE" -> text("mode.bullseye").getString();
            case "LANDMARKS" -> text("mode.landmarks").getString();
            case "LANDMARK_STREAK" -> text("mode.landmark_streak").getString();
            case "COOP_CLASSIC" -> text("mode.coop_classic").getString();
            case "COOP_STREAK" -> text("mode.coop_streak").getString();
            default -> key;
        };
    }

    private static String formatFavorites(PlayerProfile p) {
        return formatFavorites(p.favoriteMode(), p.favoritePool());
    }

    private static String formatFavorites(String mode, String pool) {
        String modeStr = (mode == null || mode.isEmpty()) ? "" : modeDisplayName(mode);
        String poolStr = (pool == null || pool.isEmpty()) ? "" : Component.translatable("earthgps.solo.pool." + pool.toLowerCase(Locale.ROOT)).getString();
        if (!modeStr.isEmpty() && !poolStr.isEmpty()) return modeStr + " · " + poolStr;
        return !modeStr.isEmpty() ? modeStr : poolStr;
    }

    private static String formatPlaytime(long totalSeconds, String lang) {
        long mins = totalSeconds / 60L;
        long hours = mins / 60L;
        long remMins = mins % 60L;
        String language = LangBundle.normalizeLang(lang);
        if (hours > 0) return BUNDLE.format(language, "earthgps.unit.time.hours_minutes", hours, remMins);
        if (mins > 0) return BUNDLE.format(language, "earthgps.unit.time.minutes", mins);
        return BUNDLE.format(language, "earthgps.unit.time.seconds", totalSeconds);
    }

    private static Component text(String key, Object... args) {
        return Component.translatable("earthgps.solo." + key, args);
    }
}
