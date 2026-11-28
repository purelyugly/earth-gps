package com.earthgps.client.ui;

import com.earthgps.net.WorkerPromptActionPayload;
import com.earthgps.net.WorkerPromptPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import com.earthgps.platform.EarthGpsServices;

import java.util.ArrayList;
import java.util.List;

public final class WorkerChoiceScreen extends AnimatedScreen {
    private static final int BTN_H = 22;
    private static final int BTN_GAP = 6;

    private final UiMotionStore buttonMotion = new UiMotionStore();
    private final WorkerPromptPayload payload;
    private final List<FlatButton> flatButtons = new ArrayList<>();
    private List<FormattedCharSequence> subtitleLines = List.of();
    private int panelX, panelY, panelW, panelH;

    private WorkerChoiceScreen(WorkerPromptPayload payload) {
        super(Component.empty());
        this.payload = payload;
    }

    public static void receive(WorkerPromptPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        mc.gui.setScreen(new WorkerChoiceScreen(payload));
    }

    @Override
    protected void init() {
        flatButtons.clear();
        panelW = Math.min(312, this.width - 24);
        int innerW = panelW - 24;
        subtitleLines = payload.subtitle().isBlank()
                ? List.of()
                : this.font.split(Component.literal(payload.subtitle()), innerW);

        int headerH = 28;
        int subH = subtitleLines.isEmpty() ? 0 : (subtitleLines.size() * 11 + 8);
        int opts = payload.options().size();
        int buttonsH = opts > 0 ? (opts * BTN_H + (opts - 1) * BTN_GAP) : 0;
        panelH = Math.min(this.height - 24, headerH + 12 + subH + buttonsH + 14);
        panelX = (this.width - panelW) / 2;
        panelY = (this.height - panelH) / 2;

        addFlat(new FlatButton(panelX + panelW - 22, panelY + 6, 16, 16, Component.empty(), this::onClose)
                .icon(UiTheme.ICON.CLOSE, 10));

        int by = panelY + headerH + 12 + subH;
        for (WorkerPromptPayload.Option opt : payload.options()) {
            int accent = switch (opt.style()) {
                case WorkerPromptPayload.STYLE_ACCENT -> UiTheme.accent();
                case WorkerPromptPayload.STYLE_SUCCESS -> UiTheme.success();
                case WorkerPromptPayload.STYLE_DANGER -> UiTheme.danger();
                default -> 0;
            };
            UiTheme.ICON icon = switch (opt.action()) {
                case "coop" -> UiTheme.ICON.MAP;
                case "accept", "coop_accept" -> UiTheme.ICON.CHECK;
                case "decline", "coop_decline" -> UiTheme.ICON.CLOSE;
                default -> UiTheme.ICON.TOOLS;
            };
            FlatButton b = new FlatButton(panelX + 12, by, innerW, BTN_H, Component.literal(opt.label()), () -> {
                if (Minecraft.getInstance().getConnection() != null) {
                    EarthGpsServices.network().sendToServer(new WorkerPromptActionPayload(opt.action(), payload.id(), opt.target()));
                }
                onClose();
            }).icon(icon, 12);
            if (accent != 0) {
                b.accent(() -> opt.style() == WorkerPromptPayload.STYLE_ACCENT ? UiTheme.accent() : accent);
                if (opt.style() == WorkerPromptPayload.STYLE_SUCCESS || opt.style() == WorkerPromptPayload.STYLE_ACCENT) {
                    b.primary(true);
                }
            }
            if (!opt.hint().isBlank()) {
                b.hoverNote(Component.literal(opt.hint()));
            }
            addFlat(b);
            by += BTN_H + BTN_GAP;
        }
    }

    private void addFlat(FlatButton button) {
        button.motion(buttonMotion.button((button.getX() - panelX) + ":" + (button.getY() - panelY)));
        flatButtons.add(button);
        addRenderableWidget(button);
    }

    @Override
    protected void renderContent(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        int headerH = 28;
        boolean shadow = UiDraw.menuTextShadow();

        UiDraw.window(g, panelX, panelY, panelW, panelH, headerH);

        UiDraw.icon(g, UiTheme.ICON.MAP, panelX + 10, panelY + 8, 12, UiTheme.accent());
        String clippedTitle = this.font.plainSubstrByWidth(payload.title(), panelW - 56);
        g.text(this.font, clippedTitle, panelX + 26, panelY + 10, UiTheme.textPrimary(), shadow);

        int sy = panelY + headerH + 10;
        for (FormattedCharSequence line : subtitleLines) {
            g.text(this.font, line, panelX + 12, sy, UiTheme.textMuted(), shadow);
            sy += 11;
        }

        super.renderContent(g, mouseX, mouseY, partialTick);
        for (FlatButton btn : flatButtons) {
            if (btn.containsPoint(mouseX, mouseY) && btn.hoverNote() != null) {
                g.setTooltipForNextFrame(this.font, btn.hoverNote(), mouseX, mouseY);
                break;
            }
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
