package io.github.spechurkin.app;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * Resolves application data directories in an OS-appropriate location.
 */
public record AppPaths(Path rootDir) {

    public AppPaths {
        rootDir = rootDir.toAbsolutePath().normalize();
    }

    public static AppPaths defaultPaths() {
        String override = System.getProperty("wod.appDataDir");
        if (override != null && !override.isBlank()) {
            return new AppPaths(Path.of(override));
        }
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        Path base;
        if (os.contains("win")) {
            String localAppData = System.getenv("LOCALAPPDATA");
            base = (localAppData != null && !localAppData.isBlank())
                    ? Path.of(localAppData)
                    : Path.of(System.getProperty("user.home"), "AppData", "Local");
        } else if (os.contains("mac")) {
            base = Path.of(System.getProperty("user.home"), "Library", "Application Support");
        } else {
            String xdg = System.getenv("XDG_DATA_HOME");
            base = (xdg != null && !xdg.isBlank())
                    ? Path.of(xdg)
                    : Path.of(System.getProperty("user.home"), ".local", "share");
        }
        return new AppPaths(base.resolve("wod-companion-app"));
    }

    public Path databasePath() {
        return rootDir.resolve("wod.sqlite");
    }

    public Path mediaBlobsDir() {
        return rootDir.resolve("media").resolve("blobs");
    }

    public Path localesDir() {
        return rootDir.resolve("locales");
    }

    public Path customSheetsDir() {
        return rootDir.resolve("custom-sheets");
    }

    public void ensureDirectories() {
        try {
            Files.createDirectories(rootDir);
            Files.createDirectories(mediaBlobsDir());
            Files.createDirectories(localesDir());
            Files.createDirectories(customSheetsDir());
        } catch (Exception e) {
            throw new IllegalStateException(
                    "Failed to initialize application directories at " + rootDir, e);
        }
    }
}
