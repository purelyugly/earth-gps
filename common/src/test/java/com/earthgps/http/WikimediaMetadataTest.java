package com.earthgps.http;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class WikimediaMetadataTest {
    @Test
    void matchesCommonsFilenamesAndRejectsLocalOrSpoofedHosts() {
        assertEquals("Example photo.jpg", WikimediaMetadata.commonsFilename("https://upload.wikimedia.org/wikipedia/commons/thumb/a/ab/Example%20photo.jpg/320px-Example.jpg"));
        assertEquals("A+B.jpg", WikimediaMetadata.commonsFilename("https://upload.wikimedia.org/wikipedia/commons/a/ab/A+B.jpg"));
        assertEquals("", WikimediaMetadata.commonsFilename("https://upload.wikimedia.org/wikipedia/en/a/ab/Fair_use.jpg"));
        assertEquals("", WikimediaMetadata.commonsFilename("https://upload.wikimedia.org.evil.invalid/wikipedia/commons/a/ab/A.jpg"));
    }

    @Test
    void preservesActualAuthorCreditAndTermsWithoutHtmlMarkup() {
        var credit = WikimediaMetadata.parse(JsonParser.parseString("""
                {"query":{"pages":{"1":{"imageinfo":[{
                  "descriptionurl":"https://commons.wikimedia.org/wiki/File:Photo.jpg",
                  "user":"Uploader who is not the author",
                  "extmetadata":{
                    "Artist":{"value":"<a href='https://example.org'>Original Author</a> &amp; Co"},
                    "Credit":{"value":"<span>Archive collection</span>"},
                    "Attribution":{"value":"Required credit line"},
                    "LicenseShortName":{"value":"CC BY-SA 4.0"},
                    "LicenseUrl":{"value":"http://creativecommons.org/licenses/by-sa/4.0/"}
                  }}]}}}}
                """).getAsJsonObject());
        assertTrue(credit.reusable());
        assertEquals("Original Author & Co", credit.author());
        assertTrue(credit.credit().contains("Archive collection"));
        assertTrue(credit.credit().contains("Required credit line"));
        assertEquals("https://creativecommons.org/licenses/by-sa/4.0/", credit.licenseUrl());
    }

    @Test
    void missingOrRestrictedCreditsNeverEnableAnImage() {
        assertFalse(WikiImageCredit.EMPTY.reusable());
        for (String url : new String[]{"https://creativecommons.org/licenses/by-nc/4.0/", "https://creativecommons.org.evil.invalid/licenses/by/4.0/", "javascript:alert(1)"}) {
            assertFalse(new WikiImageCredit("Author", "", "Terms", url, "https://commons.wikimedia.org/wiki/File:A.jpg").reusable());
        }
        var noCredit = new WikipediaService.WikiSummary("Title", "", "Text", "https://en.wikipedia.org/wiki/Title", "https://upload.wikimedia.org/wikipedia/commons/a/ab/A.jpg", WikiImageCredit.EMPTY);
        assertEquals("", noCredit.thumbnailUrl());
        assertEquals("Text", noCredit.extract());
        assertFalse(new WikiImageCredit("Author", "x".repeat(2049), "CC BY 4.0", "https://creativecommons.org/licenses/by/4.0/", "https://commons.wikimedia.org/wiki/File:A.jpg").reusable());
    }
}
