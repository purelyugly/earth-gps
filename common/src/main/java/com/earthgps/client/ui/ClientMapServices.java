package com.earthgps.client.ui;

import com.earthgps.config.ExternalServiceConfig;
import com.earthgps.platform.EarthGpsServices;

final class ClientMapServices {
    private static final class Holder {
        private static final ExternalServiceConfig CONFIG = new ExternalServiceConfig(EarthGpsServices.platform().configDir());
    }

    private ClientMapServices() {}

    static ExternalServiceConfig.Settings current() {
        return Holder.CONFIG.current();
    }

    static String cacheKey(String url) {
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(url.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
