package io.github.spechurkin.app;

import io.github.spechurkin.bridge.KremaBridge;
import io.github.spechurkin.i18n.LocaleManager;
import io.github.spechurkin.interop.InteropCodec;
import io.github.spechurkin.media.MediaStore;
import io.github.spechurkin.storage.StorageEngine;
import io.github.spechurkin.systems.SystemRegistry;
import io.github.spechurkin.workspace.CharacterWorkspace;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;

public final class Main {
    private static final Logger LOG = LoggerFactory.getLogger(Main.class);
    private static final int DEFAULT_PORT = 4175;

    private Main() {}

    public static void main(String[] args) throws InterruptedException {
        AppPaths paths = AppPaths.defaultPaths();
        paths.ensureDirectories();

        int port = Integer.getInteger("wod.port", DEFAULT_PORT);
        Path frontendDist = resolveFrontendDist();

        StorageEngine storage = new StorageEngine(paths.databasePath());
        MediaStore mediaStore = new MediaStore(paths.mediaBlobsDir(), storage);
        LocaleManager locales = new LocaleManager(paths.localesDir());
        locales.startHotReload();
        SystemRegistry systems = new SystemRegistry();
        CharacterWorkspace workspace = new CharacterWorkspace(storage, systems);
        InteropCodec interop = new InteropCodec(systems, mediaStore);
        KremaBridge bridge = new KremaBridge(storage, systems, workspace, interop, locales, mediaStore);

        LocalHttpServer server = new LocalHttpServer(port, bridge, mediaStore, frontendDist);
        server.start();

        LOG.info("wod-v20-desktop backend listening on http://127.0.0.1:{}", server.port());
        LOG.info("App data directory: {}", paths.rootDir());

        CountDownLatch shutdown = new CountDownLatch(1);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            server.close();
            locales.close();
            storage.close();
            shutdown.countDown();
        }, "wod-shutdown"));
        shutdown.await();
    }

    private static Path resolveFrontendDist() {
        Path cwdDist = Path.of("frontend", "dist");
        if (Files.isDirectory(cwdDist)) {
            return cwdDist;
        }
        Path parentDist = Path.of("..", "frontend", "dist");
        if (Files.isDirectory(parentDist)) {
            return parentDist;
        }
        return null;
    }
}
