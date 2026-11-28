package com.earthgps.client;

import com.earthgps.EarthGpsContext;
import com.earthgps.arnis.ArnisProcessRunner;
import com.earthgps.arnis.ClientArnisWorker;
import com.earthgps.client.ui.ClientToastHud;
import com.earthgps.i18n.LangBundle;
import com.earthgps.net.ArnisPayloads;
import com.earthgps.net.HubActionPayload;
import com.earthgps.net.ToastNotifyPayload.Kind;
import com.earthgps.platform.EarthGpsServices;
import com.mojang.blaze3d.Blaze3D;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import java.lang.ref.WeakReference;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/** Client-only setup and local Arnis utilities: paths are always resolved locally. */
public final class ClientArnisSetup {
    private static final String ARNIS_RELEASES_URL = "https://github.com/louis-e/arnis/releases";
    private static volatile ClientArnisSetup instance;

    private final EarthGpsContext ctx;
    private WeakReference<ClientPacketListener> promptedConnection = new WeakReference<>(null);

    private ClientArnisSetup(EarthGpsContext ctx) { this.ctx = ctx; }

    public static void init(EarthGpsContext ctx) {
        ClientArnisSetup setup = new ClientArnisSetup(ctx);
        instance = setup;
        ctx.clientWorker().setAvailabilityListener(setup::onAvailability,
                () -> Minecraft.getInstance().getConnection(), task -> Minecraft.getInstance().execute(task));
    }

    public static int showSetupCommand() {
        ClientArnisSetup s = instance;
        return s != null ? s.showSetup() : 0;
    }

    public static int openFolderCommand() {
        ClientArnisSetup s = instance;
        return s != null ? s.openFolder() : 0;
    }

    public static int recheckCommand() {
        ClientArnisSetup s = instance;
        return s != null ? s.recheck() : 0;
    }

    public static boolean hasLocalArnis() {
        return resolvedExecutable() != null;
    }

    public static Path resolvedExecutable() {
        ClientArnisSetup s = instance;
        return s != null ? s.ctx.hostGenConfig().resolveExecutable() : null;
    }

    public static Path localArnisFolder() {
        ClientArnisSetup s = instance;
        if (s == null) return null;
        Path exe = s.ctx.hostGenConfig().resolveExecutable();
        if (exe != null && exe.getParent() != null) {
            return exe.getParent();
        }
        return s.localFolder();
    }

    public static void openLocalFolder() {
        ClientArnisSetup s = instance;
        if (s == null) return;
        Path folder = localArnisFolder();
        if (folder != null) {
            try {
                Files.createDirectories(folder);
                Blaze3D.openPath(folder);
            } catch (Exception e) {
                send(Kind.WARNING, s.text("open_failed", ChatFormatting.YELLOW));
            }
        }
    }

    public static void triggerRecheck() {
        ClientArnisSetup s = instance;
        if (s != null) {
            s.recheck();
            refreshHubOnServer();
        }
    }

    public static void browseAndSelectExecutable(Consumer<DropInstallResult> onDone) {
        ClientArnisSetup s = instance;
        if (s == null) return;
        Path initialDir = localArnisFolder();
        String defaultPath = initialDir != null ? (initialDir.toString() + java.io.File.separator) : "";
        boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        String filterName = windows ? "Arnis (arnis-windows.exe)" : null;
        String filterPattern = windows ? "exe" : null;

        NativeFileDialog.showOpenFile(defaultPath, filterName, filterPattern, picked -> {
            if (picked == null || picked.isBlank()) return;
            Thread.ofVirtual().name("earthgps-arnis-verify").start(() -> {
                Path selected = Path.of(picked.trim()).toAbsolutePath().normalize();
                DropInstallResult res = s.verifyAndBindPath(selected);
                Minecraft mc = Minecraft.getInstance();
                mc.execute(() -> {
                    if (res.ok()) {
                        s.ctx.clientWorker().recheck();
                        refreshHubOnServer();
                    }
                    if (onDone != null) onDone.accept(res);
                });
            });
        });
    }

    public record DropInstallResult(boolean ok, String messageKey, String version) {}

    public static void openDownloadPage() {
        Blaze3D.openUri(URI.create(ARNIS_RELEASES_URL));
    }

    public static void installDroppedFiles(List<Path> files, Consumer<DropInstallResult> onDone) {
        ClientArnisSetup s = instance;
        if (s == null || files == null || files.isEmpty()) return;
        Path candidate = pickArnisBinary(files);
        if (candidate == null) {
            onDone.accept(new DropInstallResult(false, "earthgps.bootstrap.drop_invalid", ""));
            return;
        }
        Thread.ofVirtual().name("earthgps-arnis-drop").start(() -> {
            DropInstallResult res = s.copyAndVerifyBinary(candidate);
            Minecraft mc = Minecraft.getInstance();
            mc.execute(() -> {
                if (res.ok()) {
                    s.ctx.clientWorker().recheck();
                    refreshHubOnServer();
                }
                onDone.accept(res);
            });
        });
    }

