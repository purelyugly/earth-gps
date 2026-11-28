package com.earthgps.http;

import net.minecraft.network.FriendlyByteBuf;

import java.net.URI;

public record WikiImageCredit(String author, String credit, String license, String licenseUrl, String fileUrl) {
    public static final WikiImageCredit EMPTY = new WikiImageCredit("", "", "", "", "");

    public WikiImageCredit {
        boolean excessiveCredit = credit != null && credit.length() > 2048;
        author = bounded(author, 2048);
        credit = bounded(credit, 2048);
        license = bounded(license, 128);
        licenseUrl = bounded(licenseUrl, 512);
        fileUrl = bounded(fileUrl, 2048);
        if (excessiveCredit) licenseUrl = "";
    }

    public boolean reusable() {
        if (author.isBlank() || license.isBlank()) return false;
        try {
            URI source = URI.create(fileUrl);
            URI terms = URI.create(licenseUrl);
            return "https".equals(source.getScheme()) && "commons.wikimedia.org".equals(source.getHost())
                    && source.getUserInfo() == null && source.getPath().startsWith("/wiki/File:")
                    && "https".equals(terms.getScheme()) && "creativecommons.org".equals(terms.getHost())
                    && terms.getUserInfo() == null
                    && terms.getPath().matches("/(licenses/(by|by-sa)/[1-4]\\.0(/[^/]+)?|publicdomain/(zero|mark)/1\\.0)/?");
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    public void write(FriendlyByteBuf buf) {
        buf.writeUtf(author, 2048);
        buf.writeUtf(credit, 2048);
        buf.writeUtf(license, 128);
        buf.writeUtf(licenseUrl, 512);
        buf.writeUtf(fileUrl, 2048);
    }

    public static WikiImageCredit read(FriendlyByteBuf buf) {
        return new WikiImageCredit(buf.readUtf(2048), buf.readUtf(2048), buf.readUtf(128), buf.readUtf(512), buf.readUtf(2048));
    }

    private static String bounded(String value, int max) {
        if (value == null) return "";
        return value.length() <= max ? value : "";
    }
}
