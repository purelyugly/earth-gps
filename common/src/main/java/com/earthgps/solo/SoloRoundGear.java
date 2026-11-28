package com.earthgps.solo;

import com.earthgps.net.SoloRoundPayloads.MovementRule;
import com.earthgps.util.ServerMc;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Prediction;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.component.LodestoneTracker;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.Team;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Equipment loadout, inventory save/restore, pearl accounting, movement lock, and hidden-opponent scoreboard team.
 */
final class SoloRoundGear {
    private record SavedInventory(List<ItemStack> slots, int selectedSlot) {}

    private static final Map<UUID, SavedInventory> SAVED_INVENTORIES = new ConcurrentHashMap<>();
    static final String RETURN_COMPASS_TAG = "earthgps_return_compass";
    private static final String HIDDEN_TEAM_NAME = "earthgps_hidden";
    private static final Identifier NO_WALK_MODIFIER =
            Identifier.fromNamespaceAndPath("earthgps", "solo_no_walk");
    private static final Identifier LOW_GRAV_MODIFIER =
            Identifier.fromNamespaceAndPath("earthgps", "solo_low_gravity");
    private static final Identifier LOW_JUMP_MODIFIER =
            Identifier.fromNamespaceAndPath("earthgps", "solo_low_gravity_jump");
    private static final Identifier LOW_FALL_MODIFIER =
            Identifier.fromNamespaceAndPath("earthgps", "solo_low_gravity_fall");
    private static final Identifier HIDE_WAYPOINT_MODIFIER =
            Identifier.fromNamespaceAndPath("earthgps", "solo_hide_waypoint");

    private SoloRoundGear() {}

    static void equipForRound(ServerPlayer player, BlockPos spawn, MovementRule rule, int pearls, boolean nightLantern) {
        equipForRound(player, spawn, rule, pearls, nightLantern, false);
    }

    static void equipForRound(ServerPlayer player, BlockPos spawn, MovementRule rule, int pearls,
                              boolean nightLantern, boolean apocalypse) {
        var inventory = player.getInventory();
        SAVED_INVENTORIES.computeIfAbsent(player.getUUID(), id -> {
            List<ItemStack> copy = new ArrayList<>(inventory.getContainerSize());
            for (int i = 0; i < inventory.getContainerSize(); i++) {
                copy.add(inventory.getItem(i).copy());
            }
            return new SavedInventory(copy, inventory.getSelectedSlot());
        });

        inventory.clearContent();
        boolean movementLocked = rule == MovementRule.PEARLS_ONLY || rule == MovementRule.NO_MOVE;
        if (movementLocked) {
            if (apocalypse) {
                inventory.setItem(0, new ItemStack(Items.IRON_SWORD));
                inventory.setItem(2, new ItemStack(Items.COOKED_BEEF, 3));
            }
            if (rule == MovementRule.PEARLS_ONLY && pearls > 0) {
                givePearls(inventory, pearls, 4, 5);
            }
            inventory.setItem(7, new ItemStack(Items.SPYGLASS));
            inventory.setItem(8, createNorthReturnCompass(spawn));
            inventory.setSelectedSlot(apocalypse ? 0 : (rule == MovementRule.PEARLS_ONLY ? 4 : 7));
            player.setGameMode(GameType.ADVENTURE);
        } else {
            inventory.setItem(0, new ItemStack(Items.DIAMOND_PICKAXE));
            if (apocalypse) {
                inventory.setItem(1, new ItemStack(Items.IRON_SWORD));
                inventory.setItem(2, new ItemStack(Items.COOKED_BEEF, 3));
            } else {
                inventory.setItem(1, new ItemStack(Items.COBBLESTONE, 64));
            }
            givePearls(inventory, pearls, 4, 5);
            inventory.setItem(7, new ItemStack(Items.SPYGLASS));
            inventory.setItem(8, createNorthReturnCompass(spawn));
            inventory.setSelectedSlot(apocalypse ? 1 : 0);
            player.setGameMode(GameType.SURVIVAL);
        }
        if (apocalypse) {
            player.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
            player.setItemSlot(EquipmentSlot.FEET, new ItemStack(Items.IRON_BOOTS));
        }
        player.setHealth(player.getMaxHealth());
        player.clearFire();
        player.removeAllEffects();
        player.getFoodData().setFoodLevel(apocalypse ? 16 : 20);
        player.getFoodData().setSaturation(apocalypse ? 0.0f : 5.0f);

        setMovementLocked(player, movementLocked);
        if (nightLantern) {
            player.setItemSlot(EquipmentSlot.OFFHAND, createNightLantern());
        }
    }

