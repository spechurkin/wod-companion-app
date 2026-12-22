package io.github.spechurkin.app;

import build.krema.core.Krema;
import build.krema.core.webview.WebViewCLibEngine;
import io.github.spechurkin.bridge.KremaBridge;
import io.github.spechurkin.i18n.LocaleManager;
import io.github.spechurkin.interop.InteropCodec;
import io.github.spechurkin.media.MediaStore;
import io.github.spechurkin.storage.StorageEngine;
import io.github.spechurkin.systems.SystemRegistry;
import io.github.spechurkin.workspace.CharacterWorkspace;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class Main {

    private static final Logger LOG = LoggerFactory.getLogger(Main.class);
    private static final int DEFAULT_PORT = 4175;

    private Main() {
    }

    public static void main(String[] args) throws InterruptedException {
        AppPaths paths = AppPaths.defaultPaths();
        paths.ensureDirectories();

        boolean serverOnly = Arrays.asList(args).contains("--server-only");
        int port = Integer.getInteger("wod.port", serverOnly ? DEFAULT_PORT : 0);
        Path frontendDist = resolveFrontendDist();
        if (!serverOnly && frontendDist == null) {
            throw new IllegalStateException(
                    "Frontend build not found; run npm run build in frontend");
        }

        StorageEngine storage = new StorageEngine(paths.databasePath());
        MediaStore mediaStore = new MediaStore(paths.mediaBlobsDir(), storage);
        LocaleManager locales = new LocaleManager(paths.localesDir());
        locales.startHotReload();
        SystemRegistry systems = new SystemRegistry();
        CharacterWorkspace workspace = new CharacterWorkspace(storage, systems);
        InteropCodec interop = new InteropCodec(systems, mediaStore);
        KremaBridge bridge = new KremaBridge(storage, systems, workspace, interop, locales,
                mediaStore);

        LocalHttpServer server = new LocalHttpServer(port, bridge, mediaStore, frontendDist);
        server.start();

        LOG.info("wod-v20-desktop backend listening on http://127.0.0.1:{}", server.port());
        LOG.info("App data directory: {}", paths.rootDir());

        CountDownLatch shutdown = new CountDownLatch(1);
        AtomicBoolean closed = new AtomicBoolean();
        Runnable close = () -> {
            if (closed.compareAndSet(false, true)) {
                server.close();
                locales.close();
                storage.close();
                shutdown.countDown();
            }
        };
        Runtime.getRuntime().addShutdownHook(new Thread(close, "wod-shutdown"));
        AtomicReference<WindowsCloseGuard> closeGuard = new AtomicReference<>();
        try {
            if (serverOnly) {
                shutdown.await();
            } else {
                Krema.app().title("World of Darkness V20").size(1280, 800).minSize(720, 540)
                        .noBuiltinApis().noBuiltinPlugins()
                        .events(events -> {
                            if (System.getProperty("os.name", "").toLowerCase(Locale.ROOT)
                                    .contains("win")) {
                                WindowsCloseGuard guard = new WindowsCloseGuard(
                                        WebViewCLibEngine.getActive());
                                closeGuard.set(guard);
                                bridge.setNativeCloseControl(guard);
                            }
                        })
                        .devUrl("http://127.0.0.1:" + server.port()).run();
            }
        } finally {
            if (closeGuard.get() != null) {
                closeGuard.get().close();
            }
            close.run();
        }
    }

    private static Path resolveFrontendDist() {
        try {
            Path location = Path.of(
                    Main.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            if (Files.isRegularFile(location)) {
                Path libraryDir = location.toAbsolutePath().getParent();
                if (libraryDir != null && libraryDir.getParent() != null) {
                    Path bundled = libraryDir.getParent().resolve("frontend");
                    if (Files.isRegularFile(bundled.resolve("index.html"))) {
                        return bundled;
                    }
                }
            }
        } catch (URISyntaxException | IllegalArgumentException | SecurityException e) {
            LOG.debug("Could not locate bundled frontend", e);
        }
        Path cwdDist = Path.of("frontend", "dist");
        if (Files.isRegularFile(cwdDist.resolve("index.html"))) {
            return cwdDist;
        }
        Path parentDist = Path.of("..", "frontend", "dist");
        if (Files.isRegularFile(parentDist.resolve("index.html"))) {
            return parentDist;
        }
        return null;
    }
}
