package com.earthgps.arnis;

import com.earthgps.config.GeoZone;
import com.earthgps.config.ZoneManifestStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

public final class ArnisProcessRunner {
    private static final Logger LOGGER = LoggerFactory.getLogger(ArnisProcessRunner.class);

    public record RunResult(
            int exitCode,
            long chunks,
            double wallSeconds,
            String errorMessage,
            boolean timedOut,
            boolean cancelled
    ) {
        public boolean isSuccess() {
            return exitCode == 0 && !timedOut && !cancelled && (errorMessage == null || errorMessage.isBlank());
        }
    }

    private ArnisProcessRunner() {}

    public static String detectVersion(Path executable) {
        if (executable == null || !Files.isRegularFile(executable)) return "";
        Process p = null;
        try {
            ProcessBuilder pb = new ProcessBuilder(executable.toString(), "--version");
            pb.redirectErrorStream(true);
            p = pb.start();
            try {
                p.getOutputStream().close();
            } catch (IOException ignored) {}

            Process proc = p;
            AtomicReference<String> firstLine = new AtomicReference<>();
            Thread reader = new Thread(() -> {
                try (BufferedReader r = new BufferedReader(
                        new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
                    firstLine.set(r.readLine());
                } catch (IOException ignored) {}
            }, "earthgps-arnis-version");
            reader.setDaemon(true);
            reader.start();

            boolean finished = p.waitFor(5, TimeUnit.SECONDS);
            if (!finished) {
                p.destroyForcibly();
                p.waitFor(1, TimeUnit.SECONDS);
                reader.join(500L);
                return "";
            }
            reader.join(500L);
            String line = firstLine.get();
            return line != null ? line.trim() : "";
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            if (p != null) {
                p.destroyForcibly();
            }
            return "";
        } catch (Exception e) {
            return "";
        }
    }

    public static Path prepareStagingWorld(
            Path liveWorldDir,
            GeoZone existingZone,
            String stagingWorldName,
            Path stagingRoot,
            Integer mapIdOverride
    ) throws IOException {
        Path stagingWorld = stagingRoot.resolve(stagingWorldName);
        Files.createDirectories(stagingWorld);

        if (existingZone != null) {
            Path srcManifest = ZoneManifestStore.manifestPathForZone(liveWorldDir, existingZone.id());
            if (Files.isRegularFile(srcManifest)) {
                Path dstManifest = stagingWorld.resolve("arnis_one_world.json");
                Files.copy(srcManifest, dstManifest, StandardCopyOption.REPLACE_EXISTING);
                if (mapIdOverride != null && mapIdOverride > 0) {
                    ZoneManifestStore.overrideMapId(dstManifest, mapIdOverride);
                }
            }
            Path levelDat = liveWorldDir.resolve("level.dat");
            if (Files.isRegularFile(levelDat)) {
                Files.copy(levelDat, stagingWorld.resolve("level.dat"), StandardCopyOption.REPLACE_EXISTING);
            }
            Path datapacks = liveWorldDir.resolve("datapacks");
            if (Files.isDirectory(datapacks)) {
                copyDirectory(datapacks, stagingWorld.resolve("datapacks"));
            }
        }
        return stagingWorld;
    }

    public static RunResult runArnis(
            Path executable,
            Path stagingRoot,
            String stagingWorldName,
            WorldTileGrid.GeoBBox bbox,
            ArnisGenSettings settings,
            int timeoutSeconds,
            AtomicReference<Process> processHandle,
            AtomicBoolean cancelFlag,
            Consumer<ArnisProgressParser.Event> onEvent
    ) throws IOException, InterruptedException {
        List<String> cmd = new ArrayList<>();
        cmd.add(executable.toString());
        cmd.add("--one-world");
        cmd.add("--world-name");
        cmd.add(stagingWorldName);
        cmd.add("--output-dir");
        cmd.add(stagingRoot.toString());
        cmd.add("--progress");
        cmd.add("json");
        cmd.add("--bake-lighting");
        cmd.add("--bbox");
        cmd.add(bbox.toArnisArg());
        ArnisGenSettings effective = settings != null ? settings : ArnisGenSettings.DEFAULT;
        cmd.addAll(effective.toCliArgs());

        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.redirectErrorStream(true);
        Process process = pb.start();
        processHandle.set(process);

        long[] chunks = {0L};
        double[] wallSeconds = {0.0};
        String[] errorMsg = {null};
        String[] stderrDetail = {null};

        Thread readerThread = new Thread(() -> {
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    ArnisProgressParser.Event ev = ArnisProgressParser.parseLine(line);
                    if (ev == null) {
                        String trimmed = line.trim();
                        if (trimmed.startsWith("Error:") || trimmed.startsWith("error:")) {
                            stderrDetail[0] = trimmed;
                            LOGGER.warn("Arnis stderr: {}", trimmed);
                        }
                        continue;
                    }
                    if (ev instanceof ArnisProgressParser.Done done) {
                        chunks[0] = done.chunks();
                        wallSeconds[0] = done.wallSeconds();
                    } else if (ev instanceof ArnisProgressParser.Error err) {
                        errorMsg[0] = err.message();
                    }
                    if (onEvent != null) {
                        onEvent.accept(ev);
                    }
                }
            } catch (IOException ignored) {
            }
        }, "earthgps-arnis-stdout");
        readerThread.setDaemon(true);
        readerThread.start();

        boolean finished;
        try {
            finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                process.waitFor(5, TimeUnit.SECONDS);
            }
        } finally {
            processHandle.compareAndSet(process, null);
        }

        readerThread.join(2000L);
        boolean cancelled = cancelFlag.get();
        int exitCode = finished ? process.exitValue() : -1;
        String finalError = stderrDetail[0] != null ? stderrDetail[0] : errorMsg[0];
        return new RunResult(exitCode, chunks[0], wallSeconds[0], finalError, !finished && !cancelled, cancelled);
    }

    public static Path resolveRegionDir(Path worldDir) {
        Path modern = worldDir.resolve("dimensions").resolve("minecraft").resolve("overworld").resolve("region");
        return Files.isDirectory(modern) ? modern : worldDir.resolve("region");
    }

    public static Path resolveEntitiesDir(Path worldDir) {
        Path modern = worldDir.resolve("dimensions").resolve("minecraft").resolve("overworld").resolve("entities");
        return Files.isDirectory(modern) ? modern : worldDir.resolve("entities");
    }

    public static void deleteQuietly(Path root) {
        if (root == null || !Files.exists(root)) return;
        try {
            Files.walkFileTree(root, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    try {
                        Files.deleteIfExists(file);
                    } catch (IOException ignored) {
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult postVisitDirectory(Path dir, IOException exc) {
                    try {
                        Files.deleteIfExists(dir);
                    } catch (IOException ignored) {
                    }
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            LOGGER.warn("Failed to clean staging dir {}: {}", root, e.getMessage());
        }
    }

    private static void copyDirectory(Path src, Path dst) throws IOException {
        Files.walkFileTree(src, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                Files.createDirectories(dst.resolve(src.relativize(dir)));
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.copy(file, dst.resolve(src.relativize(file)), StandardCopyOption.REPLACE_EXISTING);
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
