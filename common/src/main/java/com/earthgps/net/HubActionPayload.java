package com.earthgps.net;

import com.earthgps.platform.EarthGpsServices;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record HubActionPayload(
        Action action,
        String text,
        int intArg,
        double lat,
        double lon
) implements CustomPacketPayload {
    public enum Action {
        OPEN_HUB,
        REFRESH_HUB,
        SEARCH_ADDRESS,
        SEARCH_NEARBY,
        ROUTE_COORDS,
        TELEPORT_COORDS,
        TPGEN_COORDS,
        SHOW_POS,
        RANDOM_LOCATION,
        CLEAR_ROUTE,
        BOOKMARK_ADD,
        BOOKMARK_ADD_AT,
        BOOKMARK_REMOVE,
        OPEN_EXPAND,
        OPEN_REGEN,
        ARNIS_CANCEL,
        TOGGLE_HUD,
        TOGGLE_TRAIL,
        UPDATE_GEN_SETTINGS,
        BOOTSTRAP_WORLD,
        WORLD_SET_TIME,
        WORLD_TOGGLE_TIME_LOCK,
        WORLD_TOGGLE_REAL_TIME,
        WORLD_SET_WEATHER,
        WORLD_TOGGLE_WEATHER_LOCK,
        WORLD_TOGGLE_REAL_WEATHER,
        WORLD_TOGGLE_MOB_SPAWN,
        WORLD_CLEAR_MOBS,
        WORLD_CYCLE_DIFFICULTY,
        WORLD_TOGGLE_FIRE_PROTECT,
        WORLD_SET_FLY_SPEED,
        WORLD_TOGGLE_NIGHT_VISION
    }

    public static final Type<HubActionPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(EarthGpsServices.MOD_ID, "hub_action_v3"));

    public static final StreamCodec<FriendlyByteBuf, HubActionPayload> CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeVarInt(p.action().ordinal());
                String safeText = p.text() != null ? (p.text().length() <= 160 ? p.text() : p.text().substring(0, 160)) : "";
                buf.writeUtf(safeText, 160);
                buf.writeVarInt(p.intArg());
                buf.writeDouble(p.lat());
                buf.writeDouble(p.lon());
            },
            buf -> {
                int ord = buf.readVarInt();
                Action[] values = Action.values();
                if (ord < 0 || ord >= values.length) {
                    throw new IllegalArgumentException("Invalid hub action");
                }
                return new HubActionPayload(values[ord], buf.readUtf(160), buf.readVarInt(), buf.readDouble(), buf.readDouble());
            }
    );

    public static HubActionPayload simple(Action action) {
        return new HubActionPayload(action, "", 0, 0.0, 0.0);
    }

    public static HubActionPayload withText(Action action, String text) {
        return new HubActionPayload(action, text != null ? text : "", 0, 0.0, 0.0);
    }

    public static HubActionPayload withTextInt(Action action, String text, int intArg) {
        return new HubActionPayload(action, text != null ? text : "", intArg, 0.0, 0.0);
    }

    public static HubActionPayload withCoords(Action action, String label, double lat, double lon) {
        return new HubActionPayload(action, label != null ? label : "", 0, lat, lon);
    }

    public static HubActionPayload withCoordsInt(Action action, String label, int intArg, double lat, double lon) {
        return new HubActionPayload(action, label != null ? label : "", intArg, lat, lon);
    }

    @Override
    public Type<HubActionPayload> type() {
        return TYPE;
    }
}
