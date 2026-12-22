package io.github.spechurkin.media;

import io.github.spechurkin.storage.StorageEngine;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Content-addressed local media store (SHA-256 blobs under media/blobs/). Cache-first design keeps
 * Stage 3 remoteUrl fetch cleanly isolated.
 */
public final class MediaStore {

    private static final long MAX_BYTES = 10L * 1024L * 1024L;
    private static final int MAX_BASE64_CHARS = (int) (4 * ((MAX_BYTES + 2) / 3));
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
              <rect x="10" y="10" width="220" height="280" fill="none"
                    stroke="#6b1d28" stroke-width="2"/>
              <circle cx="120" cy="112" r="40" fill="#3a2f36"/>
              <path d="M52 248c6-48 36-74 68-74s62 26 68 74" fill="#3a2f36"/>
            </svg>
            """.getBytes(StandardCharsets.UTF_8);

    private final Path mediaRoot;
    private final Path blobsDir;
    private final StorageEngine storage;

    public MediaStore(Path blobsDir, StorageEngine storage) {
        this.blobsDir = blobsDir.toAbsolutePath().normalize();
        this.mediaRoot = this.blobsDir.getParent();
        this.storage = storage;
        try {
            Files.createDirectories(this.blobsDir);
        } catch (IOException e) {
            throw new IllegalStateException(
                    "Failed to create media blobs directory: " + this.blobsDir, e);
        }
    }

    public static MediaContent placeholder() {
        return new MediaContent("image/svg+xml", PLACEHOLDER_SVG, true);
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

    private static byte[] decodeBase64(String data, boolean percentEncoded) {
        if (data == null) {
            throw new IllegalArgumentException("Portrait payload is empty");
        }
        StringBuilder compact = new StringBuilder(Math.min(data.length(), MAX_BASE64_CHARS));
        for (int i = 0; i < data.length(); i++) {
            char character = data.charAt(i);
            if (percentEncoded && character == '%') {
                if (i + 2 >= data.length()) {
                    throw new IllegalArgumentException(
                            "Invalid percent encoding in portrait data URI");
                }
                int high = Character.digit(data.charAt(i + 1), 16);
                int low = Character.digit(data.charAt(i + 2), 16);
                if (high < 0 || low < 0) {
                    throw new IllegalArgumentException(
                            "Invalid percent encoding in portrait data URI");
                }
                character = (char) ((high << 4) | low);
                i += 2;
            }
            if (Character.isWhitespace(character)) {
                continue;
            }
            if (compact.length() == MAX_BASE64_CHARS) {
                throw new IllegalArgumentException("Portrait exceeds max allowed size of 10 MiB");
            }
            compact.append(character);
        }
        return Base64.getDecoder().decode(compact.toString());
    }

    private static byte[] decodeDataUriBytes(String data) {
        if (data.length() > MAX_BYTES * 3) {
            throw new IllegalArgumentException("Portrait exceeds max allowed size of 10 MiB");
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int start = 0;
        for (int i = 0; i < data.length(); ) {
            if (data.charAt(i) != '%') {
                i += Character.charCount(data.codePointAt(i));
                continue;
            }
            out.writeBytes(data.substring(start, i).getBytes(StandardCharsets.UTF_8));
            if (i + 2 >= data.length()) {
                throw new IllegalArgumentException("Invalid percent encoding in portrait data URI");
            }
            int high = Character.digit(data.charAt(i + 1), 16);
            int low = Character.digit(data.charAt(i + 2), 16);
            if (high < 0 || low < 0) {
                throw new IllegalArgumentException("Invalid percent encoding in portrait data URI");
            }
            out.write((high << 4) | low);
            if (out.size() > MAX_BYTES) {
                throw new IllegalArgumentException("Portrait exceeds max allowed size of 10 MiB");
            }
            i += 3;
            start = i;
        }
        out.writeBytes(data.substring(start).getBytes(StandardCharsets.UTF_8));
        if (out.size() > MAX_BYTES) {
            throw new IllegalArgumentException("Portrait exceeds max allowed size of 10 MiB");
        }
        return out.toByteArray();
    }

    public synchronized MediaRef storeBytes(String mimeType, byte[] bytes) {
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
            if (!hasContent(existingFile, bytes)) {
                writeBlob(existingFile, bytes);
            }
            return new MediaRef(asset.id(), asset.sha256(), asset.mimeType(), asset.remoteUrl());
        }

        String assetId = UUID.randomUUID().toString();
        String relPath = "blobs/" + sha256 + "." + ext;
        String now = Instant.now().toString();
        StorageEngine.StoredMediaAsset registered = storage.registerMediaAsset(
                new StorageEngine.StoredMediaAsset(
                        assetId, sha256, normalizedMime, bytes.length, relPath, null, "LOCAL", now,
                        now
                ));
        Path registeredFile = resolveSafe(registered.localRelPath());
        if (!hasContent(registeredFile, bytes)) {
            writeBlob(registeredFile, bytes);
        }
        return new MediaRef(registered.id(), registered.sha256(), registered.mimeType(),
                registered.remoteUrl());
    }

    public Optional<MediaRef> storeDataUri(String dataUri) {
        if (dataUri == null || !dataUri.regionMatches(true, 0, "data:", 0, 5)) {
            return Optional.empty();
        }
        int comma = dataUri.indexOf(',');
        if (comma < 0) {
            return Optional.empty();
        }
        String meta = dataUri.substring(5, comma);
        String mimeType = meta.split(";", 2)[0];
        String data = dataUri.substring(comma + 1);
        boolean base64 = meta.toLowerCase(java.util.Locale.ROOT).endsWith(";base64");
        byte[] decoded = base64 ? decodeBase64(data, true)
                : decodeDataUriBytes(data);
        return Optional.of(storeBytes(mimeType, decoded));
    }

    public MediaRef storeBase64(String mimeType, String data) {
        return storeBytes(mimeType, decodeBase64(data, false));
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

    public Optional<MediaRef> findReference(String assetId, String expectedSha256) {
        if (assetId == null || assetId.isBlank() || expectedSha256 == null
                || expectedSha256.isBlank()) {
            return Optional.empty();
        }
        return storage.findMediaAssetById(assetId)
                .filter(asset -> expectedSha256.equals(asset.sha256()))
                .map(asset -> new MediaRef(asset.id(), asset.sha256(), asset.mimeType(),
                        asset.remoteUrl()));
    }

    public synchronized MediaContent loadContent(String assetId) {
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
        try (var input = Files.newInputStream(file)) {
            byte[] bytes = input.readNBytes((int) MAX_BYTES + 1);
            if (bytes.length == 0 || bytes.length > MAX_BYTES
                    || !sha256Hex(bytes).equals(asset.sha256())) {
                return placeholder();
            }
            return new MediaContent(asset.mimeType(), bytes, false);
        } catch (IOException e) {
            return placeholder();
        }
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
            Path temporary = Files.createTempFile(target.getParent(), "portrait-", ".tmp");
            try {
                Files.write(temporary, bytes);
                for (int attempt = 0; ; attempt++) {
                    try {
                        try {
                            Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE,
                                    StandardCopyOption.REPLACE_EXISTING);
                        } catch (AtomicMoveNotSupportedException e) {
                            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
                        }
                        break;
                    } catch (AccessDeniedException e) {
                        if (hasContent(target, bytes)) {
                            break;
                        }
                        if (attempt >= 49) {
                            throw e;
                        }
                        try {
                            Thread.sleep(20);
                        } catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                            throw new IOException("Interrupted while writing media blob",
                                    interrupted);
                        }
                    }
                }
            } finally {
                Files.deleteIfExists(temporary);
            }
        } catch (IOException e) {
            throw new IllegalStateException("Failed to write media blob " + target.getFileName(),
                    e);
        }
    }

    private boolean hasContent(Path file, byte[] bytes) {
        try {
            return Files.isRegularFile(file) && Files.size(file) == bytes.length
                    && Arrays.equals(Files.readAllBytes(file), bytes);
        } catch (IOException e) {
            return false;
        }
    }

    public record MediaContent(String mimeType, byte[] bytes, boolean placeholder) {

    }
}
