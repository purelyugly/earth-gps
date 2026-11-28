package com.earthgps.client;

import net.minecraft.client.Minecraft;
import org.lwjgl.sdl.SDLDialog;
import org.lwjgl.sdl.SDL_DialogFileCallback;
import org.lwjgl.sdl.SDL_DialogFileFilter;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Non-blocking native OS open/save file dialog backed by LWJGL SDL3 (used by Minecraft 26.3).
 */
final class NativeFileDialog {
    private static final AtomicBoolean OPEN = new AtomicBoolean(false);

    private NativeFileDialog() {}

    static boolean showOpenFile(String defaultLocation, String filterName, String filterPattern, Consumer<String> onResult) {
        return show(false, defaultLocation, filterName, filterPattern, onResult);
    }

    static boolean showSaveFile(String defaultLocation, String filterName, String filterPattern, Consumer<String> onResult) {
        return show(true, defaultLocation, filterName, filterPattern, onResult);
    }

    private static boolean show(boolean save, String defaultLocation, String filterName, String filterPattern,
                                Consumer<String> onResult) {
        if (!OPEN.compareAndSet(false, true)) return false;
        Minecraft mc = Minecraft.getInstance();
        long window = (mc != null && mc.getWindow() != null) ? mc.getWindow().handle() : 0L;

        AtomicReference<SDL_DialogFileCallback> callbackRef = new AtomicReference<>();
        SDL_DialogFileCallback callback = SDL_DialogFileCallback.create((userdata, filelist, filter) -> {
            String picked = null;
            if (filelist != 0L) {
                long first = MemoryUtil.memGetAddress(filelist);
                if (first != 0L) {
                    picked = MemoryUtil.memUTF8(first);
                }
            }
            OPEN.set(false);
            SDL_DialogFileCallback cb = callbackRef.getAndSet(null);
            if (cb != null) cb.free();
            if (onResult != null) {
                onResult.accept(picked);
            }
        });
        callbackRef.set(callback);

        try (MemoryStack stack = MemoryStack.stackPush()) {
            SDL_DialogFileFilter.Buffer filters = null;
            if (filterName != null && !filterName.isBlank() && filterPattern != null && !filterPattern.isBlank()) {
                filters = SDL_DialogFileFilter.calloc(1, stack);
                ByteBuffer nameBuf = stack.UTF8(filterName);
                ByteBuffer patBuf = stack.UTF8(filterPattern);
                filters.get(0).name(nameBuf).pattern(patBuf);
            }
            String loc = (defaultLocation != null && !defaultLocation.isBlank()) ? defaultLocation : null;
            if (save) {
                SDLDialog.SDL_ShowSaveFileDialog(callback, 0L, window, filters, loc);
            } else {
                SDLDialog.SDL_ShowOpenFileDialog(callback, 0L, window, filters, loc, false);
            }
            return true;
        } catch (Throwable t) {
            OPEN.set(false);
            SDL_DialogFileCallback cb = callbackRef.getAndSet(null);
            if (cb != null) cb.free();
            return false;
        }
    }
}
