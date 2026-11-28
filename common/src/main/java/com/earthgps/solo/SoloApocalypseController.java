package com.earthgps.solo;

import com.earthgps.config.GeoZone;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * Spawns and cleans up tagged apocalypse zombies and ash particles during ZOMBIE_APOCALYPSE rounds.
 */
final class SoloApocalypseController {
    static final String APOC_MOB_TAG = "earthgps_apoc_mob";
    private static final int SPAWN_INTERVAL_TICKS = 80;
    private static final int MAX_ZOMBIES_PER_PLAYER = 6;
    private static final int MAX_ZOMBIES_TOTAL = 16;
    private static final int MIN_RADIUS = 11;
    private static final int MAX_RADIUS = 23;

    private final Random rng = new Random();
    private int tickCounter = 0;

    void reset() {
        tickCounter = 0;
    }

    static boolean isApocalypseMob(Entity entity) {
        return entity instanceof Mob && entity.entityTags().contains(APOC_MOB_TAG);
    }

    static void clearApocMobs(ServerLevel level) {
        if (level == null) return;
        List<Entity> toRemove = new ArrayList<>();
        for (Entity entity : level.getAllEntities()) {
            if (entity.entityTags().contains(APOC_MOB_TAG)) {
                toRemove.add(entity);
            }
        }
        for (Entity entity : toRemove) {
            entity.discard();
        }
    }

    void tick(MinecraftServer server, boolean active, GeoZone arena,
              Map<UUID, PlayerMatchState> participants, List<ServerPlayer> online) {
        if (!active || server == null || arena == null || online == null || online.isEmpty()) {
            return;
        }
        ServerLevel level = server.overworld();
        tickCounter++;

        if (tickCounter % 5 == 0) {
            spawnAshParticles(level, participants, online);
        }
        if (tickCounter % SPAWN_INTERVAL_TICKS != 0) {
            return;
        }

        List<ServerPlayer> targets = new ArrayList<>(online.size());
        for (ServerPlayer p : online) {
            PlayerMatchState ps = participants.get(p.getUUID());
            if (ps != null && !ps.confirmed && !ps.inspecting) {
                targets.add(p);
            }
        }
        if (targets.isEmpty()) return;

        int existing = 0;
        for (Entity entity : level.getAllEntities()) {
            if (entity.entityTags().contains(APOC_MOB_TAG) && entity.isAlive()) {
                existing++;
            }
        }
        int cap = Math.min(MAX_ZOMBIES_TOTAL, targets.size() * MAX_ZOMBIES_PER_PLAYER);
        if (existing >= cap) return;

        boolean bright = level.isBrightOutside();
        for (ServerPlayer target : targets) {
            if (existing >= cap) break;
            PlayerMatchState ps = participants.get(target.getUUID());
            if (ps == null) continue;
            if (trySpawnNear(level, arena, ps, target, bright)) {
                existing++;
            }
        }
    }

    private void spawnAshParticles(ServerLevel level, Map<UUID, PlayerMatchState> participants, List<ServerPlayer> online) {
        for (ServerPlayer p : online) {
            PlayerMatchState ps = participants.get(p.getUUID());
            if (ps == null || ps.confirmed || ps.inspecting) continue;
            level.sendParticles(p, ParticleTypes.WHITE_ASH, false, false,
                    p.getX(), p.getY() + 2.0, p.getZ(), 7, 7.0, 3.0, 7.0, 0.01);
        }
    }

    private boolean trySpawnNear(ServerLevel level, GeoZone arena, PlayerMatchState ps,
                                 ServerPlayer target, boolean bright) {
        for (int attempt = 0; attempt < 8; attempt++) {
            double angle = rng.nextDouble() * Math.PI * 2.0;
            double dist = MIN_RADIUS + rng.nextDouble() * (MAX_RADIUS - MIN_RADIUS);
            int x = (int) Math.floor(target.getX() + Math.cos(angle) * dist);
            int z = (int) Math.floor(target.getZ() + Math.sin(angle) * dist);
            if (!arena.isInsideWorldBlocks(x, z) || !ps.isWithinPlayBounds(x + 0.5, z + 0.5)) {
                continue;
            }
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            if (y <= level.getMinY() + 1 || y >= level.getMaxY() - 2) continue;

            BlockPos feet = new BlockPos(x, y, z);
            BlockPos below = feet.below();
            BlockPos head = feet.above();
            BlockState belowState = level.getBlockState(below);
            if (belowState.isAir() || !belowState.getFluidState().isEmpty()) continue;
            if (!level.getBlockState(feet).getCollisionShape(level, feet).isEmpty()) continue;
            if (!level.getBlockState(head).getCollisionShape(level, head).isEmpty()) continue;

            Zombie zombie = new Zombie(level);
            zombie.addTag(APOC_MOB_TAG);
            zombie.setPos(x + 0.5, y, z + 0.5);
            zombie.setBaby(false);
            zombie.setCanBreakDoors(false);
            zombie.setPersistenceRequired();
            if (bright) {
                zombie.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.LEATHER_HELMET));
                zombie.setDropChance(EquipmentSlot.HEAD, 0.0f);
            }
            zombie.setTarget(target);
            return level.addFreshEntity(zombie);
        }
        return false;
    }
}
