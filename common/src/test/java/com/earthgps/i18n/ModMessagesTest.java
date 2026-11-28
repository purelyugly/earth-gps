package com.earthgps.i18n;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ModMessagesTest {
    private static final Pattern LANG_KEY_PATTERN = Pattern.compile("\"(earthgps\\.[a-zA-Z0-9_.-]+)\"");

    @Test
    void langFilesHaveIdenticalKeysAndNoLegacySectionCodes() {
        LangBundle bundle = new LangBundle();
        assertFalse(bundle.enKeys().isEmpty());
        assertEquals(bundle.enKeys().keySet(), bundle.ruKeys().keySet());

        for (String value : bundle.enKeys().values()) {
            assertFalse(value.contains("§"), "Unexpected legacy § code in en_us.json: " + value);
        }
        for (String value : bundle.ruKeys().values()) {
            assertFalse(value.contains("§"), "Unexpected legacy § code in ru_ru.json: " + value);
        }
    }

    @Test
    void allReferencedEarthGpsKeysExistInBothLangFiles() throws Exception {
        LangBundle bundle = new LangBundle();
        Path sourceRoot = Path.of("src/main/java");
        assertTrue(Files.isDirectory(sourceRoot), "Expected src/main/java directory to exist");

        List<String> missing = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(sourceRoot)) {
            List<Path> javaFiles = walk.filter(p -> Files.isRegularFile(p) && p.toString().endsWith(".java"))
                    .sorted()
                    .toList();
            for (Path file : javaFiles) {
                List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
                for (int i = 0; i < lines.size(); i++) {
                    Matcher m = LANG_KEY_PATTERN.matcher(lines.get(i));
                    while (m.find()) {
                        String key = m.group(1);
                        if (key.endsWith(".")) continue;
                        boolean inEn = bundle.enKeys().containsKey(key);
                        boolean inRu = bundle.ruKeys().containsKey(key);
                        if (!inEn || !inRu) {
                            missing.add(sourceRoot.relativize(file) + ":" + (i + 1) + " -> " + key
                                    + " (en=" + inEn + ", ru=" + inRu + ")");
                        }
                    }
                }
            }
        }
        assertTrue(missing.isEmpty(), "Missing translation keys:\n" + String.join("\n", missing));
    }

    @Test
    void cyrillicTextIsConfinedToLocalizationResources() throws Exception {
        Pattern cyrillic = Pattern.compile("\\p{IsCyrillic}");
        List<String> violations = new ArrayList<>();
        for (Path root : List.of(Path.of("src"), Path.of("../fabric/src"),
                Path.of("../neoforge/src"), Path.of("../tools"))) {
            try (Stream<Path> walk = Files.walk(root)) {
                for (Path file : walk.filter(Files::isRegularFile).toList()) {
                    String path = file.toString().replace('\\', '/');
                    if (path.contains("/lang/") || path.contains("/localization/")) continue;
                    if (!path.matches(".*\\.(java|json|py|lua|md)$")) continue;
                    if (cyrillic.matcher(Files.readString(file, StandardCharsets.UTF_8)).find()) {
                        violations.add(path);
                    }
                }
            }
        }
        assertTrue(violations.isEmpty(), "Cyrillic outside localization: " + violations);
    }

    @Test
    void searchNormalizationPreservesLocalizedCharacterFolding() {
        LangBundle bundle = new LangBundle();
        assertEquals(LocalizedTestData.text("search.normalization.expected"),
                bundle.normalizeSearch(LocalizedTestData.text("search.normalization.input")));
        assertEquals("paris", bundle.normalizeSearch(" Paris "));
        assertEquals("", bundle.normalizeSearch(null));
    }

    @Test
    void resolvesLanguagesServerSide() {
        LangBundle bundle = new LangBundle();
        assertEquals("ru", LangBundle.normalizeLang("ru_ru"));
        assertEquals("en", LangBundle.normalizeLang("en_us"));
        assertEquals("en", LangBundle.normalizeLang("de_de"));

        assertEquals("North", bundle.format("en", "earthgps.compass.n"));
        assertEquals(com.earthgps.i18n.LocalizedTestData.text("ModMessagesTest.1"), bundle.format("ru", "earthgps.compass.n"));
    }
}
