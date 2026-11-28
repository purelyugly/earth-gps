package com.earthgps.arnis;

import com.earthgps.config.WorldGeoConfig;
import com.earthgps.config.ZoneManifestStore;
import com.earthgps.net.ArnisPayloads;
import com.earthgps.platform.EarthGpsServices;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Supplier;

public final class ClientArnisWorker implements AutoCloseable {
    public record ProbeResult(boolean available, boolean requested, Object session) {}
    private static final Logger LOGGER = LoggerFactory.getLogger(ClientArnisWorker.class);
    private static final long PROGRESS_THROTTLE_MS = 250L;

    private static final class ClientJob {
        final UUID jobId;
        final AtomicReference<Process> process = new AtomicReference<>();
        final AtomicBoolean cancelled = new AtomicBoolean(false);
        volatile long lastProgressMs = 0L;
        volatile String currentPhase = "starting";
        volatile double lastPercent = 0.0;

        ClientJob(UUID jobId) {
            this.jobId = jobId;
        }
    }

    private final HostGenConfig hostConfig;
    private final ExecutorService executor;
    private final AtomicReference<ClientJob> activeJob = new AtomicReference<>();
    private volatile Consumer<ProbeResult> availabilityListener = result -> {};
    private volatile Supplier<Object> sessionSupplier = () -> this;
    private volatile Consumer<Runnable> replyExecutor = Runnable::run;

