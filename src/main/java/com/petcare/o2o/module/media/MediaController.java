package com.petcare.o2o.module.media;

import com.petcare.o2o.common.security.UserPrincipal;
import com.petcare.o2o.module.media.MediaDtos.MediaUploadConfigDto;
import com.petcare.o2o.module.media.MediaDtos.PresignUploadRequest;
import com.petcare.o2o.module.media.MediaDtos.PresignUploadResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/media")
@PreAuthorize("hasAnyRole('CUSTOMER', 'STAFF', 'ADMIN')")
@Tag(name = "User Media (Cloudflare R2)", description = "Presigned PUT URLs for chat and review image/video uploads (max 10MB)")
@SecurityRequirement(name = "bearerAuth")
public class MediaController {

    private final R2StorageService r2StorageService;

    public MediaController(R2StorageService r2StorageService) {
        this.r2StorageService = r2StorageService;
    }

    @GetMapping("/config")
    @Operation(summary = "Get upload limits and allowed image/video MIME types for chat and reviews")
    public MediaUploadConfigDto getConfig() {
        return r2StorageService.getUserMediaUploadConfig();
    }

    @PostMapping("/presign")
    @Operation(summary = "Issue a short-lived Cloudflare R2 Presigned PUT URL for chat or review media (up to 10MB)")
    public PresignUploadResponse createPresignedUpload(
        @RequestBody PresignUploadRequest request,
        @AuthenticationPrincipal UserPrincipal principal
    ) {
        return r2StorageService.createUserMediaPresignedUpload(request, principal.getRole(), principal.getId());
    }
}
