package com.earthgps.client.ui;

import com.earthgps.platform.EarthGpsServices;
import net.minecraft.resources.Identifier;

public final class UiTheme {
    public static final Identifier ICONS_TEXTURE =
            Identifier.fromNamespaceAndPath(EarthGpsServices.MOD_ID, "textures/gui/icons.png");
    public static final int ICON_CELL = 24;
    public static final int ICON_SHEET_WIDTH = 888;
    public static final int ICON_SHEET_HEIGHT = 24;

    public static final int DEFAULT_ACCENT = UiPalette.DEFAULT_ACCENT;
    public static final int DEFAULT_TONE = UiPalette.DEFAULT_TONE;
    private static float renderOpacity = 1.0f;

    static float renderOpacity() { return renderOpacity; }
    static void setRenderOpacity(float opacity) { renderOpacity = Math.clamp(opacity, 0, 1); }
    public static int success() { return faded(0xFF70C98B); }
    public static int warning() { return faded(0xFFE9B768); }
    public static int danger() { return faded(0xFFF08080); }
    public static int shadowInset() { return faded(0x30000000); }
    private static int faded(int color) { return UiAnim.scaleAlpha(color, renderOpacity); }
    private static UiPalette palette = UiPalette.create(DEFAULT_ACCENT, DEFAULT_TONE);

    public static void apply(int accent, int tone) {
        palette = UiPalette.create(accent, tone);
    }

    public static int accent() {
        return faded(palette.accent());
    }

    public static int bgWindow() { return faded(palette.bgWindow()); }
    public static int bgHeader() { return faded(palette.bgHeader()); }
    public static int bgSidebar() { return faded(palette.bgSidebar()); }
    public static int bgSection() { return faded(palette.bgSection()); }
    public static int bgInput() { return faded(palette.bgInput()); }
    public static int bgButton() { return faded(palette.bgButton()); }
    public static int bgButtonHover() { return faded(palette.bgButtonHover()); }
    public static int bgButtonDisabled() { return faded(palette.bgButtonDisabled()); }
    public static int bgChip() { return faded(palette.bgChip()); }
    public static int borderOuter() { return faded(palette.borderOuter()); }
    public static int borderSubtle() { return faded(palette.borderSubtle()); }
    public static int borderHover() { return faded(palette.borderHover()); }
    public static int highlightTop() { return faded(palette.highlightTop()); }
    public static int textPrimary() { return faded(palette.textPrimary()); }
    public static int textMuted() { return faded(palette.textMuted()); }
    public static int textDim() { return faded(palette.textDim()); }

    public enum ICON {
        ARROW_UP,
        ARROW_DOWN,
        ARROW_LEFT,
        ARROW_RIGHT,
        TARGET,
        CHECK,
        CLOSE,
        BACK,
        LOCK,
        REFRESH,
        COMPASS,
        MAP,
        MAP_PIN,
        BOOKMARK,
        SEARCH,
        TRASH,
        PLUS,
        SHUFFLE,
        BOOK,
        TOOLS,
        COFFEE,
        BUS,
        TREE,
        CART,
        COINS,
        STAR,
        EYE,
        FLAG,
        UNLOCK,
        SUN,
        MINUS,
        CLOCK,
        TROPHY,
        PLAY,
        GLOBE,
        HOME,
        MOON
    }

    private UiTheme() {}

    public static int withAlpha(int rgb, int alpha) {
        return (Math.clamp(Math.round(alpha * renderOpacity), 0, 255) << 24) | (rgb & 0x00FFFFFF);
    }
}
