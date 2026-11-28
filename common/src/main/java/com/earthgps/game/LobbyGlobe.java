package com.earthgps.game;

import com.mojang.math.Transformation;
import com.mojang.serialization.Codec;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.chat.Style;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Brightness;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.phys.AABB;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Manages the living 3D Voxel Earth centerpiece and localized floating hologram in the MatchLobby.
 * Lazily spawns once chunk entity sections are loaded and sweeps any orphaned disk-reloaded copies.
 */
public final class LobbyGlobe {
    public enum Mode { GAME, EXPLORE, UNDECIDED }

    public static final double CENTER_X = 0.5;
    public static final double CENTER_Y = LobbyStructure.FLOOR + 4.15;
    public static final double CENTER_Z = 0.5;

    private static final String ENTITY_TAG = "earthgps_lobby_entity";
    private static final float AXIAL_TILT_RAD = (float) Math.toRadians(23.4);
    private static final int ROTATE_INTERVAL_TICKS = 4;
    private static final float RADIANS_PER_STEP = 0.095f;
    private static final AABB LOBBY_BOX = new AABB(-20, LobbyStructure.FLOOR - 12, -20, 20, LobbyStructure.FLOOR + 18, 20);

    private record GlobePart(Block block, float cx, float cy, float cz, float sx, float sy, float sz) {}

    private static final List<GlobePart> PARTS = List.of(
            // Deep ocean core + translucent atmosphere halo
            new GlobePart(Blocks.CONCRETE.blue(), 0.0f, 0.0f, 0.0f, 1.02f, 1.02f, 1.02f),
            new GlobePart(Blocks.STAINED_GLASS.lightBlue(), 0.0f, 0.0f, 0.0f, 1.13f, 1.13f, 1.13f),

            // Polar ice caps
            new GlobePart(Blocks.SNOW_BLOCK, 0.0f, 0.49f, 0.0f, 0.78f, 0.11f, 0.78f),
            new GlobePart(Blocks.SNOW_BLOCK, 0.0f, -0.49f, 0.0f, 0.74f, 0.10f, 0.74f),

            // Americas (+Z hemisphere)
            new GlobePart(Blocks.DYED_TERRACOTTA.green(), -0.14f, 0.19f, 0.52f, 0.40f, 0.28f, 0.07f),
            new GlobePart(Blocks.DYED_TERRACOTTA.lime(), 0.09f, -0.17f, 0.52f, 0.26f, 0.36f, 0.07f),
            new GlobePart(Blocks.SNOW_BLOCK, 0.18f, 0.36f, 0.51f, 0.18f, 0.14f, 0.06f),

            // Europe & Africa (+X hemisphere)
            new GlobePart(Blocks.DYED_TERRACOTTA.lime(), 0.52f, 0.24f, -0.05f, 0.07f, 0.22f, 0.38f),
            new GlobePart(Blocks.SAND, 0.52f, 0.04f, 0.06f, 0.07f, 0.18f, 0.34f),
            new GlobePart(Blocks.DYED_TERRACOTTA.green(), 0.52f, -0.17f, 0.10f, 0.07f, 0.28f, 0.24f),

            // Eurasia & Australia (-Z hemisphere)
            new GlobePart(Blocks.DYED_TERRACOTTA.green(), -0.05f, 0.18f, -0.52f, 0.62f, 0.30f, 0.07f),
            new GlobePart(Blocks.TERRACOTTA, -0.22f, -0.22f, -0.52f, 0.28f, 0.20f, 0.07f),

            // East Asia & Pacific archipelago (-X hemisphere)
            new GlobePart(Blocks.DYED_TERRACOTTA.lime(), -0.52f, 0.16f, -0.14f, 0.07f, 0.28f, 0.34f),
            new GlobePart(Blocks.DYED_TERRACOTTA.green(), -0.52f, -0.10f, 0.16f, 0.07f, 0.16f, 0.22f)
    );

