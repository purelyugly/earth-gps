package com.earthgps.client.ui;

import com.earthgps.arnis.AreaPreviewModel;
import com.earthgps.arnis.WorldTileGrid;
import com.earthgps.client.ClientGenerationState;
import com.earthgps.i18n.LangBundle;
import com.earthgps.net.GenerationHudPayload;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

public final class AreaMapRenderer {
    private static final int RESOLUTION = 160;
    private static final int MAX_CACHED_TEXTURES = 12;
    private static final LangBundle BUNDLE = new LangBundle();
    private static final AtomicInteger SEQ = new AtomicInteger(1);

    private final Map<Long, Identifier> textures = new LinkedHashMap<>(16, 0.75f, true);
    private AreaPreviewModel cachedModel;
    private int cachedAccent;
    private int cachedTone;

    public void render(
            GuiGraphicsExtractor g,
            AreaPreviewModel model,
            int areaSpan,
            int viewSpan,
            int x,
            int y,
            int size,
            int mouseX,
            int mouseY,
            boolean suppressHover,
            String lang
    ) {
        if (model == null) return;
        if (!model.equals(cachedModel) || cachedAccent != (UiTheme.accent() & 0xFFFFFF) || cachedTone != (UiTheme.textPrimary() & 0xFFFFFF)) {
            dispose();
            cachedModel = model;
            cachedAccent = UiTheme.accent() & 0xFFFFFF;
            cachedTone = UiTheme.textPrimary() & 0xFFFFFF;
        }

        Minecraft mc = Minecraft.getInstance();
        int accent = model.regenerate() ? UiTheme.danger() : UiTheme.accent();
        long key = ((long) areaSpan << 32) | (viewSpan & 0xFFFFFFFFL);
        Identifier texture = textures.get(key);
        if (texture == null) {
            texture = buildTexture(model, areaSpan, viewSpan);
            textures.put(key, texture);
            trimCache(mc);
        }
        g.blit(RenderPipelines.GUI_TEXTURED, texture, x, y, 0.0f, 0.0f, size, size,
                RESOLUTION, RESOLUTION, RESOLUTION, RESOLUTION,
                UiAnim.scaleAlpha(0xFFFFFFFF, UiTheme.renderOpacity()));

        WorldTileGrid.TileRect view = model.view(areaSpan, viewSpan);
        WorldTileGrid.TileRect area = model.area(areaSpan);

        g.enableScissor(x + 1, y + 1, x + size - 1, y + size - 1);

        int baseX = model.offsetX() + model.gridOriginX();
        int baseZ = model.offsetZ() + model.gridOriginZ();
        for (int gx = baseX + Math.floorDiv(view.minX() - baseX, model.tileSize()) * model.tileSize();
             gx <= view.maxX(); gx += model.tileSize()) {
            int px = x + pixel(gx, view.minX(), view.width(), size);
            if (px > x && px < x + size) {
                g.verticalLine(px, y, y + size - 1, UiTheme.withAlpha(UiTheme.textMuted(), 0x36));
            }
        }
        for (int gz = baseZ + Math.floorDiv(view.minZ() - baseZ, model.tileSize()) * model.tileSize();
             gz <= view.maxZ(); gz += model.tileSize()) {
            int pz = y + pixel(gz, view.minZ(), view.depth(), size);
            if (pz > y && pz < y + size) {
                g.horizontalLine(x, x + size - 1, pz, UiTheme.withAlpha(UiTheme.textMuted(), 0x36));
            }
        }

        int[] hoverWorld = suppressHover ? null : worldBlockAt(model, areaSpan, viewSpan, x, y, size, mouseX, mouseY);
        if (hoverWorld != null) {
            WorldTileGrid.TileRect hoveredTile = WorldTileGrid.tileContaining(
                    hoverWorld[0] - model.offsetX(), hoverWorld[1] - model.offsetZ(),
                    model.tileSize(), model.gridOriginX(), model.gridOriginZ())
                    .offsetBy(model.offsetX(), model.offsetZ());
            int hx1 = Math.clamp(x + pixel(hoveredTile.minX(), view.minX(), view.width(), size), x, x + size);
            int hz1 = Math.clamp(y + pixel(hoveredTile.minZ(), view.minZ(), view.depth(), size), y, y + size);
            int hx2 = Math.clamp(x + pixel(hoveredTile.maxX() + 1, view.minX(), view.width(), size), x, x + size);
            int hz2 = Math.clamp(y + pixel(hoveredTile.maxZ() + 1, view.minZ(), view.depth(), size), y, y + size);
            if (hx2 > hx1 && hz2 > hz1) {
                g.fill(hx1, hz1, hx2, hz2, UiTheme.withAlpha(UiTheme.textPrimary(), 0x26));
                g.outline(hx1, hz1, hx2 - hx1, hz2 - hz1, UiTheme.withAlpha(UiTheme.textPrimary(), 0xAA));
            }
        }

        for (GenerationHudPayload.JobEntry job : ClientGenerationState.activeJobs()) {
            if (!job.hasBounds()) continue;
            int gx1 = Math.clamp(x + pixel(job.minX(), view.minX(), view.width(), size), x, x + size);
            int gz1 = Math.clamp(y + pixel(job.minZ(), view.minZ(), view.depth(), size), y, y + size);
            int gx2 = Math.clamp(x + pixel(job.maxX() + 1, view.minX(), view.width(), size), x, x + size);
            int gz2 = Math.clamp(y + pixel(job.maxZ() + 1, view.minZ(), view.depth(), size), y, y + size);
            int gw = gx2 - gx1;
            int gh = gz2 - gz1;
            if (gw <= 1 || gh <= 1) continue;

            int genCol = UiTheme.warning();
            g.fill(gx1, gz1, gx2, gz2, UiTheme.withAlpha(genCol, 0x26));
            if (job.percent() >= 0) {
                int fillH = Math.clamp((int) Math.round(gh * (job.percent() / 100.0)), 0, gh);
                if (fillH > 0) {
                    int fy = gz2 - fillH;
                    g.fill(gx1, fy, gx2, gz2, UiTheme.withAlpha(genCol, 0x56));
                    g.horizontalLine(gx1, gx2 - 1, fy, genCol);
                }
            } else {
                double pulse = 0.5 - 0.5 * Math.cos((System.nanoTime() * 1.0e-9) * Math.PI * 1.5);
                int a = 0x22 + (int) Math.round(0x28 * pulse);
                g.fill(gx1, gz1, gx2, gz2, UiTheme.withAlpha(genCol, a));
            }
            g.outline(gx1, gz1, gw, gh, genCol);
            if (gw >= 24 && gh >= 14) {
                String lbl = job.percent() >= 0 ? (job.percent() + "%") : "…";
                int lw = mc.font.width(lbl);
                int bx = gx1 + (gw - lw - 6) / 2;
                int by = gz1 + (gh - 12) / 2;
                UiDraw.cutPanel(g, bx, by, lw + 6, 12, UiTheme.withAlpha(UiTheme.bgWindow(), 0xD8), genCol);
                g.text(mc.font, lbl, bx + 3, by + 2, UiTheme.textPrimary(), false);
            }
        }

        int ax = x + pixel(area.minX(), view.minX(), view.width(), size);
        int az = y + pixel(area.minZ(), view.minZ(), view.depth(), size);
        int aw = Math.max(2, pixel(area.maxX() + 1, view.minX(), view.width(), size) - (ax - x));
        int ah = Math.max(2, pixel(area.maxZ() + 1, view.minZ(), view.depth(), size) - (az - y));
        g.outline(ax, az, aw, ah, accent);

        if (mc.player != null) {
            int px = x + pixel((int) Math.floor(mc.player.getX()), view.minX(), view.width(), size);
            int pz = y + pixel((int) Math.floor(mc.player.getZ()), view.minZ(), view.depth(), size);
            if (px >= x + 4 && px < x + size - 4 && pz >= y + 4 && pz < y + size - 4) {
                g.fill(px - 2, pz - 2, px + 3, pz + 3, UiAnim.scaleAlpha(0xFF101215, UiTheme.renderOpacity()));
                g.fill(px - 1, pz - 1, px + 2, pz + 2, UiTheme.textPrimary());
            }
        }

        g.disableScissor();

        g.outline(x, y, size, size, UiTheme.borderOuter());

        String northLabel = BUNDLE.format(lang, "earthgps.preview.north");
        int nw = mc.font.width(northLabel);
        UiDraw.cutPanel(g, x + size - nw - 10, y + 4, nw + 6, 13, UiTheme.bgInput(), UiTheme.borderSubtle());
        g.text(mc.font, Component.literal(northLabel), x + size - nw - 7, y + 7, UiTheme.textPrimary(), false);

        int scale = Integer.highestOneBit(Math.max(1, view.width() / 4));
        int scaleWidth = Math.max(12, scale * size / view.width());
        String scaleLabel = BUNDLE.format(lang, "earthgps.preview.scale", scale);
        int sw = Math.max(scaleWidth, mc.font.width(scaleLabel));
        UiDraw.cutPanel(g, x + 4, y + size - 22, sw + 8, 18, UiTheme.bgInput(), UiTheme.borderSubtle());
        g.text(mc.font, Component.literal(scaleLabel), x + 8, y + size - 19, UiTheme.textPrimary(), false);
        g.horizontalLine(x + 8, x + 8 + scaleWidth, y + size - 7, UiTheme.textPrimary());
        g.verticalLine(x + 8, y + size - 9, y + size - 6, UiTheme.textPrimary());
        g.verticalLine(x + 8 + scaleWidth, y + size - 9, y + size - 6, UiTheme.textPrimary());
    }

