package io.github.spechurkin.app;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.github.spechurkin.bridge.KremaBridge;
import io.github.spechurkin.media.MediaStore;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.Phaser;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Localhost-only HTTP/JSON-RPC + SSE transport mirroring the Krema IPC contract. Bound strictly to
 * 127.0.0.1 for local desktop execution.
 */
public final class LocalHttpServer implements AutoCloseable {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Map<String, String> CONTENT_TYPES = Map.of(
            ".html", "text/html; charset=utf-8",
            ".js", "application/javascript; charset=utf-8",
            ".css", "text/css; charset=utf-8",
            ".json", "application/json; charset=utf-8",
            ".svg", "image/svg+xml",
            ".png", "image/png",
            ".jpg", "image/jpeg",
            ".webp", "image/webp",
            ".woff2", "font/woff2"
    );

    private final HttpServer server;
    private final KremaBridge bridge;
    private final MediaStore mediaStore;
    private final Path staticDir;
    private final Phaser activeCommands = new Phaser(1);
    private final AtomicBoolean closing = new AtomicBoolean();

    public LocalHttpServer(int port, KremaBridge bridge, MediaStore mediaStore, Path staticDir) {
        this.bridge = bridge;
        this.mediaStore = mediaStore;
        this.staticDir = staticDir != null ? staticDir.toAbsolutePath().normalize() : null;
        try {
            this.server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to bind local server on 127.0.0.1:" + port, e);
        }
        this.server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        this.server.createContext("/api/command", this::handleCommand);
        this.server.createContext("/api/events", this::handleEvents);
        this.server.createContext("/media/", this::handleMedia);
        this.server.createContext("/", this::handleStatic);
    }

    public void start() {
        server.start();
    }

    public int port() {
        return server.getAddress().getPort();
    }

    private void handleCommand(HttpExchange ex) throws IOException {
        if (allowOrigin(ex)) {
            return;
        }
        addCorsHeaders(ex);
        if ("OPTIONS".equalsIgnoreCase(ex.getRequestMethod())) {
            ex.sendResponseHeaders(204, -1);
            return;
        }
        if (!"POST".equalsIgnoreCase(ex.getRequestMethod())) {
            sendJson(ex, 405, Map.of("error", "Method not allowed"));
            return;
        }
        try {
            JsonNode envelope = MAPPER.readTree(ex.getRequestBody());
            if (envelope == null || !envelope.isObject()) {
                throw new IllegalArgumentException("Invalid JSON request");
            }
            String command = envelope.path("command").asText("");
            JsonNode payload = envelope.has("payload") && envelope.get("payload").isObject()
                    ? envelope.get("payload")
                    : MAPPER.createObjectNode();
            if (closing.get()) {
                sendJson(ex, 503, Map.of("ok", false, "error", "Server is closing"));
                return;
            }
            activeCommands.register();
            try {
                if (closing.get()) {
                    sendJson(ex, 503, Map.of("ok", false, "error", "Server is closing"));
                    return;
                }
                Object result = bridge.dispatch(command, payload);
                sendJson(ex, 200, Map.of("ok", true, "data", result));
            } finally {
                activeCommands.arriveAndDeregister();
            }
        } catch (JsonProcessingException e) {
            sendJson(ex, 400, Map.of("ok", false, "error", "Invalid JSON request"));
        } catch (IllegalArgumentException e) {
            sendJson(ex, 400, Map.of("ok", false, "error",
                    e.getMessage() == null ? "Invalid request" : e.getMessage()));
        } catch (Exception e) {
            sendJson(ex, 500, Map.of("ok", false, "error", "Internal server error"));
        }
    }

    private void handleEvents(HttpExchange ex) throws IOException {
        if (allowOrigin(ex)) {
            return;
        }
        addCorsHeaders(ex);
        ex.getResponseHeaders().set("Content-Type", "text/event-stream; charset=utf-8");
        ex.getResponseHeaders().set("Cache-Control", "no-cache");
        ex.getResponseHeaders().set("Connection", "keep-alive");
        ex.sendResponseHeaders(200, 0);

        OutputStream out = ex.getResponseBody();
        KremaBridge.EventSink sink = event -> {
            try {
                String json = MAPPER.writeValueAsString(event);
                byte[] frame = ("data: " + json + "\n\n").getBytes(StandardCharsets.UTF_8);
                synchronized (out) {
                    out.write(frame);
                    out.flush();
                }
            } catch (IOException ignored) {
                // Client disconnected; handled below.
            }
        };
        bridge.addEventSink(sink);
        try {
            byte[] ping = ": connected\n\n".getBytes(StandardCharsets.UTF_8);
            synchronized (out) {
                out.write(ping);
                out.flush();
            }
            while (!Thread.currentThread().isInterrupted()) {
                Thread.sleep(25_000);
                synchronized (out) {
                    out.write(": keepalive\n\n".getBytes(StandardCharsets.UTF_8));
                    out.flush();
                }
            }
        } catch (Exception ignored) {
            // Stream closed.
        } finally {
            bridge.removeEventSink(sink);
            try {
                out.close();
            } catch (IOException ignored) {
            }
        }
    }

