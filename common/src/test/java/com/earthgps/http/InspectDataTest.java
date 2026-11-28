package com.earthgps.http;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class InspectDataTest {
    @Test
    void inspectPlaceAddressLineDeduplicatesAndJoins() {
        var place = new NominatimGeocoder.InspectPlace(
                com.earthgps.i18n.LocalizedTestData.text("InspectDataTest.1"), "monument", com.earthgps.i18n.LocalizedTestData.text("InspectDataTest.2"), com.earthgps.i18n.LocalizedTestData.text("InspectDataTest.3"), com.earthgps.i18n.LocalizedTestData.text("InspectDataTest.4"), "", com.earthgps.i18n.LocalizedTestData.text("InspectDataTest.5")
        );
        assertEquals(com.earthgps.i18n.LocalizedTestData.text("InspectDataTest.6"), place.addressLine());

        var dup = new NominatimGeocoder.InspectPlace(
                "", "", com.earthgps.i18n.LocalizedTestData.text("InspectDataTest.7"), "", com.earthgps.i18n.LocalizedTestData.text("InspectDataTest.8"), "", ""
        );
        assertEquals(com.earthgps.i18n.LocalizedTestData.text("InspectDataTest.9"), dup.addressLine());
    }

    @Test
    void wikiSummaryNormalizesNullFields() {
        var summary = new WikipediaService.WikiSummary(null, null, null, null, null, null);
        assertEquals("", summary.title());
        assertEquals("", summary.description());
        assertEquals("", summary.extract());
        assertEquals("", summary.pageUrl());
        assertEquals("", summary.thumbnailUrl());
    }
}
