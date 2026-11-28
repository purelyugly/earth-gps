package com.earthgps.client.ui;

import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.lang.reflect.Field;
import java.util.List;

final class UiBlur {
    private static boolean externalBlurChecked = false;

    private UiBlur() {}

    static void renderMenuBlur(GuiGraphicsExtractor g, float visibility) {
        suppressExternalBlurMod();
        if (!ClientUiConfig.menuBlurEnabled() || visibility < 0.08f) return;
        g.blurBeforeThisStratum();
    }

    @SuppressWarnings("unchecked")
    private static void suppressExternalBlurMod() {
        if (externalBlurChecked) return;
        externalBlurChecked = true;
        try {
            Class<?> cfg = Class.forName("eu.midnightdust.blur.config.BlurConfig");
            Field disabledField = cfg.getField("forceDisabledScreens");
            if (disabledField.get(null) instanceof List<?> rawList) {
                List<String> list = (List<String>) rawList;
                for (String cls : List.of(
                        EarthGpsHubScreen.class.getName(),
                        AreaSelectionScreen.class.getName(),
                        WorkerChoiceScreen.class.getName(),
                        ThemeColorScreen.class.getName(),
                        WorldModeSelectScreen.class.getName(),
                        SoloRoundScreen.class.getName(),
                        SoloShopScreen.class.getName(),
                        SoloMatchConfigScreen.class.getName(),
                        GeoTabScreen.class.getName()
                )) {
                    if (!list.contains(cls)) {
                        list.add(cls);
                    }
                }
            }
        } catch (Throwable ignored) {}
    }
}
