package com.earthgps.arnis;

import com.earthgps.config.WorldGeoConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StagingZipCodecTest {
    @Test
    void packsAndUnpacksGeneratedResultFilteringRegionsByArea(@TempDir Path tempDir) throws Exception {
        Path staging = tempDir.resolve("staging");
        Path regionDir = staging.resolve("region");
        Path entitiesDir = staging.resolve("entities");
        Path dataDir = staging.resolve("data");
        Files.createDirectories(regionDir);
        Files.createDirectories(entitiesDir);
        Files.createDirectories(dataDir);
        Files.writeString(staging.resolve(WorldGeoConfig.ARNIS_MANIFEST_FILE), "{\"origin_lat\":41.3,\"origin_lon\":69.2}", StandardCharsets.UTF_8);
        Files.writeString(regionDir.resolve("r.0.0.mca"), "inside", StandardCharsets.UTF_8);
        Files.writeString(regionDir.resolve("r.5.5.mca"), "outside", StandardCharsets.UTF_8);
        Files.writeString(entitiesDir.resolve("r.0.0.mca"), "ent_inside", StandardCharsets.UTF_8);
        Files.writeString(entitiesDir.resolve("r.5.5.mca"), "ent_outside", StandardCharsets.UTF_8);
        Files.writeString(dataDir.resolve("map_1000001.dat"), "sign_map", StandardCharsets.UTF_8);

        Path zipFile = tempDir.resolve("result.zip");
        WorldGeoConfig.BlockBounds area = new WorldGeoConfig.BlockBounds(0, 383, 0, 383);
        StagingZipCodec.packGeneratedResult(staging, area, zipFile);

        Path unpacked = tempDir.resolve("unpacked");
        StagingZipCodec.unpackFile(zipFile, unpacked);

        assertTrue(Files.isRegularFile(unpacked.resolve(WorldGeoConfig.ARNIS_MANIFEST_FILE)));
        assertTrue(Files.isRegularFile(unpacked.resolve("region").resolve("r.0.0.mca")));
        assertEquals("inside", Files.readString(unpacked.resolve("region").resolve("r.0.0.mca"), StandardCharsets.UTF_8));
        assertFalse(Files.exists(unpacked.resolve("region").resolve("r.5.5.mca")));
        assertTrue(Files.isRegularFile(unpacked.resolve("entities").resolve("r.0.0.mca")));
        assertFalse(Files.exists(unpacked.resolve("entities").resolve("r.5.5.mca")));
        assertTrue(Files.isRegularFile(unpacked.resolve("data").resolve("map_1000001.dat")));
    }

    @Test
    void rejectsArchiveExceedingUnpackedByteLimit(@TempDir Path tempDir) throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(baos)) {
            zos.putNextEntry(new ZipEntry("region/r.0.0.mca"));
            zos.write(new byte[64 * 1024]);
            zos.closeEntry();
        }
        Path target = tempDir.resolve("out");
        assertThrows(IOException.class, () ->
                StagingZipCodec.unpackStream(new ByteArrayInputStream(baos.toByteArray()), target, 4096L, 64));
    }

    @Test
    void rejectsArchiveExceedingEntryCountLimit(@TempDir Path tempDir) throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(baos)) {
            for (int i = 0; i < 5; i++) {
                zos.putNextEntry(new ZipEntry("file-" + i + ".txt"));
                zos.write('x');
                zos.closeEntry();
            }
        }
        Path target = tempDir.resolve("out");
        assertThrows(IOException.class, () ->
                StagingZipCodec.unpackStream(new ByteArrayInputStream(baos.toByteArray()), target, 65536L, 3));
    }

    @Test
    void rejectsPathTraversalEntry(@TempDir Path tempDir) throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(baos)) {
            zos.putNextEntry(new ZipEntry("../escape.txt"));
            zos.write("bad".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }
        Path target = tempDir.resolve("out");
        assertThrows(IOException.class, () ->
                StagingZipCodec.unpackStream(new ByteArrayInputStream(baos.toByteArray()), target, 65536L, 16));
    }
}
