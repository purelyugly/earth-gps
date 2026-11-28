package com.earthgps.http;

import com.earthgps.config.ExternalServiceConfig;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

public final class GeoHttpClient implements AutoCloseable {
    private static final RequestGate ROUTING_GATE = new RequestGate(Duration.ofMillis(1100));
    private static final RequestGate WEATHER_GATE = new RequestGate(Duration.ofMillis(250));
    private final ExternalServiceConfig services;
    public static final String USER_AGENT = "EarthGPS (+https://github.com/purelyugly/earth-gps)";

    private static final Logger LOGGER = LoggerFactory.getLogger(GeoHttpClient.class);
    private static final RequestGate NOMINATIM_GATE = new RequestGate(Duration.ofMillis(1100));
    private static final long NOMINATIM_QUEUE_TIMEOUT_SECONDS = 30L;

    private final HttpClient client;
    private final ExecutorService ioExecutor;
    private final ExecutorService nominatimExecutor;
    private final ScheduledExecutorService cacheScheduler;

    public GeoHttpClient(ExternalServiceConfig services) {
        this.services = services;
        this.client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        this.ioExecutor = Executors.newVirtualThreadPerTaskExecutor();
        this.nominatimExecutor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "earthgps-nominatim");
            t.setDaemon(true);
            return t;
        });
        this.cacheScheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "earthgps-cache");
            t.setDaemon(true);
            return t;
        });
    }

    public ScheduledExecutorService cacheScheduler() {
        return cacheScheduler;
    }

    public ExternalServiceConfig services() {
        return services;
    }

    public HttpResponse<String> getRoute(String url) throws IOException, InterruptedException {
        ROUTING_GATE.awaitTurn();
        HttpResponse<String> response = get(url, Duration.ofSeconds(15), null);
        if (response.statusCode() == 429 || response.statusCode() == 503) {
            ROUTING_GATE.defer(retryDelay(response));
        }
        return response;
    }

    public void runAsync(Runnable task) {
        ioExecutor.execute(() -> {
            try {
                task.run();
            } catch (Throwable t) {
                LOGGER.error("Unhandled error in EarthGPS async task", t);
            }
        });
    }

    public HttpResponse<String> get(String url, Duration timeout, String acceptLanguage)
            throws IOException, InterruptedException {
        return client.send(buildRequest(url, timeout, acceptLanguage, null), HttpResponse.BodyHandlers.ofString());
    }

    public HttpResponse<String> getWeather(String url, Duration timeout, String ifModifiedSince)
            throws IOException, InterruptedException {
        WEATHER_GATE.awaitTurn();
        HttpResponse<String> response = client.send(
                buildRequest(url, timeout, null, ifModifiedSince),
                HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() == 429 || response.statusCode() == 503) {
            WEATHER_GATE.defer(retryDelay(response));
        }
        return response;
    }

    public HttpResponse<String> getNominatim(String url, Duration timeout, String acceptLanguage)
            throws IOException, InterruptedException {
        HttpRequest request = buildRequest(url, timeout, acceptLanguage, null);
        Future<HttpResponse<String>> future = nominatimExecutor.submit(() -> {
            NOMINATIM_GATE.awaitTurn();
            try {
                HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() == 429 || response.statusCode() == 503) {
                    NOMINATIM_GATE.defer(retryDelay(response));
                }
                return response;
            } finally {
                NOMINATIM_GATE.defer(Duration.ofMillis(1100));
            }
        });

        try {
            return future.get(NOMINATIM_QUEUE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            future.cancel(true);
            throw new IOException("Nominatim request timed out in queue", e);
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof IOException ioe) throw ioe;
            if (cause instanceof InterruptedException ie) {
                Thread.currentThread().interrupt();
                throw ie;
            }
            if (cause instanceof RuntimeException re) throw re;
            throw new IOException("Nominatim request failed", cause);
        }
    }

    public static String acceptLanguageHeader(String lang) {
        return "ru".equals(lang) ? "ru,en;q=0.8" : "en,ru;q=0.5";
    }

    private static Duration retryDelay(HttpResponse<?> response) {
        String value = response.headers().firstValue("Retry-After").orElse("");
        try {
            return Duration.ofSeconds(Math.clamp(Long.parseLong(value), 1, 31_536_000));
        } catch (NumberFormatException notSeconds) {
            try {
                long seconds = Duration.between(java.time.Instant.now(), java.time.ZonedDateTime.parse(value,
                        java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME).toInstant()).toSeconds();
                return Duration.ofSeconds(Math.clamp(seconds, 1, 31_536_000));
            } catch (java.time.format.DateTimeParseException notDate) {
                return Duration.ofSeconds(60);
            }
        }
    }

    public static String safeErrorMessage(Throwable t) {
        if (t == null) return "Unknown error";
        String msg = t.getMessage();
        return (msg != null && !msg.isBlank()) ? msg : t.getClass().getSimpleName();
    }

    private HttpRequest buildRequest(String url, Duration timeout, String acceptLanguage, String ifModifiedSince) {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json")
                .timeout(timeout)
                .GET();

        if (acceptLanguage != null && !acceptLanguage.isBlank()) {
            builder.header("Accept-Language", acceptLanguage);
        }
        if (ifModifiedSince != null && !ifModifiedSince.isBlank()) {
            builder.header("If-Modified-Since", ifModifiedSince);
        }
        return builder.build();
    }

    @Override
    public void close() {
        ioExecutor.shutdown();
        nominatimExecutor.shutdownNow();
        cacheScheduler.shutdown();
        client.close();
    }
}
