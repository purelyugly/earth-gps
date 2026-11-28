package com.earthgps.http;

import com.earthgps.config.ExternalServiceConfig;
import com.earthgps.config.GeoZone;
import com.earthgps.geo.MercatorProjection;
import com.earthgps.i18n.ModMessages;
import com.earthgps.nav.RoutingService;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class ServiceIntegrationTest {
    @TempDir Path directory;

    @Test
    void configuredProvidersUseIdentificationCachingAndDistinctCacheNamespaces() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        AtomicInteger identified = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            requests.incrementAndGet();
            if (GeoHttpClient.USER_AGENT.equals(exchange.getRequestHeaders().getFirst("User-Agent"))) identified.incrementAndGet();
            String path = exchange.getRequestURI().getPath();
            String body = path.contains("/route/")
                    ? "{\"code\":\"Ok\",\"routes\":[{\"distance\":200,\"geometry\":{\"coordinates\":[[2.29,48.85],[2.30,48.86]]}}]}"
                    : "{\"display_name\":\"Paris\",\"address\":{\"road\":\"Test road\",\"city\":\"Paris\",\"country_code\":\"fr\"}}";
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            try (var output = exchange.getResponseBody()) { output.write(bytes); }
        });
        server.start();
        try {
            var config = new ExternalServiceConfig(directory);
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            configure(config, base, "a");
            try (var http = new GeoHttpClient(config)) {
                var cache = new GeoCacheManager(directory, http.cacheScheduler());
                var geocoder = new NominatimGeocoder(http, cache);
                assertEquals("Paris", geocoder.reverse(48.85, 2.29, "en").city());
                assertEquals("Paris", geocoder.reverseAutomatically(48.85, 2.29, "en").city());
                assertEquals(1, requests.get());
                configure(config, base, "b");
                assertEquals("Paris", geocoder.reverse(48.85, 2.29, "en").city());
                assertEquals(2, requests.get(), "Different providers must not share cached addresses");

                var routes = new RoutingService(http, null, new ModMessages());
                var zone = new GeoZone(0, "Paris", 0, 0, new MercatorProjection(48.85, 2.29, 1),
                        48, 2, 49, 3, List.of(), 1, 1, false);
                var first = routes.calculateRoute(zone, 48.85, 2.29, 48.86, 2.30, "First");
                assertEquals(200, first.totalDistance());
                assertEquals("Second", routes.calculateRoute(zone, 48.85, 2.29, 48.86, 2.30, "Second").destName());
                assertEquals(3, requests.get(), "Identical routes should reuse cached geometry");
                assertEquals(requests.get(), identified.get());
                cache.save();
            }
        } finally { server.stop(0); }
    }

    private void configure(ExternalServiceConfig config, String base, String prefix) throws Exception {
        Files.writeString(directory.resolve("earthgps/services.json"), "{\"geocoderUrl\":\"" + base + "/" + prefix
                + "/\",\"automaticAddressQueries\":true,\"routingUrl\":\"" + base + "/route/v1/driving/\"}");
        config.reload();
    }
}
