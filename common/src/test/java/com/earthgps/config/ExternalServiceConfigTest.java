package com.earthgps.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;

import static org.junit.jupiter.api.Assertions.*;

class ExternalServiceConfigTest {
    @TempDir Path directory;

    @Test
    void publicGeocoderNeverReceivesAutomaticAddressUpdates() throws Exception {
        var config = new ExternalServiceConfig(directory);
        assertFalse(config.allowsAutomaticAddresses());
        Path path = directory.resolve("earthgps/services.json");
        Files.writeString(path, "{\"automaticAddressQueries\":true}");
        config.reload();
        assertFalse(config.allowsAutomaticAddresses());
        assertTrue(config.current().routingUrl.contains("/routed-foot/"));
    }

    @Test
    void changedProviderReloadsWithoutRestartAndAllowsExplicitAutomaticQueries() throws Exception {
        var config = new ExternalServiceConfig(directory);
        Path path = directory.resolve("earthgps/services.json");
        Files.writeString(path, "{\"geocoderUrl\":\"https://geocoder.example.org/\",\"automaticAddressQueries\":true}");
        Files.setLastModifiedTime(path, FileTime.fromMillis(System.currentTimeMillis() + 5000));
        assertEquals("https://geocoder.example.org/reverse", config.geocoderEndpoint("reverse"));
        assertTrue(config.allowsAutomaticAddresses());
    }

    @Test
    void rejectsInsecureRemoteUrlsAndMissingAttribution() throws Exception {
        var config = new ExternalServiceConfig(directory);
        Path path = directory.resolve("earthgps/services.json");
        for (String json : new String[]{"{\"geocoderUrl\":\"http://remote.example.org/\"}", "{\"tileAttribution\":\"\"}", "{\"tileUrl\":\"https://tiles.example.org/fixed.png\"}"}) {
            Files.writeString(path, json);
            assertThrows(IllegalArgumentException.class, config::reload);
        }
    }
}
