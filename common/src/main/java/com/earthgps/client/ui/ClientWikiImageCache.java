package com.earthgps.client.ui;

import com.earthgps.http.GeoHttpClient;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

public final class ClientWikiImageCache {
    public enum Status { EMPTY, LOADING, READY, FAILED }

    public record Entry(Status status, Identifier textureId, int width, int height) {
        public static final Entry EMPTY = new Entry(Status.EMPTY, null, 0, 0);
        public static final Entry LOADING = new Entry(Status.LOADING, null, 0, 0);
        public static final Entry FAILED = new Entry(Status.FAILED, null, 0, 0);
    }

    private static final Logger LOGGER = LoggerFactory.getLogger(ClientWikiImageCache.class);
    private static final String ALLOWED_PREFIX = "https://upload.wikimedia.org/";
    private static final int MAX_ENTRIES = 12;
    private static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final int MAX_DIM = 360;

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(6))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    private static final AtomicInteger SEQ = new AtomicInteger(1);
    private static final Map<String, Entry> CACHE = new LinkedHashMap<>(16, 0.75f, true);

    private ClientWikiImageCache() {}

    public static boolean isAllowedUrl(String url) {
        return url != null && url.startsWith(ALLOWED_PREFIX);
    }

    public static Entry getOrLoad(String url) {
        if (!isAllowedUrl(url)) return Entry.EMPTY;
        synchronized (CACHE) {
            Entry existing = CACHE.get(url);
            if (existing != null) return existing;
            CACHE.put(url, Entry.LOADING);
        }
        Thread.ofVirtual().name("earthgps-wiki-img").start(() -> fetchAndDecode(url));
        return Entry.LOADING;
    }

    public static void clear() {
        Minecraft mc = Minecraft.getInstance();
        synchronized (CACHE) {
            for (Entry e : CACHE.values()) {
                if (e.textureId() != null) {
                    Identifier id = e.textureId();
                    mc.execute(() -> mc.getTextureManager().release(id));
                }
            }
            CACHE.clear();
        }
    }

    private static void fetchAndDecode(String url) {
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .header("User-Agent", GeoHttpClient.USER_AGENT)
                    .header("Accept", "image/png,image/jpeg,image/*;q=0.8")
                    .timeout(Duration.ofSeconds(8))
                    .GET()
                    .build();
            HttpResponse<byte[]> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofByteArray());
            if (resp.statusCode() != 200) {
                markFailed(url);
                return;
            }
            byte[] bytes = resp.body();
            if (bytes == null || bytes.length == 0 || bytes.length > MAX_BYTES) {
                markFailed(url);
                return;
            }

            BufferedImage src = ImageIO.read(new ByteArrayInputStream(bytes));
            if (src == null || src.getWidth() <= 0 || src.getHeight() <= 0) {
                markFailed(url);
                return;
            }

            BufferedImage scaled = scaleIfNeeded(src);
            NativeImage nativeImg = toNativeImage(scaled);
            int w = nativeImg.getWidth();
            int h = nativeImg.getHeight();

            Minecraft mc = Minecraft.getInstance();
            mc.execute(() -> uploadTexture(mc, url, nativeImg, w, h));
        } catch (Exception e) {
            LOGGER.debug("Failed to load wiki thumbnail {}: {}", url, e.getMessage());
            markFailed(url);
        }
    }

    private static void uploadTexture(Minecraft mc, String url, NativeImage img, int w, int h) {
        try {
            Identifier id = Identifier.fromNamespaceAndPath("earthgps", "dynamic/wiki_" + SEQ.getAndIncrement());
            DynamicTexture tex = new DynamicTexture(id::toString, img);
            mc.getTextureManager().register(id, tex);
            Identifier evictedId = null;
            synchronized (CACHE) {
                CACHE.put(url, new Entry(Status.READY, id, w, h));
                if (CACHE.size() > MAX_ENTRIES) {
                    Iterator<Map.Entry<String, Entry>> it = CACHE.entrySet().iterator();
                    if (it.hasNext()) {
                        Map.Entry<String, Entry> oldest = it.next();
                        if (oldest.getValue().textureId() != null) {
                            evictedId = oldest.getValue().textureId();
                        }
                        it.remove();
                    }
                }
            }
            if (evictedId != null) {
                mc.getTextureManager().release(evictedId);
            }
        } catch (Exception e) {
            img.close();
            markFailed(url);
        }
    }

    private static void markFailed(String url) {
        synchronized (CACHE) {
            CACHE.put(url, Entry.FAILED);
        }
    }

    private static BufferedImage scaleIfNeeded(BufferedImage src) {
        int w = src.getWidth();
        int h = src.getHeight();
        if (w <= MAX_DIM && h <= MAX_DIM) return src;
        double scale = Math.min((double) MAX_DIM / w, (double) MAX_DIM / h);
        int nw = Math.max(1, (int) Math.round(w * scale));
        int nh = Math.max(1, (int) Math.round(h * scale));
        BufferedImage dst = new BufferedImage(nw, nh, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g2 = dst.createGraphics();
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g2.drawImage(src, 0, 0, nw, nh, null);
        g2.dispose();
        return dst;
    }

    private static NativeImage toNativeImage(BufferedImage img) {
        int w = img.getWidth();
        int h = img.getHeight();
        NativeImage out = new NativeImage(w, h, false);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                out.setPixel(x, y, img.getRGB(x, y));
            }
        }
        return out;
    }
}
