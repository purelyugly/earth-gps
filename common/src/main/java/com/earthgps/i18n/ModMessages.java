package com.earthgps.i18n;

import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;

public final class ModMessages {
    private final LangBundle bundle;

    public ModMessages() {
        this.bundle = new LangBundle();
    }

    public String langOf(ServerPlayer player) {
        if (player == null) return "en";
        return LangBundle.normalizeLang(player.clientInformation().language());
    }

    public String langOf(CommandSourceStack source) {
        if (source != null && source.getEntity() instanceof ServerPlayer player) {
            return langOf(player);
        }
        return "en";
    }

    public String raw(String lang, String key, Object... args) {
        return bundle.format(lang, key, args);
    }

    public MutableComponent text(String lang, String key, ChatFormatting color, Object... args) {
        return Component.literal(raw(lang, key, args)).withStyle(color);
    }

    public MutableComponent textNoItalic(String lang, String key, ChatFormatting color, Object... args) {
        return Component.literal(raw(lang, key, args))
                .withStyle(style -> style.withColor(color).withItalic(false));
    }

    public MutableComponent styled(String lang, String key, ChatFormatting baseColor, ChatFormatting argColor, Object... args) {
        String template = bundle.template(lang, key);
        if (args == null || args.length == 0) {
            return Component.literal(template).withStyle(baseColor);
        }

        MutableComponent result = Component.empty();
        int searchFrom = 0;
        int argIndex = 0;
        while (searchFrom < template.length()) {
            int placeholder = template.indexOf("%s", searchFrom);
            if (placeholder < 0 || argIndex >= args.length) {
                result.append(Component.literal(template.substring(searchFrom)).withStyle(baseColor));
                break;
            }
            if (placeholder > searchFrom) {
                result.append(Component.literal(template.substring(searchFrom, placeholder)).withStyle(baseColor));
            }
            Object arg = args[argIndex++];
            if (arg instanceof Component comp) {
                result.append(comp);
            } else {
                result.append(Component.literal(String.valueOf(arg)).withStyle(argColor));
            }
            searchFrom = placeholder + 2;
        }
        return result;
    }
}
