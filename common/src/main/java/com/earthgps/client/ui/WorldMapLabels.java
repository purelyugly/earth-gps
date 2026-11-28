package com.earthgps.client.ui;

import com.earthgps.i18n.LangBundle;
import com.earthgps.geo.OfflineCountryLocator;
import com.earthgps.geo.OfflineCountryLocator.CountryAnchor;
import com.earthgps.geo.WebMercatorMap;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Renders crisp localized country names, major capitals/cities, and subtle ocean labels
 * on top of the overview basemap (zoom 0..3) with viewport-independent collision avoidance
 * so labels never flicker when panning or zooming.
 */
final class WorldMapLabels {
    private static final LangBundle BUNDLE = new LangBundle();
    private record CountryEntry(String iso2, double lat, double lon, int tier, long area) {}
    private record CityEntry(String en, String ru, double lat, double lon, int tier) {}
    private record OceanEntry(String en, String ru, double lat, double lon) {}

    private static final Set<String> TIER1_ISO = Set.of(
            "RU", "CA", "US", "BR", "CN", "IN", "AU", "KZ", "AR", "MX", "GL",
            "DZ", "CD", "SA", "ID", "IR", "MN", "PE", "CO", "ZA", "EG", "TR",
            "FR", "ES", "DE", "UA", "PL", "IT", "GB", "SE", "NO", "FI", "JP",
            "TH", "VN", "PK", "NG", "ET", "KE", "CL", "VE", "BO", "SD", "LY",
            "MA", "TZ", "AO", "MM", "NZ", "KR", "PH", "MY", "UZ", "IQ", "AF"
    );

    private static final Set<String> TIER2_ISO = Set.of(
            "BY", "RO", "GR", "CZ", "AT", "HU", "PT", "NL", "BE", "CH", "DK",
            "IE", "IS", "RS", "BG", "HR", "GE", "AZ", "AM", "TM", "KG", "TJ",
            "KP", "CU", "TN", "NA", "MG", "SY", "JO", "IL", "AE", "OM", "YE",
            "BD", "NP", "LK", "TW", "EC", "PY", "UY", "PA", "CR", "GT", "DO",
            "LT", "LV", "EE", "SK", "MD", "BA", "AL", "MK", "SI", "GH", "CM",
            "CI", "SN", "ML", "NE", "TD", "ZM", "ZW", "MZ", "BW", "SO", "UG",
            "KH", "LA", "PG", "HN", "NI", "SV", "JM", "HT", "PR"
    );

    private static final Map<String, double[]> VISUAL_CENTERS = Map.ofEntries(
            Map.entry("RU", new double[]{61.5, 92.0}),
            Map.entry("US", new double[]{39.5, -98.5}),
            Map.entry("CA", new double[]{57.5, -106.0}),
            Map.entry("FR", new double[]{46.6, 2.4}),
            Map.entry("NO", new double[]{61.8, 9.2}),
            Map.entry("SE", new double[]{62.5, 15.6}),
            Map.entry("FI", new double[]{63.2, 26.2}),
            Map.entry("GB", new double[]{54.2, -2.5}),
            Map.entry("IT", new double[]{42.9, 12.6}),
            Map.entry("JP", new double[]{36.4, 138.2}),
            Map.entry("ID", new double[]{-2.2, 114.5}),
            Map.entry("MY", new double[]{3.8, 102.2}),
            Map.entry("CL", new double[]{-33.5, -70.8}),
            Map.entry("AR", new double[]{-35.5, -65.0}),
            Map.entry("BR", new double[]{-10.5, -52.5}),
            Map.entry("CN", new double[]{35.5, 103.5}),
            Map.entry("IN", new double[]{22.5, 79.5}),
            Map.entry("AU", new double[]{-25.0, 134.0}),
            Map.entry("KZ", new double[]{48.2, 67.5}),
            Map.entry("UA", new double[]{49.0, 31.4}),
            Map.entry("TR", new double[]{39.1, 35.2}),
            Map.entry("MX", new double[]{23.8, -102.3}),
            Map.entry("NZ", new double[]{-42.2, 172.8}),
            Map.entry("GL", new double[]{72.0, -42.0}),
            Map.entry("ZA", new double[]{-29.0, 24.5}),
            Map.entry("VN", new double[]{16.2, 107.6}),
            Map.entry("PH", new double[]{12.4, 122.4}),
            Map.entry("HR", new double[]{45.4, 16.0}),
            Map.entry("GR", new double[]{39.1, 22.2}),
            Map.entry("PT", new double[]{39.6, -8.1}),
            Map.entry("ES", new double[]{40.2, -3.7}),
            Map.entry("DE", new double[]{51.2, 10.4}),
            Map.entry("PL", new double[]{52.1, 19.3})
    );

