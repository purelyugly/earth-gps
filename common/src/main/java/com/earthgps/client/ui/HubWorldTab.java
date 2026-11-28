package com.earthgps.client.ui;

import com.earthgps.client.ClientArnisSetup;
import com.earthgps.net.HubActionPayload;
import com.earthgps.net.HubStatePayload;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

import java.nio.file.Path;

final class HubWorldTab implements HubTab {
    @Override
    public void init(Host host, int x, int y, int w, int h) {
        HubStatePayload s = host.state();
        int pad = 0;
        int innerW = w;
        int halfW = (innerW - 6) / 2;

        boolean busy = s.arnisBusy() || s.queueSize() > 0;
        boolean showStatus = busy || !s.arnisAvailable();
        int btnY = showStatus ? (y + 32) : (y + 22);

        FlatButton expandBtn = new FlatButton(x + pad, btnY, halfW, 20, host.txt("hub.world.expand"),
                () -> host.send(HubActionPayload.simple(HubActionPayload.Action.OPEN_EXPAND), false))
                .icon(UiTheme.ICON.MAP, 12)
                .accent(UiTheme.success())
                .primary(true);
        if (!s.isOp()) {
            expandBtn.active = false;
            expandBtn.hoverNote(host.txt("menu.explore.expand.need_op"));
        }
        host.addFlat(expandBtn);

        FlatButton regenBtn = new FlatButton(x + pad + halfW + 6, btnY, innerW - halfW - 6, 20, host.txt("hub.world.regen"),
                () -> host.send(HubActionPayload.simple(HubActionPayload.Action.OPEN_REGEN), false))
                .icon(UiTheme.ICON.REFRESH, 12);
        if (!s.isOp()) {
            regenBtn.active = false;
            regenBtn.hoverNote(host.txt("menu.explore.expand.need_op"));
        }
        host.addFlat(regenBtn);

        if (busy) {
            FlatButton cancelBtn = new FlatButton(x + pad, y + 56, innerW, 20, host.txt("hub.world.cancel_gen"),
                    () -> host.send(HubActionPayload.simple(HubActionPayload.Action.ARNIS_CANCEL), false))
                    .icon(UiTheme.ICON.CLOSE, 12)
                    .accent(UiTheme.danger());
            cancelBtn.active = s.isOp();
            host.addFlat(cancelBtn);
        }

        int arnisCardH = busy ? 84 : (showStatus ? 60 : 48);
        int cardGap = busy ? 6 : 8;
        int genY = y + arnisCardH + cardGap;
        GenSettingsBar.addControls(host, x + pad, genY + 20, innerW, s.isOp());

        int localY = genY + 70 + cardGap;
        host.addFlat(new FlatButton(x + w - pad - 20, localY + 20, 20, 20, Component.empty(),
                ClientArnisSetup::triggerRecheck)
                .icon(UiTheme.ICON.REFRESH, 12)
                .hoverNote(host.txt("hub.world.check")));

        int gap = 6;
        int bW = (innerW - gap * 2) / 3;
        int b3 = innerW - bW * 2 - gap * 2;
        int bx = x + pad;
        int by = localY + 44;

        host.addFlat(new FlatButton(bx, by, bW, 20, host.txt("hub.world.browse"),
                () -> ClientArnisSetup.browseAndSelectExecutable(null))
                .icon(UiTheme.ICON.TOOLS, 12)
                .hoverNote(host.txt("hub.world.browse_hint")));
        host.addFlat(new FlatButton(bx + bW + gap, by, bW, 20, host.txt("hub.world.folder"),
                ClientArnisSetup::openLocalFolder)
                .icon(UiTheme.ICON.MAP, 12)
                .hoverNote(host.txt("hub.world.folder_hint")));
        host.addFlat(new FlatButton(bx + (bW + gap) * 2, by, b3, 20, host.txt("hub.world.download"),
                ClientArnisSetup::openDownloadPage)
                .icon(UiTheme.ICON.ARROW_DOWN, 12)
                .hoverNote(host.txt("hub.world.download_hint")));
    }

    @Override
    public void render(Host host, GuiGraphicsExtractor g, int x, int y, int w, int h, int mouseX, int mouseY, float dt) {
        HubStatePayload s = host.state();
        boolean busy = s.arnisBusy() || s.queueSize() > 0;
        boolean showStatus = busy || !s.arnisAvailable();
        int arnisCardH = busy ? 84 : (showStatus ? 60 : 48);
        int cardGap = busy ? 6 : 8;

        boolean shadow = UiDraw.menuTextShadow();
        g.text(host.font(), host.txt("hub.world.arnis_title"), x, y + 6, UiTheme.textMuted(), shadow);

        if (showStatus) {
            int dotColor = s.arnisBusy() ? UiTheme.warning() : UiTheme.danger();
            g.fill(x, y + 19, x + 5, y + 24, dotColor);
            String statusKey = s.arnisBusy() ? "hub.world.state_busy" : "hub.world.state_missing";
            g.text(host.font(), host.txt(statusKey), x + 10, y + 18, UiTheme.textPrimary(), shadow);
        }

        int genY = y + arnisCardH + cardGap;
        UiDraw.sectionPanel(g, x, genY, w, 70);
        g.text(host.font(), host.txt("hub.gen.title"), x, genY + 6, UiTheme.textMuted(), shadow);

        int localY = genY + 70 + cardGap;
        UiDraw.sectionPanel(g, x, localY, w, 70);
        g.text(host.font(), host.txt("hub.world.local_title"), x, localY + 6, UiTheme.textMuted(), shadow);

        Component dropHint = host.txt("hub.world.drop_hint");
        g.text(host.font(), dropHint, x + w - host.font().width(dropHint), localY + 6, UiTheme.textDim(), shadow);

        String notice = host.dropNotice();
        int pathMaxW = w - 36;
        if (notice != null && !notice.isBlank()) {
            int col = host.dropNoticeColor();
            g.fill(x, localY + 27, x + 5, localY + 32, col);
            String clipped = host.font().plainSubstrByWidth(notice, pathMaxW);
            g.text(host.font(), clipped, x + 10, localY + 26, col, shadow);
        } else {
            Path exe = ClientArnisSetup.resolvedExecutable();
            boolean localOk = exe != null;
            g.fill(x, localY + 27, x + 5, localY + 32, localOk ? UiTheme.success() : UiTheme.textDim());
            if (localOk) {
                String shortPath = shortenPath(exe.toString(), host, pathMaxW);
                g.text(host.font(), shortPath, x + 10, localY + 26, UiTheme.textPrimary(), shadow);
            } else {
                String miss = host.font().plainSubstrByWidth(host.txt("hub.world.local_missing").getString(), pathMaxW);
                g.text(host.font(), miss, x + 10, localY + 26, UiTheme.textMuted(), shadow);
            }
        }
    }

    private static String shortenPath(String fullPath, Host host, int maxW) {
        if (host.font().width(fullPath) <= maxW) return fullPath;
        String prefix = "…";
        int avail = Math.max(24, maxW - host.font().width(prefix));
        String tail = fullPath;
        while (!tail.isEmpty() && host.font().width(tail) > avail) {
            int sep = tail.indexOf('\\', 1);
            int slash = tail.indexOf('/', 1);
            int cut = (sep > 0 && slash > 0) ? Math.min(sep, slash) : Math.max(sep, slash);
            if (cut > 0 && cut < tail.length() - 1) {
                tail = tail.substring(cut);
            } else {
                tail = tail.substring(1);
            }
        }
        return prefix + tail;
    }
}
