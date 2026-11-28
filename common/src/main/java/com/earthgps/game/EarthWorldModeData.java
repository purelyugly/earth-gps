package com.earthgps.game;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.Locale;

public final class EarthWorldModeData extends SavedData {
    private static final SavedDataType<EarthWorldModeData> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath("earthgps", "world_mode"),
            EarthWorldModeData::new,
            CompoundTag.CODEC.xmap(EarthWorldModeData::load, EarthWorldModeData::saveToTag),
            null
    );

    private EarthWorldMode mode = EarthWorldMode.UNDECIDED;
    private boolean defaultsApplied = false;

    public static EarthWorldModeData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(TYPE);
    }

    public EarthWorldMode mode() {
        return mode;
    }

    public boolean defaultsApplied() {
        return defaultsApplied;
    }

    public void markDefaultsApplied() {
        if (!this.defaultsApplied) {
            this.defaultsApplied = true;
            setDirty();
        }
    }

    public void setMode(EarthWorldMode next) {
        EarthWorldMode normalized = next == null ? EarthWorldMode.UNDECIDED : next;
        if (this.mode != normalized) {
            this.mode = normalized;
            setDirty();
        }
    }

    private CompoundTag saveToTag() {
        CompoundTag tag = new CompoundTag();
        tag.putString("mode", mode.name());
        tag.putBoolean("defaults_applied", defaultsApplied);
        return tag;
    }

    private static EarthWorldModeData load(CompoundTag tag) {
        EarthWorldModeData data = new EarthWorldModeData();
        String raw = tag.getStringOr("mode", EarthWorldMode.UNDECIDED.name());
        try {
            data.mode = EarthWorldMode.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            data.mode = EarthWorldMode.UNDECIDED;
        }
        data.defaultsApplied = tag.getBooleanOr("defaults_applied", false);
        return data;
    }
}