    public ClientArnisWorker(HostGenConfig hostConfig) {
        this.hostConfig = hostConfig;
        this.executor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "earthgps-client-arnis");
            t.setDaemon(true);
            return t;
        });
    }

    public void onProbe() {
        probe(false);
    }

    public void setAvailabilityListener(Consumer<ProbeResult> listener, Supplier<Object> sessionSupplier, Consumer<Runnable> replyExecutor) {
        availabilityListener = listener;
        this.sessionSupplier = sessionSupplier;
        this.replyExecutor = replyExecutor;
    }

    public void recheck() {
        probe(true);
    }

    private void probe(boolean requested) {
        Object session = sessionSupplier.get();
        executor.submit(() -> {
            Path exe = hostConfig.resolveExecutable();
            boolean available = exe != null;
            String version = available ? ArnisProcessRunner.detectVersion(exe) : "";
            replyExecutor.accept(() -> {
                if (session == null || sessionSupplier.get() != session) return;
                EarthGpsServices.network().sendToServer(new ArnisPayloads.WorkerHello(available, version));
                availabilityListener.accept(new ProbeResult(available, requested, session));
            });
        });
    }

    public void onStartJob(ArnisPayloads.StartRemoteJob payload) {
        Path exe = hostConfig.resolveExecutable();
        if (exe == null) {
            EarthGpsServices.network().sendToServer(new ArnisPayloads.RemoteJobError(payload.jobId(), "Arnis executable not found on client"));
            return;
        }

        ClientJob job = new ClientJob(payload.jobId());
        if (!activeJob.compareAndSet(null, job)) {
            EarthGpsServices.network().sendToServer(new ArnisPayloads.RemoteJobError(payload.jobId(), "Client worker already busy"));
            return;
        }

        executor.submit(() -> runRemoteJob(exe, payload, job));
    }

    public void onCancelJob(UUID jobId) {
        ClientJob job = activeJob.get();
        if (job != null && (jobId == null || job.jobId.equals(jobId))) {
            job.cancelled.set(true);
            Process p = job.process.get();
            if (p != null) {
                p.destroyForcibly();
            }
        }
    }

    @Override
    public void close() {
        onCancelJob(null);
        executor.shutdownNow();
    }

    private void runRemoteJob(Path exe, ArnisPayloads.StartRemoteJob payload, ClientJob job) {
        Path stagingRoot = null;
        Path outZip = null;
        try {
            stagingRoot = Files.createTempDirectory("earthgps-client-stage-");
            String worldName = "remote_" + payload.jobId().toString().substring(0, 8);
            Path stagingWorld = stagingRoot.resolve(worldName);
            StagingZipCodec.unpackBytes(payload.stagingZip(), stagingWorld);

            WorldTileGrid.GeoBBox bbox = parseBBox(payload.bboxArg());
            if (bbox == null) {
                sendError(job, "Invalid bbox: " + payload.bboxArg());
                return;
            }

            ArnisProcessRunner.RunResult result = ArnisProcessRunner.runArnis(
                    exe, stagingRoot, worldName, bbox, payload.settings(),
                    payload.timeoutSeconds(), job.process, job.cancelled,
                    ev -> handleArnisEvent(job, ev));

            if (result.cancelled() || job.cancelled.get()) {
                return;
            }
            if (!result.isSuccess()) {
                String reason = result.timedOut()
                        ? ("timeout (" + payload.timeoutSeconds() + "s)")
                        : (result.errorMessage() != null && !result.errorMessage().isBlank()
                            ? result.errorMessage() : ("exit code " + result.exitCode()));
                sendError(job, reason);
                return;
            }

            Path stagedManifest = stagingWorld.resolve(WorldGeoConfig.ARNIS_MANIFEST_FILE);
            WorldGeoConfig.BlockBounds newArea = Files.isRegularFile(stagedManifest)
                    ? ZoneManifestStore.extractLatestAreaBounds(stagedManifest)
                    : null;

            EarthGpsServices.network().sendToServer(new ArnisPayloads.RemoteJobProgress(job.jobId, "packing", 0));
            outZip = Files.createTempFile("earthgps-upload-", ".zip");
            StagingZipCodec.packGeneratedResult(stagingWorld, newArea, outZip);

            if (job.cancelled.get()) return;
            uploadZipFile(job, outZip, payload.uploadLimitKBps());
        } catch (Exception e) {
            if (!job.cancelled.get()) {
                LOGGER.error("Client Arnis job {} failed", job.jobId, e);
                sendError(job, e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());
            }
        } finally {
            activeJob.compareAndSet(job, null);
            ArnisProcessRunner.deleteQuietly(stagingRoot);
            if (outZip != null) {
                try { Files.deleteIfExists(outZip); } catch (Exception ignored) {}
            }
        }
    }

    private void uploadZipFile(ClientJob job, Path zipFile, int uploadLimitKBps) throws Exception {
        long fileSize = Files.size(zipFile);
        if (fileSize == 0) {
            sendError(job, "Empty generated archive");
            return;
        }
        int chunkSize = ArnisPayloads.MAX_C2S_CHUNK_BYTES;
        int totalChunks = (int) ((fileSize + chunkSize - 1) / chunkSize);
        long bytesPerSec = Math.max(128L, uploadLimitKBps) * 1024L;
        long startNs = System.nanoTime();
        long sentBytes = 0L;
        long lastProgressMs = 0L;

        byte[] buffer = new byte[chunkSize];
        try (InputStream in = new java.io.BufferedInputStream(Files.newInputStream(zipFile), 65536)) {
            for (int seq = 0; seq < totalChunks; seq++) {
                if (job.cancelled.get()) return;

                int read = readFully(in, buffer);
                if (read <= 0) break;
                byte[] slice = (read == buffer.length) ? buffer.clone() : Arrays.copyOf(buffer, read);

                EarthGpsServices.network().sendToServer(new ArnisPayloads.RemoteJobChunk(job.jobId, seq, totalChunks, slice));
                sentBytes += read;

                long nowMs = System.currentTimeMillis();
                if (nowMs - lastProgressMs >= PROGRESS_THROTTLE_MS || seq == totalChunks - 1) {
                    lastProgressMs = nowMs;
                    int pct = Math.min(100, (int) Math.round(((seq + 1) * 100.0) / totalChunks));
                    EarthGpsServices.network().sendToServer(new ArnisPayloads.RemoteJobProgress(job.jobId, "uploading", pct));
                }

                long expectedNs = (sentBytes * 1_000_000_000L) / bytesPerSec;
                long aheadNs = expectedNs - (System.nanoTime() - startNs);
                if (aheadNs > 2_000_000L) {
                    java.util.concurrent.locks.LockSupport.parkNanos(Math.min(aheadNs, 250_000_000L));
                }
            }
        }
    }

    private void handleArnisEvent(ClientJob job, ArnisProgressParser.Event ev) {
        if (ev instanceof ArnisProgressParser.Phase phase) {
            if (!phase.name().isBlank()) job.currentPhase = phase.name();
            if (phase.progress() != null) job.lastPercent = phase.progress();
        } else if (ev instanceof ArnisProgressParser.Progress prog) {
            job.lastPercent = prog.progress();
        } else {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - job.lastProgressMs < PROGRESS_THROTTLE_MS) return;
        job.lastProgressMs = now;
        int pct = Math.clamp((int) Math.round(job.lastPercent), 0, 100);
        EarthGpsServices.network().sendToServer(new ArnisPayloads.RemoteJobProgress(job.jobId, job.currentPhase, pct));
    }

    private static void sendError(ClientJob job, String message) {
        EarthGpsServices.network().sendToServer(new ArnisPayloads.RemoteJobError(job.jobId, message));
    }

    private static int readFully(InputStream in, byte[] buf) throws Exception {
        int off = 0;
        while (off < buf.length) {
            int n = in.read(buf, off, buf.length - off);
            if (n < 0) break;
            off += n;
        }
        return off;
    }

    private static WorldTileGrid.GeoBBox parseBBox(String arg) {
        if (arg == null) return null;
        String[] parts = arg.split(",");
        if (parts.length != 4) return null;
        try {
            return new WorldTileGrid.GeoBBox(
                    Double.parseDouble(parts[0].trim()),
                    Double.parseDouble(parts[1].trim()),
                    Double.parseDouble(parts[2].trim()),
                    Double.parseDouble(parts[3].trim())
            );
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
