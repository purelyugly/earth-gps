package com.earthgps.arnis;

import com.earthgps.config.GeoZone;
import com.earthgps.config.WorldGeoConfig;
import com.earthgps.config.ZoneManifestStore;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

public final class StagingZipCodec {
    private static final Pattern REGION_FILE_PATTERN = Pattern.compile("^r\\.(-?\\d+)\\.(-?\\d+)\\.mca$");
    private static final long MAX_DATAPACK_FILE_BYTES = 256 * 1024;
    private static final int MAX_STAGING_ZIP_BYTES = 768 * 1024;
    static final long MAX_UNPACK_INPUT_BYTES = 16L * 1024L * 1024L;
    static final int MAX_UNPACK_INPUT_ENTRIES = 512;
    static final long MAX_UNPACK_RESULT_BYTES = 1024L * 1024L * 1024L;
    static final int MAX_UNPACK_RESULT_ENTRIES = 4096;

    private StagingZipCodec() {}

    public static byte[] packStagingInputs(Path liveWorldDir, GeoZone existingZone) throws IOException {
        return packStagingInputs(liveWorldDir, existingZone, null);
    }

    public static byte[] packStagingInputs(Path liveWorldDir, GeoZone existingZone, Integer mapIdOverride) throws IOException {
        if (existingZone == null) {
            return new byte[0];
        }
        ByteArrayOutputStream baos = new ByteArrayOutputStream(16384);
        try (ZipOutputStream zos = new ZipOutputStream(baos)) {
            zos.setLevel(Deflater.DEFAULT_COMPRESSION);

            Path manifest = ZoneManifestStore.manifestPathForZone(liveWorldDir, existingZone.id());
            if (Files.isRegularFile(manifest)) {
                if (mapIdOverride != null && mapIdOverride > 0) {
                    Path tmp = Files.createTempFile("earthgps-manifest-", ".json");
                    try {
                        Files.copy(manifest, tmp, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                        ZoneManifestStore.overrideMapId(tmp, mapIdOverride);
                        addFileEntry(zos, WorldGeoConfig.ARNIS_MANIFEST_FILE, tmp);
                    } finally {
                        Files.deleteIfExists(tmp);
                    }
                } else {
                    addFileEntry(zos, WorldGeoConfig.ARNIS_MANIFEST_FILE, manifest);
                }
            }
            Path levelDat = liveWorldDir.resolve("level.dat");
            if (Files.isRegularFile(levelDat)) {
                addFileEntry(zos, "level.dat", levelDat);
            }
            Path datapacks = liveWorldDir.resolve("datapacks");
            if (Files.isDirectory(datapacks)) {
                Files.walkFileTree(datapacks, new SimpleFileVisitor<>() {
                    @Override
                    public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                        if (attrs.size() <= MAX_DATAPACK_FILE_BYTES) {
                            String rel = "datapacks/" + datapacks.relativize(file).toString().replace('\\', '/');
                            addFileEntry(zos, rel, file);
                        }
                        return FileVisitResult.CONTINUE;
                    }
                });
            }
        }
        byte[] bytes = baos.toByteArray();
        if (bytes.length > MAX_STAGING_ZIP_BYTES) {
            throw new IOException("Staging input bundle too large: " + bytes.length + " bytes");
        }
        return bytes;
    }

    public static void packGeneratedResult(
            Path stagingWorldDir,
            WorldGeoConfig.BlockBounds newArea,
            Path outZipFile
    ) throws IOException {
        int minCx = newArea != null ? Math.floorDiv(newArea.minX(), 16) : Integer.MIN_VALUE;
        int maxCx = newArea != null ? Math.floorDiv(newArea.maxX(), 16) : Integer.MAX_VALUE;
        int minCz = newArea != null ? Math.floorDiv(newArea.minZ(), 16) : Integer.MIN_VALUE;
        int maxCz = newArea != null ? Math.floorDiv(newArea.maxZ(), 16) : Integer.MAX_VALUE;

        try (OutputStream fos = new BufferedOutputStream(Files.newOutputStream(outZipFile), 65536);
             ZipOutputStream zos = new ZipOutputStream(fos)) {
            // Anvil .mca chunks and map_*.dat files are already Zlib/Gzip compressed;
            // level 0 avoids wasting seconds of CPU re-deflating incompressible data.
            zos.setLevel(Deflater.NO_COMPRESSION);

            Path manifest = stagingWorldDir.resolve(WorldGeoConfig.ARNIS_MANIFEST_FILE);
            if (Files.isRegularFile(manifest)) {
                addFileEntry(zos, WorldGeoConfig.ARNIS_MANIFEST_FILE, manifest);
            }

            packFilteredRegions(zos, ArnisProcessRunner.resolveRegionDir(stagingWorldDir), "region/", minCx, maxCx, minCz, maxCz);
            packFilteredRegions(zos, ArnisProcessRunner.resolveEntitiesDir(stagingWorldDir), "entities/", minCx, maxCx, minCz, maxCz);

            Path dataDir = stagingWorldDir.resolve("data");
            if (Files.isDirectory(dataDir)) {
                try (DirectoryStream<Path> stream = Files.newDirectoryStream(dataDir, "map_*.dat")) {
                    for (Path mapFile : stream) {
                        if (Files.isRegularFile(mapFile)) {
                            addFileEntry(zos, "data/" + mapFile.getFileName(), mapFile);
                        }
                    }
                }
                Path modernMapsDir = dataDir.resolve("minecraft").resolve("maps");
                if (Files.isDirectory(modernMapsDir)) {
                    try (DirectoryStream<Path> stream = Files.newDirectoryStream(modernMapsDir, "*.dat")) {
                        for (Path mapFile : stream) {
                            if (Files.isRegularFile(mapFile)) {
                                addFileEntry(zos, "data/minecraft/maps/" + mapFile.getFileName(), mapFile);
                            }
                        }
                    }
                }
            }
        }
    }

