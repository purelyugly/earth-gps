package com.earthgps.arnis;

import com.earthgps.config.ZoneManifestStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArnisGenSettingsTest {
    @Test
    void persistsAndReloadsSettings(@TempDir Path tempDir) {
        assertEquals(ArnisGenSettings.DEFAULT, ArnisGenSettings.load(tempDir));

        ArnisGenSettings custom = new ArnisGenSettings(
                true, true, ArnisGenSettings.RoadDetail.CLEAN, ArnisGenSettings.Signage.FULL, true
        );
        ArnisGenSettings.save(tempDir, custom);

        ArnisGenSettings loaded = ArnisGenSettings.load(tempDir);
        assertEquals(custom, loaded);
        assertEquals(custom, ArnisGenSettings.fromMask(custom.packMask()));
        assertEquals(ArnisGenSettings.DEFAULT, ArnisGenSettings.fromMask(ArnisGenSettings.DEFAULT.packMask()));
    }

    @Test
    void formatsCliArgsCleanly() {
        List<String> defArgs = ArnisGenSettings.DEFAULT.toCliArgs();
        assertFalse(defArgs.contains("--interior"));
        assertFalse(defArgs.contains("--winter"));
        assertFalse(defArgs.contains("--post-apocalyptic"));
        assertEquals(List.of("--road-detail", "max", "--signage", "full"), defArgs);

        ArnisGenSettings full = new ArnisGenSettings(
                true, true, ArnisGenSettings.RoadDetail.COMPACT, ArnisGenSettings.Signage.FULL, true
        );
        assertEquals(List.of("--interior", "--winter", "--post-apocalyptic", "--road-detail", "compact", "--signage", "full"), full.toCliArgs());
    }

    @Test
    void manifestMergeAdvancesMapIdAndOverrideWorks(@TempDir Path tempDir) throws Exception {
        Path target = tempDir.resolve("target.json");
        Path staged = tempDir.resolve("staged.json");
        Files.writeString(target, "{\"origin_lat\":55.0,\"origin_lon\":37.0,\"map_id\":1000200,\"areas\":[]}", StandardCharsets.UTF_8);
        Files.writeString(staged, "{\"origin_lat\":55.0,\"origin_lon\":37.0,\"map_id\":1000450,\"areas\":[]}", StandardCharsets.UTF_8);

        ZoneManifestStore.mergeOrWriteManifest(target, staged);
        assertEquals(1_000_450, ZoneManifestStore.readMapId(target));

        ZoneManifestStore.overrideMapId(target, 1_100_000);
        assertEquals(1_100_000, ZoneManifestStore.readMapId(target));
        assertTrue(Files.readString(target, StandardCharsets.UTF_8).contains("1100000"));
    }
}
