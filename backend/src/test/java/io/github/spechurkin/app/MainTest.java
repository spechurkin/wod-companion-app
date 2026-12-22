package io.github.spechurkin.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class MainTest {

    @Test
    void prefersExplicitFrontendDirectory(@TempDir Path tempDir) throws IOException {
        Path explicit = tempDir.resolve("custom-frontend");
        Files.createDirectories(explicit);
        Files.writeString(explicit.resolve("index.html"), "<!doctype html>");

        Path jpackageApp = tempDir.resolve("app");
        Files.createDirectories(jpackageApp.resolve("frontend"));
        Path jar = Files.createFile(jpackageApp.resolve("backend-0.1.0.jar"));
        Files.writeString(jpackageApp.resolve("frontend").resolve("index.html"), "<!doctype html>");

        Path resolved = Main.resolveFrontendDist(explicit.toString(), jar, tempDir);
        assertEquals(explicit.toAbsolutePath().normalize(), resolved);
    }

    @Test
    void resolvesJpackageSiblingFrontend(@TempDir Path tempDir) throws IOException {
        Path appDir = tempDir.resolve("app");
        Path frontend = appDir.resolve("frontend");
        Files.createDirectories(frontend);
        Files.writeString(frontend.resolve("index.html"), "<!doctype html>");
        Path jar = Files.createFile(appDir.resolve("backend-0.1.0.jar"));

        Path resolved = Main.resolveFrontendDist(null, jar, tempDir);
        assertEquals(frontend.toAbsolutePath().normalize(), resolved);
    }

    @Test
    void resolvesInstallDistParentFrontend(@TempDir Path tempDir) throws IOException {
        Path libDir = tempDir.resolve("lib");
        Path frontend = tempDir.resolve("frontend");
        Files.createDirectories(libDir);
        Files.createDirectories(frontend);
        Files.writeString(frontend.resolve("index.html"), "<!doctype html>");
        Path jar = Files.createFile(libDir.resolve("backend-0.1.0.jar"));

        Path resolved = Main.resolveFrontendDist(null, jar, tempDir);
        assertEquals(frontend.toAbsolutePath().normalize(), resolved);
    }

    @Test
    void returnsNullWhenFrontendMissing(@TempDir Path tempDir) throws IOException {
        Path workDir = tempDir.resolve("work");
        Files.createDirectories(workDir);
        assertNull(Main.resolveFrontendDist("  ", null, workDir));
    }
}