    private static void packFilteredRegions(
            ZipOutputStream zos, Path dir, String prefix, int minCx, int maxCx, int minCz, int maxCz
    ) throws IOException {
        if (!Files.isDirectory(dir)) return;
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir, "r.*.*.mca")) {
            for (Path mca : stream) {
                Matcher m = REGION_FILE_PATTERN.matcher(mca.getFileName().toString());
                if (!m.matches()) continue;
                int rx = Integer.parseInt(m.group(1));
                int rz = Integer.parseInt(m.group(2));
                int rMinCx = rx << 5;
                int rMaxCx = rMinCx + 31;
                int rMinCz = rz << 5;
                int rMaxCz = rMinCz + 31;
                if (rMaxCx < minCx || rMinCx > maxCx || rMaxCz < minCz || rMinCz > maxCz) {
                    continue;
                }
                addFileEntry(zos, prefix + mca.getFileName(), mca);
            }
        }
    }

    public static void unpackBytes(byte[] zipBytes, Path targetDir) throws IOException {
        if (zipBytes == null || zipBytes.length == 0) {
            Files.createDirectories(targetDir);
            return;
        }
        try (InputStream in = new ByteArrayInputStream(zipBytes)) {
            unpackStream(in, targetDir, MAX_UNPACK_INPUT_BYTES, MAX_UNPACK_INPUT_ENTRIES);
        }
    }

    public static void unpackFile(Path zipFile, Path targetDir) throws IOException {
        try (InputStream in = new BufferedInputStream(Files.newInputStream(zipFile), 65536)) {
            unpackStream(in, targetDir, MAX_UNPACK_RESULT_BYTES, MAX_UNPACK_RESULT_ENTRIES);
        }
    }

    static void unpackStream(InputStream in, Path targetDir, long maxTotalBytes, int maxEntries) throws IOException {
        Path normTarget = targetDir.toAbsolutePath().normalize();
        Files.createDirectories(normTarget);
        byte[] buf = new byte[65536];
        long totalBytes = 0L;
        int entryCount = 0;
        try (ZipInputStream zis = new ZipInputStream(in)) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (++entryCount > maxEntries) {
                    throw new IOException("Zip archive exceeds maximum entry count (" + maxEntries + ")");
                }
                if (entry.isDirectory()) continue;
                Path out = normTarget.resolve(entry.getName()).normalize();
                if (!out.startsWith(normTarget)) {
                    throw new IOException("Blocked unsafe zip entry: " + entry.getName());
                }
                Files.createDirectories(out.getParent());
                try (OutputStream fos = new BufferedOutputStream(Files.newOutputStream(out), 65536)) {
                    int n;
                    while ((n = zis.read(buf)) > 0) {
                        totalBytes += n;
                        if (totalBytes > maxTotalBytes) {
                            throw new IOException("Zip archive exceeds maximum unpacked size (" + maxTotalBytes + " bytes)");
                        }
                        fos.write(buf, 0, n);
                    }
                } catch (IOException e) {
                    try {
                        Files.deleteIfExists(out);
                    } catch (IOException ignored) {}
                    throw e;
                }
                zis.closeEntry();
            }
        }
    }

    private static void addFileEntry(ZipOutputStream zos, String entryName, Path file) throws IOException {
        zos.putNextEntry(new ZipEntry(entryName));
        Files.copy(file, zos);
        zos.closeEntry();
    }
}
