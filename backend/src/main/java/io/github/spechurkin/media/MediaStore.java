package io.github.spechurkin.media;

import io.github.spechurkin.storage.StorageEngine;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Content-addressed local media store (SHA-256 blobs under media/blobs/).
 * Cache-first design keeps Stage 3 remoteUrl fetch cleanly isolated.
 */
public final class MediaStore {
    private static final long MAX_BYTES = 10L * 1024L * 1024L;
    private static final Map<String, String> MIME_TO_EXT = Map.of(
        "image/png", "png",
        "image/jpeg", "jpg",
        "image/jpg", "jpg",
        "image/webp", "webp",
        "image/gif", "gif",
        "image/svg+xml", "svg"
    );
    private static final byte[] PLACEHOLDER_SVG = """
        <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 240 300" width="240" height="300">
          <rect width="240" height="300" fill="#1e1b20"/>
          <rect x="10" y="10" width="220" height="280" fill="none" stroke="#6b1d28" stroke-width="2"/>
          <circle cx="120" cy="112" r="40" fill="#3a2f36"/>
          <path d="M52 248c6-48 36-74 68-74s62 26 68 74" fill="#3a2f36"/>
        </svg>
        """.getBytes(StandardCharsets.UTF_8);

    private final Path mediaRoot;
    private final Path blobsDir;
    private final StorageEngine storage;

    public record MediaContent(String mimeType, byte[] bytes, boolean placeholder) {}

    public MediaStore(Path blobsDir, StorageEngine storage) {
        this.blobsDir = blobsDir.toAbsolutePath().normalize();
        this.mediaRoot = this.blobsDir.getParent();
        this.storage = storage;
        try {
            Files.createDirectories(this.blobsDir);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to create media blobs directory: " + this.blobsDir, e);
        }
    }

    public MediaRef storeBytes(String mimeType, byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            throw new IllegalArgumentException("Portrait payload is empty");
        }
        if (bytes.length > MAX_BYTES) {
            throw new IllegalArgumentException("Portrait exceeds max allowed size of 10 MiB");
        }
        String normalizedMime = normalizeMime(mimeType);
        String ext = MIME_TO_EXT.get(normalizedMime);
        if (ext == null) {
            throw new IllegalArgumentException("Unsupported image MIME type: " + mimeType);
        }

        String sha256 = sha256Hex(bytes);
        Optional<StorageEngine.StoredMediaAsset> existing = storage.findMediaAssetBySha256(sha256);
        if (existing.isPresent()) {
            StorageEngine.StoredMediaAsset asset = existing.get();
            Path existingFile = resolveSafe(asset.localRelPath());
            if (!Files.exists(existingFile)) {
                writeBlob(existingFile, bytes);
            }
            return new MediaRef(asset.id(), asset.sha256(), asset.mimeType(), asset.remoteUrl());
        }

        String assetId = UUID.randomUUID().toString();
        String relPath = "blobs/" + sha256 + "." + ext;
        Path target = resolveSafe(relPath);
        writeBlob(target, bytes);

        String now = Instant.now().toString();
        storage.upsertMediaAsset(new StorageEngine.StoredMediaAsset(
            assetId, sha256, normalizedMime, bytes.length, relPath, null, "LOCAL", now, now
        ));
        return new MediaRef(assetId, sha256, normalizedMime, null);
    }

    public Optional<MediaRef> storeDataUri(String dataUri) {
        if (dataUri == null || !dataUri.startsWith("data:")) {
            return Optional.empty();
        }
        int comma = dataUri.indexOf(',');
        if (comma < 0) {
            return Optional.empty();
        }
        String meta = dataUri.substring(5, comma);
        if (!meta.endsWith(";base64")) {
            return Optional.empty();
        }
        String mimeType = meta.substring(0, meta.length() - ";base64".length());
        byte[] decoded = Base64.getDecoder().decode(dataUri.substring(comma + 1).replaceAll("\\s+", ""));
        return Optional.of(storeBytes(mimeType, decoded));
    }

    public Optional<String> toDataUri(String assetId) {
        if (assetId == null || assetId.isBlank()) {
            return Optional.empty();
        }
        MediaContent content = loadContent(assetId);
        if (content.placeholder()) {
            return Optional.empty();
        }
        String encoded = Base64.getEncoder().encodeToString(content.bytes());
        return Optional.of("data:" + content.mimeType() + ";base64," + encoded);
    }

    public MediaContent loadContent(String assetId) {
        if (assetId == null || assetId.isBlank()) {
            return placeholder();
        }
        Optional<StorageEngine.StoredMediaAsset> assetOpt = storage.findMediaAssetById(assetId);
        if (assetOpt.isEmpty() || assetOpt.get().localRelPath() == null) {
            return placeholder();
        }
        StorageEngine.StoredMediaAsset asset = assetOpt.get();
        Path file = resolveSafe(asset.localRelPath());
        if (!Files.isRegularFile(file)) {
            return placeholder();
        }
        try {
            return new MediaContent(asset.mimeType(), Files.readAllBytes(file), false);
        } catch (IOException e) {
            return placeholder();
        }
    }

    public static MediaContent placeholder() {
        return new MediaContent("image/svg+xml", PLACEHOLDER_SVG, true);
    }

    private Path resolveSafe(String relPath) {
        Path resolved = mediaRoot.resolve(relPath).normalize();
        if (!resolved.startsWith(blobsDir)) {
            throw new SecurityException("Invalid media path outside blobs directory: " + relPath);
        }
        return resolved;
    }

    private void writeBlob(Path target, byte[] bytes) {
        try {
            Files.createDirectories(target.getParent());
            Files.write(target, bytes);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to write media blob " + target.getFileName(), e);
        }
    }

    private static String normalizeMime(String mimeType) {
        if (mimeType == null) {
            return "";
        }
        String normalized = mimeType.trim().toLowerCase(java.util.Locale.ROOT);
        return "image/jpg".equals(normalized) ? "image/jpeg" : normalized;
    }

    private static String sha256Hex(byte[] bytes) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