    private static final Map<String, String> SHORT_RU = Map.ofEntries(
            Map.entry("US", BUNDLE.template("ru", "earthgps.map.country.us")),
            Map.entry("GB", BUNDLE.template("ru", "earthgps.map.country.gb")),
            Map.entry("ZA", BUNDLE.template("ru", "earthgps.map.country.za")),
            Map.entry("AE", BUNDLE.template("ru", "earthgps.map.country.ae")),
            Map.entry("CD", BUNDLE.template("ru", "earthgps.map.country.cd")),
            Map.entry("CF", BUNDLE.template("ru", "earthgps.map.country.cf")),
            Map.entry("DO", BUNDLE.template("ru", "earthgps.map.country.do")),
            Map.entry("BA", BUNDLE.template("ru", "earthgps.map.country.ba")),
            Map.entry("MK", BUNDLE.template("ru", "earthgps.map.country.mk")),
            Map.entry("KR", BUNDLE.template("ru", "earthgps.map.country.kr")),
            Map.entry("KP", BUNDLE.template("ru", "earthgps.map.country.kp")),
            Map.entry("PG", BUNDLE.template("ru", "earthgps.map.country.pg")),
            Map.entry("SA", BUNDLE.template("ru", "earthgps.map.country.sa"))
    );

    private static final Map<String, String> SHORT_EN = Map.ofEntries(
            Map.entry("US", "USA"),
            Map.entry("GB", "UK"),
            Map.entry("AE", "UAE"),
            Map.entry("CD", "DR Congo"),
            Map.entry("CF", "CAR"),
            Map.entry("BA", "Bosnia"),
            Map.entry("MK", "N. Macedonia"),
            Map.entry("KR", "South Korea"),
            Map.entry("KP", "North Korea"),
            Map.entry("DO", "Dominican Rep."),
            Map.entry("PG", "Papua N.G.")
    );

    private static final List<OceanEntry> OCEANS = List.of(
            new OceanEntry("PACIFIC OCEAN", BUNDLE.template("ru", "earthgps.map.ocean.pacific_ocean"), 6.0, -148.0),
            new OceanEntry("ATLANTIC OCEAN", BUNDLE.template("ru", "earthgps.map.ocean.atlantic_ocean"), 22.0, -40.0),
            new OceanEntry("INDIAN OCEAN", BUNDLE.template("ru", "earthgps.map.ocean.indian_ocean"), -18.0, 78.0)
    );

