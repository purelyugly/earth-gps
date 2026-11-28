package com.earthgps.platform;

import java.nio.file.Path;

public interface PlatformServices {
    Path configDir();

    Path gameDir();

    boolean isModLoaded(String modId);

    boolean isClientSide();
}
