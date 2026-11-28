package com.earthgps.http;

import com.earthgps.i18n.LangBundle;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class OverpassServiceTest {
    @Test
    void localizedAliasesKeepTheirOriginalSearchCategories() {
        LangBundle bundle = new LangBundle();
        for (String category : List.of("cafe", "subway", "pharmacy", "park", "shop", "bank",
                "attraction", "hospital", "hotel", "school")) {
            for (String lang : List.of("en", "ru")) {
                for (String alias : bundle.template(lang, "earthgps.search.alias." + category).split("\\|")) {
                    assertEquals(category, OverpassService.normalizeCategory(" " + alias + " "));
                }
            }
        }
        assertEquals("local bookshop", OverpassService.normalizeCategory(" Local Bookshop "));
    }
}