    private static final List<CityEntry> CITIES = List.of(
            new CityEntry("Moscow", BUNDLE.template("ru", "earthgps.map.city.moscow"), 55.75, 37.62, 1),
            new CityEntry("London", BUNDLE.template("ru", "earthgps.map.city.london"), 51.51, -0.13, 1),
            new CityEntry("Paris", BUNDLE.template("ru", "earthgps.map.city.paris"), 48.86, 2.35, 1),
            new CityEntry("Berlin", BUNDLE.template("ru", "earthgps.map.city.berlin"), 52.52, 13.40, 1),
            new CityEntry("Madrid", BUNDLE.template("ru", "earthgps.map.city.madrid"), 40.42, -3.70, 1),
            new CityEntry("Rome", BUNDLE.template("ru", "earthgps.map.city.rome"), 41.90, 12.50, 1),
            new CityEntry("Kyiv", BUNDLE.template("ru", "earthgps.map.city.kyiv"), 50.45, 30.52, 1),
            new CityEntry("Minsk", BUNDLE.template("ru", "earthgps.map.city.minsk"), 53.90, 27.56, 1),
            new CityEntry("Astana", BUNDLE.template("ru", "earthgps.map.city.astana"), 51.17, 71.45, 1),
            new CityEntry("Istanbul", BUNDLE.template("ru", "earthgps.map.city.istanbul"), 41.01, 28.98, 1),
            new CityEntry("Tokyo", BUNDLE.template("ru", "earthgps.map.city.tokyo"), 35.68, 139.69, 1),
            new CityEntry("Beijing", BUNDLE.template("ru", "earthgps.map.city.beijing"), 39.90, 116.41, 1),
            new CityEntry("Seoul", BUNDLE.template("ru", "earthgps.map.city.seoul"), 37.57, 126.98, 1),
            new CityEntry("New Delhi", BUNDLE.template("ru", "earthgps.map.city.new_delhi"), 28.61, 77.21, 1),
            new CityEntry("Bangkok", BUNDLE.template("ru", "earthgps.map.city.bangkok"), 13.76, 100.50, 1),
            new CityEntry("Sydney", BUNDLE.template("ru", "earthgps.map.city.sydney"), -33.87, 151.21, 1),
            new CityEntry("Cairo", BUNDLE.template("ru", "earthgps.map.city.cairo"), 30.04, 31.24, 1),
            new CityEntry("Johannesburg", BUNDLE.template("ru", "earthgps.map.city.johannesburg"), -26.20, 28.04, 1),
            new CityEntry("New York", BUNDLE.template("ru", "earthgps.map.city.new_york"), 40.71, -74.01, 1),
            new CityEntry("Los Angeles", BUNDLE.template("ru", "earthgps.map.city.los_angeles"), 34.05, -118.24, 1),
            new CityEntry("Toronto", BUNDLE.template("ru", "earthgps.map.city.toronto"), 43.65, -79.38, 1),
            new CityEntry("Mexico City", BUNDLE.template("ru", "earthgps.map.city.mexico_city"), 19.43, -99.13, 1),
            new CityEntry("Sao Paulo", BUNDLE.template("ru", "earthgps.map.city.sao_paulo"), -23.55, -46.63, 1),
            new CityEntry("Buenos Aires", BUNDLE.template("ru", "earthgps.map.city.buenos_aires"), -34.60, -58.38, 1),
            new CityEntry("Lima", BUNDLE.template("ru", "earthgps.map.city.lima"), -12.05, -77.04, 1),
            new CityEntry("Nairobi", BUNDLE.template("ru", "earthgps.map.city.nairobi"), -1.29, 36.82, 1),

            new CityEntry("St. Petersburg", BUNDLE.template("ru", "earthgps.map.city.st_petersburg"), 59.93, 30.36, 2),
            new CityEntry("Novosibirsk", BUNDLE.template("ru", "earthgps.map.city.novosibirsk"), 55.01, 82.93, 2),
            new CityEntry("Yekaterinburg", BUNDLE.template("ru", "earthgps.map.city.yekaterinburg"), 56.84, 60.60, 2),
            new CityEntry("Vladivostok", BUNDLE.template("ru", "earthgps.map.city.vladivostok"), 43.12, 131.89, 2),
            new CityEntry("Almaty", BUNDLE.template("ru", "earthgps.map.city.almaty"), 43.24, 76.89, 2),
            new CityEntry("Tashkent", BUNDLE.template("ru", "earthgps.map.city.tashkent"), 41.30, 69.24, 2),
            new CityEntry("Tbilisi", BUNDLE.template("ru", "earthgps.map.city.tbilisi"), 41.72, 44.78, 2),
            new CityEntry("Baku", BUNDLE.template("ru", "earthgps.map.city.baku"), 40.41, 49.87, 2),
            new CityEntry("Yerevan", BUNDLE.template("ru", "earthgps.map.city.yerevan"), 40.18, 44.51, 2),
            new CityEntry("Warsaw", BUNDLE.template("ru", "earthgps.map.city.warsaw"), 52.23, 21.01, 2),
            new CityEntry("Prague", BUNDLE.template("ru", "earthgps.map.city.prague"), 50.08, 14.44, 2),
            new CityEntry("Vienna", BUNDLE.template("ru", "earthgps.map.city.vienna"), 48.21, 16.37, 2),
            new CityEntry("Budapest", BUNDLE.template("ru", "earthgps.map.city.budapest"), 47.50, 19.04, 2),
            new CityEntry("Bucharest", BUNDLE.template("ru", "earthgps.map.city.bucharest"), 44.43, 26.10, 2),
            new CityEntry("Athens", BUNDLE.template("ru", "earthgps.map.city.athens"), 37.98, 23.73, 2),
            new CityEntry("Stockholm", BUNDLE.template("ru", "earthgps.map.city.stockholm"), 59.33, 18.07, 2),
            new CityEntry("Oslo", BUNDLE.template("ru", "earthgps.map.city.oslo"), 59.91, 10.75, 2),
            new CityEntry("Helsinki", BUNDLE.template("ru", "earthgps.map.city.helsinki"), 60.17, 24.94, 2),
            new CityEntry("Lisbon", BUNDLE.template("ru", "earthgps.map.city.lisbon"), 38.72, -9.14, 2),
            new CityEntry("Amsterdam", BUNDLE.template("ru", "earthgps.map.city.amsterdam"), 52.37, 4.90, 2),
            new CityEntry("Belgrade", BUNDLE.template("ru", "earthgps.map.city.belgrade"), 44.82, 20.46, 2),
            new CityEntry("Dublin", BUNDLE.template("ru", "earthgps.map.city.dublin"), 53.35, -6.26, 2),
            new CityEntry("Dubai", BUNDLE.template("ru", "earthgps.map.city.dubai"), 25.20, 55.27, 2),
            new CityEntry("Riyadh", BUNDLE.template("ru", "earthgps.map.city.riyadh"), 24.71, 46.68, 2),
            new CityEntry("Tehran", BUNDLE.template("ru", "earthgps.map.city.tehran"), 35.69, 51.39, 2),
            new CityEntry("Mumbai", BUNDLE.template("ru", "earthgps.map.city.mumbai"), 19.08, 72.88, 2),
            new CityEntry("Shanghai", BUNDLE.template("ru", "earthgps.map.city.shanghai"), 31.23, 121.47, 2),
            new CityEntry("Singapore", BUNDLE.template("ru", "earthgps.map.city.singapore"), 1.35, 103.82, 2),
            new CityEntry("Jakarta", BUNDLE.template("ru", "earthgps.map.city.jakarta"), -6.21, 106.85, 2),
            new CityEntry("Manila", BUNDLE.template("ru", "earthgps.map.city.manila"), 14.60, 120.98, 2),
            new CityEntry("Hanoi", BUNDLE.template("ru", "earthgps.map.city.hanoi"), 21.03, 105.85, 2),
            new CityEntry("Auckland", BUNDLE.template("ru", "earthgps.map.city.auckland"), -36.85, 174.76, 2),
            new CityEntry("Washington", BUNDLE.template("ru", "earthgps.map.city.washington"), 38.91, -77.04, 2),
            new CityEntry("Chicago", BUNDLE.template("ru", "earthgps.map.city.chicago"), 41.88, -87.63, 2),
            new CityEntry("Miami", BUNDLE.template("ru", "earthgps.map.city.miami"), 25.76, -80.19, 2),
            new CityEntry("Vancouver", BUNDLE.template("ru", "earthgps.map.city.vancouver"), 49.28, -123.12, 2),
            new CityEntry("Bogota", BUNDLE.template("ru", "earthgps.map.city.bogota"), 4.71, -74.07, 2),
            new CityEntry("Santiago", BUNDLE.template("ru", "earthgps.map.city.santiago"), -33.45, -70.67, 2),
            new CityEntry("Rio de Janeiro", BUNDLE.template("ru", "earthgps.map.city.rio_de_janeiro"), -22.91, -43.17, 2),
            new CityEntry("Casablanca", BUNDLE.template("ru", "earthgps.map.city.casablanca"), 33.57, -7.59, 2),
            new CityEntry("Lagos", BUNDLE.template("ru", "earthgps.map.city.lagos"), 6.52, 3.38, 2),
            new CityEntry("Cape Town", BUNDLE.template("ru", "earthgps.map.city.cape_town"), -33.92, 18.42, 2)
    );