    private void handleMedia(HttpExchange ex) throws IOException {
        if (allowOrigin(ex)) {
            return;
        }
        addCorsHeaders(ex);
        String path = ex.getRequestURI().getPath();
        String assetId = path.substring("/media/".length());
        MediaStore.MediaContent content = mediaStore.loadContent(assetId);
        ex.getResponseHeaders().set("Cache-Control", "no-store");
        if (content.placeholder() && !"placeholder".equals(assetId)) {
            ex.sendResponseHeaders(404, -1);
            ex.close();
            return;
        }
        ex.getResponseHeaders().set("Content-Type", content.mimeType());
        if ("image/svg+xml".equals(content.mimeType())) {
            ex.getResponseHeaders().set("Content-Security-Policy",
                    "default-src 'none'; img-src data:; font-src data:; "
                            + "style-src 'unsafe-inline'; sandbox");
        }
        ex.sendResponseHeaders(200, content.bytes().length);
        try (OutputStream out = ex.getResponseBody()) {
            out.write(content.bytes());
        }
    }

    private void handleStatic(HttpExchange ex) throws IOException {
        if (staticDir == null || !Files.isDirectory(staticDir)) {
            sendJson(ex, 200, Map.of("status", "ok", "service", "wod-companion-app-backend"));
            return;
        }
        String reqPath = ex.getRequestURI().getPath();
        String relative = "/".equals(reqPath) ? "index.html" : reqPath.replaceFirst("^/+", "");
        Path resolved = staticDir.resolve(relative).normalize();
        if (!resolved.startsWith(staticDir) || !Files.isRegularFile(resolved)) {
            if (relative.startsWith("assets/")) {
                sendJson(ex, 404, Map.of("error", "Not found"));
                return;
            }
            resolved = staticDir.resolve("index.html");
        }
        if (!Files.isRegularFile(resolved)) {
            sendJson(ex, 404, Map.of("error", "Not found"));
            return;
        }
        String name = resolved.getFileName().toString();
        String ext = name.contains(".") ? name.substring(name.lastIndexOf('.')) : "";
        if (".html".equalsIgnoreCase(ext)) {
            ex.getResponseHeaders().set("Cache-Control", "no-store");
        }
        ex.getResponseHeaders()
                .set("Content-Type", CONTENT_TYPES.getOrDefault(ext, "application/octet-stream"));
        byte[] bytes = Files.readAllBytes(resolved);
        ex.sendResponseHeaders(200, bytes.length);
        try (OutputStream out = ex.getResponseBody()) {
            out.write(bytes);
        }
    }

    private boolean allowOrigin(HttpExchange ex) throws IOException {
        String origin = ex.getRequestHeaders().getFirst("Origin");
        if (origin == null || origin.equals("http://127.0.0.1:" + port())
                || origin.equals("http://localhost:" + port())
                || origin.equals("http://127.0.0.1:5173")
                || origin.equals("http://localhost:5173")) {
            return false;
        }
        sendJson(ex, 403, Map.of("error", "Forbidden"));
        return true;
    }

    private void addCorsHeaders(HttpExchange ex) {
        String origin = ex.getRequestHeaders().getFirst("Origin");
        if (origin != null) {
            ex.getResponseHeaders().set("Access-Control-Allow-Origin", origin);
            ex.getResponseHeaders().set("Vary", "Origin");
        }
        ex.getResponseHeaders().set("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
        ex.getResponseHeaders().set("Access-Control-Allow-Headers", "Content-Type");
    }

    private void sendJson(HttpExchange ex, int status, Object body) throws IOException {
        byte[] bytes = MAPPER.writeValueAsBytes(body);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = ex.getResponseBody()) {
            out.write(bytes);
        }
    }

    @Override
    public synchronized void close() {
        if (closing.compareAndSet(false, true)) {
            server.stop(0);
            activeCommands.arriveAndAwaitAdvance();
        }
    }
}
