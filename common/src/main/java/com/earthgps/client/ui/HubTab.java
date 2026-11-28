package com.earthgps.client.ui;

import com.earthgps.net.HubActionPayload;
import com.earthgps.net.HubStatePayload;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.network.chat.Component;

public interface HubTab {
    interface Host {
        HubStatePayload state();
        Font font();
        String lang();
        Component txt(String key, Object... args);
        <T extends GuiEventListener & Renderable & NarratableEntry> T addControl(T widget);
        FlatButton addFlat(FlatButton button);
        void send(HubActionPayload payload, boolean closeAfter);
        void closeScreen();
        void setHoverNote(Component note);
        default String dropNotice() { return ""; }
        default int dropNoticeColor() { return UiTheme.textMuted(); }
    }

    void init(Host host, int x, int y, int w, int h);
    void render(Host host, GuiGraphicsExtractor g, int x, int y, int w, int h, int mouseX, int mouseY, float dt);

    default boolean mouseClicked(Host host, double mouseX, double mouseY, int button) { return false; }
    default boolean mouseDragged(Host host, double mouseX, double mouseY, int button, double dragX, double dragY) { return false; }
    default boolean mouseReleased(Host host, double mouseX, double mouseY, int button) { return false; }
    default boolean mouseScrolled(Host host, double mouseX, double mouseY, double scrollY) { return false; }
    default boolean keyPressed(Host host, int keyCode, int scanCode, int modifiers) { return false; }
}
