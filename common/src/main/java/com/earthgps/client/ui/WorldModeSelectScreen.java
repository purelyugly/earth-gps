package com.earthgps.client.ui;

import com.earthgps.client.ClientArnisSetup;
import com.earthgps.client.ClientKeybinds;
import com.earthgps.game.EarthWorldMode;
import com.earthgps.game.MatchLobby;
import com.earthgps.net.WorldModePayloads;
import com.earthgps.platform.EarthGpsServices;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;

public final class WorldModeSelectScreen extends AnimatedScreen {
    private static final int HEADER_H = 26;
    private static final int FOOTER_H = 24;
    private static final int GOLD = 0xFFF4CC77;
    private static ClientLevel pendingChooserLevel;

    private final boolean canChoose;
    private boolean submitting;
    private int panelX, panelY, panelW, panelH;
    private int[] exploreCardRect;
    private int[] gameCardRect;
    private FlatButton exploreBtn;
    private FlatButton gameBtn;

    WorldModeSelectScreen(boolean canChoose) {
        super(Component.empty());
        this.canChoose = canChoose;
    }

    public static void receiveSync(WorldModePayloads.Sync payload) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        EarthWorldMode prev = MatchLobby.modeOf(mc.level);
        MatchLobby.setClientMode(mc.level, payload.mode(), payload.canChoose());
        if (payload.mode() == EarthWorldMode.UNDECIDED && payload.openChooser()) {
            pendingChooserLevel = mc.level;
            openPending(mc);
        } else if (payload.mode() == EarthWorldMode.GAME && prev == EarthWorldMode.UNDECIDED) {
            ClientKeybinds.markLobbyDisplayed(mc.level);
            SoloRoundScreen.open(mc);
        } else if (payload.mode() == EarthWorldMode.EXPLORE
                && (mc.gui.screen() instanceof WorldModeSelectScreen || mc.gui.screen() instanceof ArnisOnboardingScreen)) {
            mc.gui.setScreen(null);
        }
    }

    public static void openPending(Minecraft mc) {
        if (pendingChooserLevel != mc.level || !MatchLobby.isUndecided(mc.level)) {
            pendingChooserLevel = null;
        } else if (mc.player != null && mc.gui.screen() == null) {
            open(mc);
        }
    }

    public static void open(Minecraft mc) {
        if (mc.gui.screen() != null || !MatchLobby.isUndecided(mc.level)) return;
        pendingChooserLevel = null;
        boolean canChoose = MatchLobby.clientCanChooseMode();
        mc.gui.setScreen(needsArnis(mc, canChoose) ? new ArnisOnboardingScreen() : new WorldModeSelectScreen(canChoose));
    }

    private static boolean needsArnis(Minecraft mc, boolean canChoose) {
        return canChoose && mc.getSingleplayerServer() != null && !ClientArnisSetup.hasLocalArnis();
    }

    @Override
    protected void init() {
        panelW = Math.min(448, Math.max(260, this.width - 20));
        panelH = Math.min(274, Math.max(216, this.height - 20));
        panelX = (this.width - panelW) / 2;
        panelY = (this.height - panelH) / 2;

        addRenderableWidget(new FlatButton(panelX + panelW - 22, panelY + 5, 16, 16, Component.empty(), this::onClose)
                .icon(UiTheme.ICON.CLOSE, 10));

        int pad = 10;
        int gap = 8;
        int cardW = (panelW - pad * 2 - gap) / 2;
        int cardY = panelY + HEADER_H + 8;
        int cardH = panelH - HEADER_H - FOOTER_H - 12;
        int leftX = panelX + pad;
        int rightX = leftX + cardW + gap;
        exploreCardRect = new int[]{leftX, cardY, cardW, cardH};
        gameCardRect = new int[]{rightX, cardY, cardW, cardH};

        int btnY = cardY + cardH - 28;
        int btnW = cardW - 16;
        exploreBtn = addRenderableWidget(new FlatButton(leftX + 8, btnY, btnW, 20, txt("explore_btn"),
                () -> choose(EarthWorldMode.EXPLORE))
                .icon(UiTheme.ICON.GLOBE, 11)
                .accent(UiTheme::accent)
                .primary(true));
        exploreBtn.active = canChoose && !submitting;

        gameBtn = addRenderableWidget(new FlatButton(rightX + 8, btnY, btnW, 20, txt("game_btn"),
                () -> choose(EarthWorldMode.GAME))
                .icon(UiTheme.ICON.FLAG, 11)
                .accent(GOLD)
                .primary(true));
        gameBtn.active = canChoose && !submitting;
    }

    @Override
    protected void renderContent(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        UiDraw.cutPanel(g, panelX, panelY, panelW, panelH, UiTheme.bgWindow(), UiTheme.borderOuter());
        UiDraw.cornerTicks(g, panelX, panelY, panelW, panelH, 5, UiAnim.scaleAlpha(UiTheme.accent(), 0.72f));

        // Header
        UiDraw.icon(g, UiTheme.ICON.GLOBE, panelX + 10, panelY + 7, 12, UiTheme.accent());
        String heading = font.plainSubstrByWidth(txt("title").getString(), Math.max(40, panelW - 56));
        g.text(font, heading, panelX + 26, panelY + 9, UiTheme.textPrimary(), UiDraw.menuTextShadow());
        g.horizontalLine(panelX + 1, panelX + panelW - 2, panelY + HEADER_H, UiTheme.borderSubtle());

        renderModeCard(g, exploreCardRect, mouseX, mouseY, UiTheme.accent(), UiTheme.ICON.GLOBE,
                840f, 310f, "explore_title", "explore_desc",
                new String[]{"explore_b1", "explore_b2", "explore_b3"});
        renderModeCard(g, gameCardRect, mouseX, mouseY, GOLD, UiTheme.ICON.FLAG,
                560f, 340f, "game_title", "game_desc",
                new String[]{"game_b1", "game_b2", "game_b3"});

        // Footer notice
        int fy = panelY + panelH - FOOTER_H;
        g.horizontalLine(panelX + 1, panelX + panelW - 2, fy, UiTheme.borderSubtle());
        Component note = txt(canChoose ? "lock_note" : "guest_wait");
        String clippedNote = font.plainSubstrByWidth(note.getString(), panelW - 20);
        int noteCol = canChoose ? UiTheme.textDim() : UiTheme.warning();
        g.text(font, clippedNote, panelX + (panelW - font.width(clippedNote)) / 2, fy + 8, noteCol, false);

        super.renderContent(g, mouseX, mouseY, partialTick);
    }

    private void renderModeCard(
            GuiGraphicsExtractor g, int[] r, int mouseX, int mouseY,
            int accent, UiTheme.ICON icon, float mapU, float mapV,
            String titleKey, String descKey, String[] bulletKeys
    ) {
        if (r == null) return;
        int x = r[0], y = r[1], w = r[2], h = r[3];
        boolean hovered = canChoose && !submitting && over(mouseX, mouseY, x, y, w, h);
        if (hovered) UiCursor.requestPointer();

        int bg = hovered ? UiColors.mix(UiTheme.bgSection(), accent, 0.14f) : UiTheme.bgSection();
        int rim = hovered ? accent : UiTheme.borderSubtle();
        UiDraw.cutPanel(g, x, y, w, h, bg, rim);

        // Mini world-map banner at top of card
        int bannerH = 40;
        int bLeft = x + 1, bTop = y + 1, bRight = x + w - 1, bBot = bTop + bannerH;
        g.enableScissor(bLeft, bTop, bRight, bBot);
        Identifier worldTex = OsmTileCache.fallbackWorldTexture(true);
        g.blit(RenderPipelines.GUI_TEXTURED, worldTex, bLeft, bTop, mapU, mapV, bRight - bLeft, bannerH,
                420, 180, 2048, 2048, UiAnim.scaleAlpha(0xFFFFFFFF, 0.50f * UiTheme.renderOpacity()));
        g.fill(bLeft, bTop, bRight, bBot, UiAnim.scaleAlpha(UiTheme.bgWindow(), 0.45f));
        g.fill(bLeft, bBot - 18, bRight, bBot, UiAnim.scaleAlpha(UiTheme.bgSection(), 0.68f));
        g.disableScissor();
        g.horizontalLine(bLeft, bRight - 1, bBot, UiAnim.scaleAlpha(accent, 0.65f));

        UiDraw.cutPanel(g, x + 8, y + 6, 18, 18,
                UiAnim.scaleAlpha(UiTheme.bgWindow(), 0.85f), UiAnim.scaleAlpha(accent, 0.72f));
        UiDraw.icon(g, icon, x + 12, y + 10, 10, accent);

        String title = font.plainSubstrByWidth(txt(titleKey).getString(), w - 20);
        g.text(font, title, x + 9, bBot - 12, UiTheme.textPrimary(), true);

        int pad = 9;
        int iw = w - pad * 2;
        int ty = bBot + 7;
        var descLines = font.split(txt(descKey), iw);
        for (int i = 0; i < Math.min(3, descLines.size()); i++) {
            g.text(font, descLines.get(i), x + pad, ty, UiTheme.textMuted(), false);
            ty += 10;
        }
        ty += 5;
        int bulletMaxY = y + h - 32;
        float bulletScale = 0.86f;
        int bulletTextW = Math.max(24, (int) ((iw - 8) / bulletScale));
        for (String bk : bulletKeys) {
            var lines = font.split(txt(bk), bulletTextW);
            if (lines.isEmpty() || ty + 9 > bulletMaxY) break;
            g.fill(x + pad, ty + 2, x + pad + 3, ty + 5, accent);
            for (var line : lines) {
                if (ty + 9 > bulletMaxY) break;
                g.pose().pushMatrix();
                g.pose().translate(x + pad + 7, ty);
                g.pose().scale(bulletScale, bulletScale);
                g.text(font, line, 0, 0, UiTheme.textPrimary(), false);
                g.pose().popMatrix();
                ty += 9;
            }
            ty += 3;
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (super.mouseClicked(event, doubleClick)) return true;
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT && canChoose && !submitting) {
            double x = event.x();
            double y = event.y();
            if (exploreCardRect != null && over(x, y, exploreCardRect[0], exploreCardRect[1], exploreCardRect[2], exploreCardRect[3])) {
                choose(EarthWorldMode.EXPLORE);
                return true;
            }
            if (gameCardRect != null && over(x, y, gameCardRect[0], gameCardRect[1], gameCardRect[2], gameCardRect[3])) {
                choose(EarthWorldMode.GAME);
                return true;
            }
        }
        return false;
    }

    private void choose(EarthWorldMode mode) {
        if (!canChoose || submitting) return;
        if (needsArnis(minecraft, canChoose)) {
            minecraft.gui.setScreen(new ArnisOnboardingScreen());
            return;
        }
        submitting = true;
        if (exploreBtn != null) exploreBtn.active = false;
        if (gameBtn != null) gameBtn.active = false;
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.15f));
        EarthGpsServices.network().sendToServerIfSupported(new WorldModePayloads.Select(mode));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static boolean over(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private static Component txt(String key, Object... args) {
        return Component.translatable("earthgps.world_mode." + key, args);
    }
}