    private static final List<Display.BlockDisplay> activeParts = new ArrayList<>();
    private static final Set<UUID> activeIds = new HashSet<>();
    private static Mode activeMode = Mode.GAME;
    private static int tickCounter;
    private static float spinAngle;

    private LobbyGlobe() {}

    public static boolean hasActiveEntities() {
        return !activeParts.isEmpty();
    }

    static void resetForPrepare(ServerLevel level) {
        clear(level);
        activeMode = Mode.GAME;
        tickCounter = 0;
        spinAngle = 0.0f;
    }

    public static void clear(ServerLevel level) {
        activeParts.clear();
        activeIds.clear();
        if (level != null) {
            clearExisting(level, null);
        }
    }

    private static void rebuild(ServerLevel level, Mode mode) {
        clearExisting(level, null);
        activeParts.clear();
        activeIds.clear();
        activeMode = mode;
        tickCounter = 0;
        spinAngle = 0.0f;

        for (GlobePart part : PARTS) {
            Display.BlockDisplay display = new Display.BlockDisplay(EntityTypes.BLOCK_DISPLAY, level);
            applyBlockPart(level, display, part, 0.0f, 0.0f);
            level.addFreshEntity(display);
            activeParts.add(display);
            activeIds.add(display.getUUID());
        }

        String hintKey = switch (mode) {
            case GAME -> "earthgps.lobby.holo_hint";
            case EXPLORE -> "earthgps.lobby.explore_holo_hint";
            case UNDECIDED -> "earthgps.lobby.choose_holo_hint";
        };
        // Main centerpiece hologram above the globe with clean left/right breathing space
        Component title = Component.literal(" \u2726 ")
                .withStyle(Style.EMPTY.withColor(0xB6A6F5))
                .append(Component.literal("EarthGPS ").withStyle(Style.EMPTY.withColor(0xF8FAFC).withBold(true)))
                .append(Component.literal("\n "))
                .append(Component.translatable(hintKey)
                        .withStyle(Style.EMPTY.withColor(0xCBD5E1)))
                .append(Component.literal(" "));
        Display.TextDisplay label = spawnLabel(level, CENTER_X, CENTER_Y + 1.48, CENTER_Z, title, 0xAA11141B, 0.84f, 240);
        activeIds.add(label.getUUID());
    }

    public static void tick(ServerLevel level) {
        tick(level, Mode.GAME);
    }

    public static void tick(ServerLevel level, Mode mode) {
        if (level == null || mode == null) return;
        boolean valid = switch (mode) {
            case GAME -> MatchLobby.contains(level);
            case EXPLORE -> MatchLobby.isExploreWorld(level);
            case UNDECIDED -> MatchLobby.isUndecided(level);
        };
        if (!valid) return;
        if (!hasNearbyPlayer(level)) return;

        // Defer spawn until chunk entities are loaded, and guarantee no stale copies remain
        if (activeParts.isEmpty() || activeParts.getFirst().isRemoved() || activeMode != mode) {
            rebuild(level, mode);
            return;
        }

        tickCounter++;
        // Periodically sweep any orphaned Display entities loaded from disk after rejoin
        if (tickCounter % 20 == 1) {
            clearExisting(level, activeIds);
        }

        if (tickCounter % ROTATE_INTERVAL_TICKS == 0) {
            spinAngle = (spinAngle + RADIANS_PER_STEP) % (float) (Math.PI * 2.0);
            float bob = (float) Math.sin(spinAngle * 2.0) * 0.075f;
            for (int i = 0; i < activeParts.size() && i < PARTS.size(); i++) {
                Display.BlockDisplay display = activeParts.get(i);
                if (display.isRemoved()) continue;
                applyBlockPart(level, display, PARTS.get(i), spinAngle, bob);
            }
        }

        // Delicate ambient equatorial orbit particle spark
        if (tickCounter % 10 == 0) {
            double orbitAngle = spinAngle * 2.2;
            double radius = 1.24;
            double lx = Math.cos(orbitAngle) * radius;
            double lz = Math.sin(orbitAngle) * radius;
            double cosT = Math.cos(AXIAL_TILT_RAD);
            double sinT = Math.sin(AXIAL_TILT_RAD);
            double rx = lx * cosT;
            double ry = lx * sinT;
            level.sendParticles(ParticleTypes.END_ROD,
                    CENTER_X + rx, CENTER_Y + ry, CENTER_Z + lz,
                    1, 0.0, 0.0, 0.0, 0.0);
        }
    }