    public int[] worldBlockAt(
            AreaPreviewModel model,
            int areaSpan,
            int viewSpan,
            int mapX,
            int mapY,
            int mapSize,
            double mouseX,
            double mouseY
    ) {
        if (model == null || mouseX < mapX || mouseX >= mapX + mapSize || mouseY < mapY || mouseY >= mapY + mapSize) {
            return null;
        }
        WorldTileGrid.TileRect view = model.view(areaSpan, viewSpan);
        int wx = view.minX() + (int) Math.floor(((mouseX - mapX) / mapSize) * view.width());
        int wz = view.minZ() + (int) Math.floor(((mouseY - mapY) / mapSize) * view.depth());
        return new int[]{wx, wz};
    }

    public void dispose() {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.getTextureManager() != null) {
            textures.values().forEach(id -> mc.getTextureManager().release(id));
        }
        textures.clear();
        cachedModel = null;
    }

    private void trimCache(Minecraft mc) {
        while (textures.size() > MAX_CACHED_TEXTURES) {
            Iterator<Map.Entry<Long, Identifier>> it = textures.entrySet().iterator();
            if (!it.hasNext()) break;
            Identifier oldest = it.next().getValue();
            it.remove();
            if (mc != null && mc.getTextureManager() != null) {
                mc.getTextureManager().release(oldest);
            }
        }
    }

    private static Identifier buildTexture(AreaPreviewModel model, int areaSpan, int viewSpan) {
        Minecraft mc = Minecraft.getInstance();
        WorldTileGrid.TileRect view = model.view(areaSpan, viewSpan);
        WorldTileGrid.TileRect area = model.area(areaSpan);
        int tint = (model.regenerate() ? UiTheme.danger() : UiTheme.accent()) & 0x00FFFFFF;

        boolean[] existing = new boolean[RESOLUTION * RESOLUTION];
        for (var bounds : model.existing()) {
            int minX = Math.clamp(pixel(bounds.minX(), view.minX(), view.width(), RESOLUTION), 0, RESOLUTION);
            int maxX = Math.clamp((int) Math.ceil((bounds.maxX() + 1.0 - view.minX()) * RESOLUTION / view.width()), 0, RESOLUTION);
            int minZ = Math.clamp(pixel(bounds.minZ(), view.minZ(), view.depth(), RESOLUTION), 0, RESOLUTION);
            int maxZ = Math.clamp((int) Math.ceil((bounds.maxZ() + 1.0 - view.minZ()) * RESOLUTION / view.depth()), 0, RESOLUTION);
            for (int z = minZ; z < maxZ; z++) {
                for (int x = minX; x < maxX; x++) {
                    existing[z * RESOLUTION + x] = true;
                }
            }
        }

        NativeImage image = new NativeImage(RESOLUTION, RESOLUTION, false);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int z = 0; z < RESOLUTION; z++) {
            for (int x = 0; x < RESOLUTION; x++) {
                int rgb = existing[z * RESOLUTION + x] ? 0x5C7353
                        : UiColors.mix(UiTheme.bgWindow(), UiTheme.textPrimary(), (x / 8 + z / 8) % 2 == 0 ? 0.04f : 0.07f);
                int wx = view.minX() + (int) ((x + 0.5) * view.width() / RESOLUTION);
                int wz = view.minZ() + (int) ((z + 0.5) * view.depth() / RESOLUTION);
                if (mc.level != null && existing[z * RESOLUTION + x]) {
                    var chunk = mc.level.getChunkSource().getChunk(Math.floorDiv(wx, 16), Math.floorDiv(wz, 16), ChunkStatus.FULL, false);
                    if (chunk != null && !chunk.isEmpty()) {
                        int surface = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, wx & 15, wz & 15);
                        if (surface >= mc.level.getMinY()) {
                            pos.set(wx, surface, wz);
                            int mapColor = chunk.getBlockState(pos).getMapColor(mc.level, pos).col;
                            if (mapColor != 0) rgb = mapColor;
                        }
                    }
                }
                if (area.contains(wx, wz) && (model.regenerate() || !existing[z * RESOLUTION + x])) {
                    rgb = blend(rgb, tint);
                }
                image.setPixel(x, z, 0xFF000000 | (rgb & 0x00FFFFFF));
            }
        }
        Identifier id = Identifier.fromNamespaceAndPath("earthgps", "dynamic/area_map_" + SEQ.getAndIncrement());
        mc.getTextureManager().register(id, new DynamicTexture(id::toString, image));
        return id;
    }

    private static int pixel(int coordinate, int min, int width, int size) {
        return (int) Math.floor(((double) coordinate - min) * size / width);
    }

    private static int blend(int base, int tint) {
        int r = (((base >> 16) & 255) * 2 + ((tint >> 16) & 255)) / 3;
        int g = (((base >> 8) & 255) * 2 + ((tint >> 8) & 255)) / 3;
        int b = ((base & 255) * 2 + (tint & 255)) / 3;
        return (r << 16) | (g << 8) | b;
    }
}
