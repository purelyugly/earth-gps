package com.earthgps.client.ui;

import com.earthgps.arnis.ArnisGenSettings;
import com.earthgps.net.HubActionPayload;
import net.minecraft.network.chat.Component;

final class GenSettingsBar {
    private GenSettingsBar() {}

    static void addControls(HubTab.Host host, int x, int y, int w, boolean editable) {
        ArnisGenSettings cur = host.state().genSettings();
        int gap = 6;
        int halfW = (w - gap) / 2;
        int btnH = 20;

        FlatButton interiorBtn = new FlatButton(x, y, halfW, btnH, host.txt("hub.gen.interior"),
                () -> send(host, new ArnisGenSettings(!cur.interior(), cur.winter(), cur.roadDetail(), cur.signage())))
                .alignLeft(true)
                .toggle(cur.interior(), UiTheme::accent);
        interiorBtn.active = editable;
        host.addFlat(interiorBtn);

        FlatButton winterBtn = new FlatButton(x + halfW + gap, y, w - halfW - gap, btnH, host.txt("hub.gen.winter"),
                () -> send(host, new ArnisGenSettings(cur.interior(), !cur.winter(), cur.roadDetail(), cur.signage())))
                .alignLeft(true)
                .toggle(cur.winter(), UiTheme::accent);
        winterBtn.active = editable;
        host.addFlat(winterBtn);

        Component roadVal = host.txt("hub.gen.road." + cur.roadDetail().cliValue());
        FlatButton roadBtn = new FlatButton(x, y + btnH + 4, halfW, btnH, host.txt("hub.gen.road"),
                () -> send(host, new ArnisGenSettings(cur.interior(), cur.winter(), cur.roadDetail().next(), cur.signage())))
                .alignLeft(true)
                .rightBadge(roadVal, UiTheme::accent);
        roadBtn.active = editable;
        host.addFlat(roadBtn);

        Component signVal = host.txt("hub.gen.signage." + cur.signage().cliValue());
        FlatButton signBtn = new FlatButton(x + halfW + gap, y + btnH + 4, w - halfW - gap, btnH, host.txt("hub.gen.signage"),
                () -> send(host, new ArnisGenSettings(cur.interior(), cur.winter(), cur.roadDetail(), cur.signage().next())))
                .alignLeft(true)
                .rightBadge(signVal, () -> cur.signage() == ArnisGenSettings.Signage.NONE ? UiTheme.textDim() : UiTheme.accent());
        signBtn.active = editable;
        host.addFlat(signBtn);
    }

    private static void send(HubTab.Host host, ArnisGenSettings next) {
        host.send(HubActionPayload.withTextInt(HubActionPayload.Action.UPDATE_GEN_SETTINGS, "", next.packMask()), false);
    }
}