    private static final List<CountryEntry> COUNTRIES = buildCountryEntries();

    private WorldMapLabels() {}

    static void draw(GuiGraphicsExtractor g, Font font, int mapX, int mapY, int mapW, int mapH,
                     double imgLeft, double imgTop, double worldPx, boolean wraps,
                     boolean dark, String lang, String hoveredIso2) {
        float baseAlpha = UiTheme.renderOpacity();
        if (baseAlpha < 0.03f) return;

        boolean isRu = lang != null && lang.toLowerCase(Locale.ROOT).startsWith("ru");
        int firstCopy = wraps ? (int) Math.floor((mapX - imgLeft) / worldPx) : 0;
        int lastCopy = wraps ? (int) Math.ceil((mapX + mapW - imgLeft) / worldPx) : 1;

        // Collision boxes are evaluated in canonical unclipped world-pixel space (0..worldPx)
        // using floating-point coordinates so panning or viewport edges NEVER cause labels to pop/flicker.
        List<double[]> placedWorld = new ArrayList<>(128);

        // 1. Subtle ocean names on global view
        if (worldPx < 1500.0) {
            float oceanFade = (float) Math.clamp((1500.0 - worldPx) / 420.0, 0.0, 1.0) * baseAlpha;
            int oceanCol = UiAnim.scaleAlpha(dark ? 0xFF3E5A7A : 0xFF4F7FA8, 0.72f * oceanFade);
            float scale = 0.72f;
            for (OceanEntry oc : OCEANS) {
                String txt = isRu ? oc.ru : oc.en;
                double tw = font.width(txt) * scale;
                double th = font.lineHeight * scale;
                double u = WebMercatorMap.x(oc.lon);
                double v = WebMercatorMap.y(oc.lat);
                int py = (int) Math.round(imgTop + v * worldPx - th * 0.5);
                if (py + th < mapY || py > mapY + mapH) continue;
                for (int copy = firstCopy; copy < lastCopy; copy++) {
                    int px = (int) Math.round(imgLeft + (copy + u) * worldPx - tw * 0.5);
                    if (px + tw < mapX || px > mapX + mapW) continue;
                    drawScaledText(g, font, txt, px, py, scale, oceanCol, 0);
                }
            }
        }

        // 2. Crisp localized country labels (prioritized by tier & area, viewport-independent collision)
        int maxCountryTier = worldPx >= 1120.0 ? 3 : (worldPx >= 620.0 ? 2 : 1);
        int textMain = dark ? 0xFFD9E3F0 : 0xFF232E3C;
        int textSub = dark ? 0xFFAAB8CA : 0xFF3C4959;
        int haloCol = dark ? 0xCC111822 : 0xD8F2F5EE;
        int hoverAccent = UiTheme.accent();

        for (CountryEntry c : COUNTRIES) {
            if (c.tier > maxCountryTier) continue;
            String txt = displayCountryName(c.iso2, lang, isRu);
            if (txt.isEmpty()) continue;

            float scale = (c.tier == 1) ? (worldPx >= 950.0 ? 0.84f : 0.76f) : 0.70f;
            double tw = font.width(txt) * scale;
            double th = font.lineHeight * scale;
            double u = WebMercatorMap.x(c.lon);
            double v = WebMercatorMap.y(c.lat);
            double wx = u * worldPx - tw * 0.5;
            double wy = v * worldPx - th * 0.5;
            double[] wBox = {wx - 4.0, wy - 2.5, wx + tw + 4.0, wy + th + 2.5};
            if (collidesWrapped(placedWorld, wBox, worldPx, wraps)) continue;
            placedWorld.add(wBox);

            int py = (int) Math.round(imgTop + wy);
            if (py + th < mapY || py > mapY + mapH) continue;

            boolean isHovered = hoveredIso2 != null && hoveredIso2.equals(c.iso2);
            int fg = isHovered ? hoverAccent : (c.tier == 1 ? textMain : textSub);
            int fgCol = UiAnim.scaleAlpha(fg, baseAlpha);
            int hlCol = UiAnim.scaleAlpha(haloCol, baseAlpha);

            for (int copy = firstCopy; copy < lastCopy; copy++) {
                int px = (int) Math.round(imgLeft + copy * worldPx + wx);
                if (px + tw < mapX || px > mapX + mapW) continue;
                drawScaledText(g, font, txt, px, py, scale, fgCol, hlCol);
            }
        }

        // 3. Major capitals & iconic cities (fade in from continent zoom onward)
        if (worldPx >= 480.0) {
            int maxCityTier = worldPx >= 860.0 ? 2 : 1;
            float cityAlpha = (float) Math.clamp((worldPx - 440.0) / 160.0, 0.0, 1.0) * baseAlpha;
            int cityText = UiAnim.scaleAlpha(dark ? 0xFFC5D1E0 : 0xFF2B3746, 0.92f * cityAlpha);
            int cityHalo = UiAnim.scaleAlpha(haloCol, 0.88f * cityAlpha);
            int dotOuter = UiAnim.scaleAlpha(dark ? 0xFF0E141D : 0xFF2B3746, cityAlpha);
            int dotInner = UiAnim.scaleAlpha(dark ? 0xFFE8F0FA : 0xFFFFFFFF, cityAlpha);
            float scale = 0.68f;

            for (CityEntry city : CITIES) {
                if (city.tier > maxCityTier) continue;
                String txt = isRu ? city.ru : city.en;
                double tw = font.width(txt) * scale;
                double th = font.lineHeight * scale;
                double u = WebMercatorMap.x(city.lon);
                double v = WebMercatorMap.y(city.lat);
                double wcx = u * worldPx;
                double wcy = v * worldPx;
                double wtx = wcx + 4.0;
                double wty = wcy - th * 0.5;
                double[] wBox = {wcx - 3.5, wty - 2.5, wtx + tw + 3.5, wty + th + 2.5};
                if (collidesWrapped(placedWorld, wBox, worldPx, wraps)) continue;
                placedWorld.add(wBox);

                int cy = (int) Math.round(imgTop + wcy);
                int ty = (int) Math.round(imgTop + wty);
                if (cy + th < mapY || cy - 4 > mapY + mapH) continue;

                for (int copy = firstCopy; copy < lastCopy; copy++) {
                    int cx = (int) Math.round(imgLeft + copy * worldPx + wcx);
                    int tx = cx + 4;
                    if (tx + tw < mapX || cx - 2 > mapX + mapW) continue;
                    g.fill(cx - 1, cy - 1, cx + 2, cy + 2, dotOuter);
                    g.fill(cx, cy, cx + 1, cy + 1, dotInner);
                    drawScaledText(g, font, txt, tx, ty, scale, cityText, cityHalo);
                }
            }
        }
    }

