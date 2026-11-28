package com.earthgps.platform;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ServiceLoader;

public final class EarthGpsServices {
    public static final String MOD_ID = "earthgps";
    public static final Logger LOGGER = LoggerFactory.getLogger("EarthGPS");

    private static volatile PlatformServices platform;
    private static volatile NetworkBridge network;

    private EarthGpsServices() {}

    public static PlatformServices platform() {
        PlatformServices current = platform;
        if (current == null) {
            current = load(PlatformServices.class);
            platform = current;
        }
        return current;
    }

    public static NetworkBridge network() {
        NetworkBridge current = network;
        if (current == null) {
            current = load(NetworkBridge.class);
            network = current;
        }
        return current;
    }

    public static void init(PlatformServices platformServices, NetworkBridge networkBridge) {
        platform = platformServices;
        network = networkBridge;
    }

    private static <T> T load(Class<T> serviceType) {
        return ServiceLoader.load(serviceType)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException(
                        "Missing META-INF/services binding for " + serviceType.getName()));
    }
}