    private static void refreshHubOnServer() {
        EarthGpsServices.network().sendToServerIfSupported(HubActionPayload.simple(HubActionPayload.Action.REFRESH_HUB));
    }

    private DropInstallResult verifyAndBindPath(Path file) {
        try {
            if (!Files.isRegularFile(file)) {
                return new DropInstallResult(false, "earthgps.bootstrap.drop_invalid", "");
            }
            long size = Files.size(file);
            if (size < 512 * 1024L || size > 256L * 1024L * 1024L) {
                return new DropInstallResult(false, "earthgps.bootstrap.drop_invalid", "");
            }
            String version = ArnisProcessRunner.detectVersion(file);
            if (version.isBlank()) {
                return new DropInstallResult(false, "earthgps.bootstrap.drop_verify_failed", "");
            }
            ctx.hostGenConfig().setExecutablePath(file.toString());
            return new DropInstallResult(true, "earthgps.bootstrap.drop_ok", version);
        } catch (Exception e) {
            return new DropInstallResult(false, "earthgps.bootstrap.drop_invalid", "");
        }
    }

    private DropInstallResult copyAndVerifyBinary(Path src) {
        try {
            long size = Files.size(src);
            if (size < 512 * 1024L || size > 256L * 1024L * 1024L) {
                return new DropInstallResult(false, "earthgps.bootstrap.drop_invalid", "");
            }
            Path folder = localFolder();
            Files.createDirectories(folder);
            String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
            String targetName = os.contains("win") ? "arnis-windows.exe" : "arnis";
            Path dst = folder.resolve(targetName);
            Files.copy(src, dst, StandardCopyOption.REPLACE_EXISTING);
            if (!os.contains("win")) {
                dst.toFile().setExecutable(true, false);
            }
            String version = ArnisProcessRunner.detectVersion(dst);
            if (version.isBlank()) {
                return new DropInstallResult(false, "earthgps.bootstrap.drop_verify_failed", "");
            }
            ctx.hostGenConfig().setExecutablePath("");
            return new DropInstallResult(true, "earthgps.bootstrap.drop_ok", version);
        } catch (Exception e) {
            return new DropInstallResult(false, "earthgps.bootstrap.drop_copy_failed", "");
        }
    }

    private static Path pickArnisBinary(List<Path> files) {
        for (Path p : files) {
            if (p == null || !Files.isRegularFile(p)) continue;
            String name = p.getFileName().toString().toLowerCase(Locale.ROOT);
            if (name.startsWith("arnis") && (name.endsWith(".exe") || !name.contains("."))) {
                return p;
            }
        }
        return null;
    }

    private void onAvailability(ClientArnisWorker.ProbeResult result) {
        Minecraft minecraft = Minecraft.getInstance();
        ClientPacketListener connection = minecraft.getConnection();
        if (connection == null || connection != result.session() || minecraft.player == null) return;
        if (result.requested() && result.available()) {
            send(Kind.SUCCESS, text("ready", ChatFormatting.GRAY));
        } else if (!result.available() && (result.requested() || promptedConnection.get() != connection)) {
            promptedConnection = new WeakReference<>(connection);
            send(Kind.WARNING, text("missing", ChatFormatting.GRAY));
        }
    }

    private int showSetup() {
        Path folder = localFolder();
        send(Kind.INFO, ctx.messages().text(lang(), "earthgps.arnis.setup.path", ChatFormatting.WHITE, folder.toString()));
        return 1;
    }

    private int openFolder() {
        try {
            Path folder = localFolder();
            Files.createDirectories(folder);
            Blaze3D.openPath(folder);
            return 1;
        } catch (Exception e) {
            send(Kind.WARNING, text("open_failed", ChatFormatting.YELLOW));
            return 0;
        }
    }

    private int recheck() {
        if (!EarthGpsServices.network().canSendToServer(ArnisPayloads.WorkerHello.TYPE)) {
            send(Kind.WARNING, text("server_unavailable", ChatFormatting.GRAY));
            return 0;
        }
        send(Kind.INFO, text("checking", ChatFormatting.GRAY));
        ctx.clientWorker().recheck();
        return 1;
    }

    private Path localFolder() { return ctx.hostGenConfig().defaultArnisDir().toAbsolutePath().normalize(); }

    private String lang() { return LangBundle.normalizeLang(Minecraft.getInstance().options.languageCode); }

    private MutableComponent text(String key, ChatFormatting color) {
        return ctx.messages().text(lang(), "earthgps.arnis.setup." + key, color);
    }

    private static void send(Kind kind, Component message) {
        if (message == null) return;
        ClientToastHud.pushLocal(kind, "arnis_setup", message.getString(), "", 3600);
    }
}