    private static void drawScaledText(GuiGraphicsExtractor g, Font font, String txt,
                                       int x, int y, float scale, int fg, int halo) {
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale(scale, scale);
        if (halo != 0) {
            g.text(font, txt, -1, 0, halo, false);
            g.text(font, txt, 1, 0, halo, false);
            g.text(font, txt, 0, -1, halo, false);
            g.text(font, txt, 0, 1, halo, false);
        }
        g.text(font, txt, 0, 0, fg, false);
        g.pose().popMatrix();
    }

    private static boolean collidesWrapped(List<double[]> placed, double[] box, double worldPx, boolean wraps) {
        for (double[] other : placed) {
            if (box[1] >= other[3] || box[3] <= other[1]) continue;
            if (box[0] < other[2] && box[2] > other[0]) return true;
            if (wraps) {
                if (box[0] + worldPx < other[2] && box[2] + worldPx > other[0]) return true;
                if (box[0] - worldPx < other[2] && box[2] - worldPx > other[0]) return true;
            }
        }
        return false;
    }

    private static String displayCountryName(String iso2, String lang, boolean isRu) {
        String custom = isRu ? SHORT_RU.get(iso2) : SHORT_EN.get(iso2);
        if (custom != null) return custom;
        String name = OfflineCountryLocator.localizedCountryName(iso2, lang);
        return name.length() > 18 ? name.substring(0, 16) + "." : name;
    }

    private static List<CountryEntry> buildCountryEntries() {
        List<CountryEntry> list = new ArrayList<>();
        for (CountryAnchor anchor : OfflineCountryLocator.countryAnchors()) {
            String iso = anchor.iso2();
            if ("AQ".equals(iso)) continue;
            double[] override = VISUAL_CENTERS.get(iso);
            double lat = override != null ? override[0] : anchor.lat();
            double lon = override != null ? override[1] : anchor.lon();
            int tier = TIER1_ISO.contains(iso) ? 1 : (TIER2_ISO.contains(iso) ? 2 : 3);
            list.add(new CountryEntry(iso, lat, lon, tier, anchor.areaScore()));
        }
        list.sort(Comparator.comparingInt(CountryEntry::tier)
                .thenComparing(Comparator.comparingLong(CountryEntry::area).reversed()));
        return List.copyOf(list);
    }
}