    private static void applyBlockPart(ServerLevel level, Display.BlockDisplay display,
                                       GlobePart part, float angleRad, float bobY) {
        CompoundTag tag = new CompoundTag();
        encode(tag, "block_state", BlockState.CODEC, part.block.defaultBlockState());
        encode(tag, "transformation", Transformation.EXTENDED_CODEC, buildTransform(part, angleRad, bobY));
        tag.putInt("interpolation_duration", ROTATE_INTERVAL_TICKS + 1);
        tag.putInt("start_interpolation", 0);
        tag.putFloat("view_range", 1.6f);
        tag.putFloat("shadow_radius", 0.0f);
        tag.putFloat("shadow_strength", 0.0f);
        display.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), tag));
        display.setPos(CENTER_X, CENTER_Y, CENTER_Z);
        display.addTag(ENTITY_TAG);
    }

    private static boolean hasNearbyPlayer(ServerLevel level) {
        for (ServerPlayer player : level.players()) {
            double dx = player.getX() - CENTER_X;
            double dz = player.getZ() - CENTER_Z;
            if (dx * dx + dz * dz <= 48.0 * 48.0) return true;
        }
        return false;
    }

    private static Transformation buildTransform(GlobePart part, float angleRad, float bobY) {
        Quaternionf rot = new Quaternionf()
                .rotateZ(AXIAL_TILT_RAD)
                .rotateY(angleRad);
        Vector3f localCorner = new Vector3f(
                part.cx - part.sx * 0.5f,
                part.cy - part.sy * 0.5f,
                part.cz - part.sz * 0.5f
        );
        rot.transform(localCorner);
        localCorner.y += bobY;
        return new Transformation(localCorner, rot, new Vector3f(part.sx, part.sy, part.sz), null);
    }

    private static Display.TextDisplay spawnLabel(ServerLevel level, double x, double y, double z,
                                                  Component text, int bgColor, float scale, int lineWidth) {
        Display.TextDisplay label = new Display.TextDisplay(EntityTypes.TEXT_DISPLAY, level);
        CompoundTag tag = new CompoundTag();
        encode(tag, "text", ComponentSerialization.CODEC, text);
        encode(tag, "billboard", Display.BillboardConstraints.CODEC, Display.BillboardConstraints.VERTICAL);
        encode(tag, "brightness", Brightness.CODEC, Brightness.FULL_BRIGHT);
        encode(tag, "transformation", Transformation.EXTENDED_CODEC,
                new Transformation(new Vector3f(0.0f, 0.0f, 0.0f), null, new Vector3f(scale, scale, scale), null));
        tag.putInt("background", bgColor);
        tag.putInt("line_width", lineWidth);
        tag.putBoolean("shadow", true);
        tag.putFloat("view_range", 1.4f);
        label.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), tag));
        label.setPos(x, y, z);
        label.addTag(ENTITY_TAG);
        level.addFreshEntity(label);
        return label;
    }

    private static <T> void encode(CompoundTag tag, String key, Codec<T> codec, T value) {
        codec.encodeStart(NbtOps.INSTANCE, value).result().ifPresent(nbt -> tag.put(key, nbt));
    }

    private static void clearExisting(ServerLevel level, Set<UUID> keepIds) {
        List<Entity> existing = level.getEntities((Entity) null, LOBBY_BOX, e ->
                e instanceof Display
                        && e.entityTags().contains(ENTITY_TAG)
                        && (keepIds == null || !keepIds.contains(e.getUUID())));
        existing.forEach(Entity::discard);
    }
}