    static void restoreInventory(ServerPlayer player) {
        player.setHealth(player.getMaxHealth());
        player.clearFire();
        player.removeAllEffects();
        player.getFoodData().setFoodLevel(20);
        player.getFoodData().setSaturation(5.0f);
        SavedInventory saved = SAVED_INVENTORIES.remove(player.getUUID());
        if (saved == null) return;
        player.closeContainer();
        player.inventoryMenu.setCarried(ItemStack.EMPTY);
        var inv = player.getInventory();
        inv.clearContent();
        int count = Math.min(inv.getContainerSize(), saved.slots().size());
        for (int i = 0; i < count; i++) {
            inv.setItem(i, saved.slots().get(i).copy());
        }
        inv.setSelectedSlot(saved.selectedSlot());
        player.inventoryMenu.broadcastChanges();
    }

    static void setLowGravity(ServerPlayer player, boolean active, boolean pearlsOnly) {
        if (player == null) return;
        var grav = player.getAttribute(Attributes.GRAVITY);
        if (grav != null) {
            grav.removeModifier(LOW_GRAV_MODIFIER);
            if (active) {
                grav.addTransientModifier(new AttributeModifier(LOW_GRAV_MODIFIER, -0.62, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
            }
        }
        var fall = player.getAttribute(Attributes.SAFE_FALL_DISTANCE);
        if (fall != null) {
            fall.removeModifier(LOW_FALL_MODIFIER);
            if (active) {
                fall.addTransientModifier(new AttributeModifier(LOW_FALL_MODIFIER, 10.0, AttributeModifier.Operation.ADD_VALUE));
            }
        }
        var jump = player.getAttribute(Attributes.JUMP_STRENGTH);
        if (jump != null) {
            jump.removeModifier(LOW_JUMP_MODIFIER);
            if (active && !pearlsOnly) {
                jump.addTransientModifier(new AttributeModifier(LOW_JUMP_MODIFIER, 0.45, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
            }
        }
    }

    static void setMovementLocked(ServerPlayer player, boolean locked) {
        var speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null) speed.removeModifier(NO_WALK_MODIFIER);
        var jump = player.getAttribute(Attributes.JUMP_STRENGTH);
        if (jump == null) return;
        if (locked) {
            AttributeModifier mod = new AttributeModifier(NO_WALK_MODIFIER, -1.0, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
            jump.removeModifier(NO_WALK_MODIFIER);
            jump.addTransientModifier(mod);
        } else {
            jump.removeModifier(NO_WALK_MODIFIER);
        }
    }

    static void setHiddenCollision(ServerPlayer player, boolean hidden) {
        MinecraftServer server = ServerMc.serverOf(player);
        if (player == null || server == null) return;
        Scoreboard sb = server.getScoreboard();
        PlayerTeam team = sb.getPlayerTeam(HIDDEN_TEAM_NAME);
        String entry = player.getScoreboardName();
        if (hidden) {
            if (team == null) {
                team = sb.addPlayerTeam(HIDDEN_TEAM_NAME);
                team.setCollisionRule(Team.CollisionRule.NEVER);
                team.setNameTagVisibility(Team.Visibility.NEVER);
            }
            sb.addPlayerToTeam(entry, team);
        } else if (team != null && sb.getPlayersTeam(entry) == team) {
            sb.removePlayerFromTeam(entry, team);
        }
    }

    static void setWaypointHidden(ServerPlayer player, boolean hidden) {
        if (player == null) return;
        var transmit = player.getAttribute(Attributes.WAYPOINT_TRANSMIT_RANGE);
        if (transmit != null) {
            transmit.removeModifier(HIDE_WAYPOINT_MODIFIER);
            if (hidden) {
                transmit.addTransientModifier(new AttributeModifier(
                        HIDE_WAYPOINT_MODIFIER, -1.0, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
            }
        }
    }

    static void clearHiddenTeam(MinecraftServer server) {
        if (server == null) return;
        Scoreboard sb = server.getScoreboard();
        PlayerTeam team = sb.getPlayerTeam(HIDDEN_TEAM_NAME);
        if (team != null) {
            for (String member : List.copyOf(team.getPlayers())) {
                sb.removePlayerFromTeam(member, team);
            }
        }
    }

    static int countPearls(ServerPlayer player) {
        var inv = player.getInventory();
        int count = 0;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack stack = inv.getItem(i);
            if (stack.is(Items.ENDER_PEARL)) count += stack.getCount();
        }
        return count;
    }

    static boolean consumePearls(ServerPlayer player, int amount) {
        if (countPearls(player) < amount) return false;
        int left = amount;
        var inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize() && left > 0; i++) {
            ItemStack stack = inv.getItem(i);
            if (!stack.is(Items.ENDER_PEARL)) continue;
            int take = Math.min(left, stack.getCount());
            stack.shrink(take);
            left -= take;
        }
        player.inventoryMenu.broadcastChanges();
        return true;
    }

    static void refundOnePearl(ServerPlayer player) {
        ItemStack pearl = new ItemStack(Items.ENDER_PEARL, 1);
        if (!player.getInventory().add(pearl)) player.drop(pearl, false, Prediction.SERVER_ONLY);
        player.inventoryMenu.broadcastChanges();
    }

    private static void givePearls(net.minecraft.world.entity.player.Inventory inv, int count, int firstSlot, int secondSlot) {
        int clamped = Math.max(0, count);
        int first = Math.min(16, clamped);
        int second = Math.min(16, Math.max(0, clamped - first));
        if (first > 0) inv.setItem(firstSlot, new ItemStack(Items.ENDER_PEARL, first));
        if (second > 0) inv.setItem(secondSlot, new ItemStack(Items.ENDER_PEARL, second));
    }

    private static ItemStack createNightLantern() {
        ItemStack lantern = new ItemStack(Items.LANTERN);
        lantern.set(DataComponents.CUSTOM_NAME, Component.translatable("earthgps.solo.item.lantern_name")
                .withStyle(style -> style.withItalic(false).withColor(ChatFormatting.GOLD)));
        lantern.set(DataComponents.LORE, new ItemLore(List.of(
                Component.translatable("earthgps.solo.item.lantern_lore")
                        .withStyle(s -> s.withItalic(false).withColor(ChatFormatting.GRAY)))));
        CompoundTag tag = new CompoundTag();
        tag.putBoolean(SoloLanternLight.LANTERN_TAG, true);
        lantern.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        return lantern;
    }

    private static ItemStack createNorthReturnCompass(BlockPos spawnPos) {
        ItemStack compass = new ItemStack(Items.COMPASS);
        BlockPos northTarget = new BlockPos(spawnPos.getX(), spawnPos.getY(), spawnPos.getZ() - 1_000_000);
        compass.set(DataComponents.LODESTONE_TRACKER,
                new LodestoneTracker(Optional.of(GlobalPos.of(Level.OVERWORLD, northTarget)), false));
        compass.set(DataComponents.CUSTOM_NAME, Component.translatable("earthgps.solo.item.compass_name")
                .withStyle(style -> style.withItalic(false).withColor(ChatFormatting.AQUA)));
        compass.set(DataComponents.LORE, new ItemLore(List.of(
                Component.translatable("earthgps.solo.item.compass_lore_north")
                        .withStyle(s -> s.withItalic(false).withColor(ChatFormatting.GRAY)),
                Component.translatable("earthgps.solo.item.compass_lore_return")
                        .withStyle(s -> s.withItalic(false).withColor(ChatFormatting.YELLOW)))));
        CompoundTag tag = new CompoundTag();
        tag.putBoolean(RETURN_COMPASS_TAG, true);
        compass.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        return compass;
    }
}
