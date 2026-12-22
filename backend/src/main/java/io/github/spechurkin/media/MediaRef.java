package io.github.spechurkin.media;

/**
 * Structured media reference stored inside character documents instead of raw filesystem paths.
 */
public record MediaRef(
        String assetId,
        String sha256,
        String mimeType,
        String remoteUrl
) {

}
