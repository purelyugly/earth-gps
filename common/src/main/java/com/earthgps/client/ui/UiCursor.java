package com.earthgps.client.ui;

import com.mojang.blaze3d.platform.cursor.CursorType;
import com.mojang.blaze3d.platform.cursor.CursorTypes;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.lwjgl.sdl.SDLMouse;

import java.nio.FloatBuffer;

public final class UiCursor {
    public enum Kind {
        ARROW,
        POINTER,
        RESIZE_EW,
        TEXT,
        CROSSHAIR
    }

    private static Kind desired = Kind.ARROW;

    private UiCursor() {}

    public static void beginFrame() {
        desired = Kind.ARROW;
    }

    public static void requestPointer() {
        desired = Kind.POINTER;
    }

    public static void requestResizeEW() {
        desired = Kind.RESIZE_EW;
    }

    public static void requestText() {
        desired = Kind.TEXT;
    }

    public static void requestCrosshair() {
        desired = Kind.CROSSHAIR;
    }

    public static void applyFrame(GuiGraphicsExtractor g) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getWindow() == null || mc.mouseHandler.isMouseGrabbed()) {
            reset();
            return;
        }
        CursorType type = switch (desired) {
            case POINTER -> CursorTypes.POINTING_HAND;
            case RESIZE_EW -> CursorTypes.RESIZE_EW;
            case TEXT -> CursorTypes.IBEAM;
            case CROSSHAIR -> CursorTypes.CROSSHAIR;
            case ARROW -> CursorTypes.ARROW;
        };
        if (g != null) {
            g.requestCursor(type);
        } else {
            mc.getWindow().selectCursor(type);
        }
    }

    public static void applyFrame() {
        applyFrame(null);
    }

    public static void reset() {
        desired = Kind.ARROW;
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.getWindow() != null) {
            mc.getWindow().selectCursor(CursorTypes.ARROW);
        }
    }

    static boolean isLeftMouseDown() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getWindow() == null) return false;
        return (SDLMouse.SDL_GetMouseState((FloatBuffer) null, (FloatBuffer) null) & SDLMouse.SDL_BUTTON_LMASK) != 0;
    }
}
