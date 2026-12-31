package com.petcare.o2o.module.media;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.petcare.o2o.module.media.MediaDtos.MediaAttachmentDto;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class MediaAttachmentCodec {

    private static final Logger log = LoggerFactory.getLogger(MediaAttachmentCodec.class);
    private static final TypeReference<List<MediaAttachmentDto>> LIST_TYPE = new TypeReference<>() {};

    private final ObjectMapper objectMapper;
    private final R2StorageService r2StorageService;

    public MediaAttachmentCodec(ObjectMapper objectMapper, R2StorageService r2StorageService) {
        this.objectMapper = objectMapper;
        this.r2StorageService = r2StorageService;
    }

    public String toJson(List<MediaAttachmentDto> items) {
        if (items == null || items.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(items);
        } catch (Exception ex) {
            log.warn("[Media] Không thể serialize media attachments JSON: {}", ex.getMessage());
            return null;
        }
    }

    public List<MediaAttachmentDto> fromJson(String rawJson) {
        if (rawJson == null || rawJson.isBlank()) {
            return List.of();
        }
        try {
            List<MediaAttachmentDto> parsed = objectMapper.readValue(rawJson, LIST_TYPE);
            if (parsed == null || parsed.isEmpty()) {
                return List.of();
            }
            return parsed.stream()
                .map(item -> {
                    String resolvedUrl = item.objectKey() != null && !item.objectKey().isBlank()
                        ? r2StorageService.resolvePublicMediaUrl(item.objectKey())
                        : item.url();
                    return new MediaAttachmentDto(
                        item.objectKey(),
                        resolvedUrl,
                        item.mediaType(),
                        item.contentType(),
                        item.fileName(),
                        item.fileSize()
                    );
                })
                .toList();
        } catch (Exception ex) {
            log.warn("[Media] Không thể parse media attachments JSON: {}", ex.getMessage());
            return List.of();
        }
    }
}
