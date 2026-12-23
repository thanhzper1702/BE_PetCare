package com.petcare.o2o.module.media;

import java.util.List;
import java.util.Map;

public final class MediaDtos {

    private MediaDtos() {}

    public record PresignUploadRequest(
        String fileName,
        String contentType,
        Long fileSize,
        String folder
    ) {}

    public record PresignUploadResponse(
        String presignedUrl,
        String objectKey,
        String publicUrl,
        String method,
        Map<String, String> requiredHeaders,
        long expiresInSeconds
    ) {}

    public record MediaUploadConfigDto(
        boolean r2Enabled,
        long maxFileSizeBytes,
        long presignExpirationSeconds,
        List<String> allowedContentTypes,
        String publicBaseUrl
    ) {}
}
