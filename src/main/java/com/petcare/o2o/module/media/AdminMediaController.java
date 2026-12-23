package com.petcare.o2o.module.media;

import com.petcare.o2o.module.media.MediaDtos.MediaUploadConfigDto;
import com.petcare.o2o.module.media.MediaDtos.PresignUploadRequest;
import com.petcare.o2o.module.media.MediaDtos.PresignUploadResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/media")
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Admin Media (Cloudflare R2)", description = "Presigned PUT URL generation for direct Cloudflare R2 image uploads")
@SecurityRequirement(name = "bearerAuth")
public class AdminMediaController {

    private final R2StorageService r2StorageService;

    public AdminMediaController(R2StorageService r2StorageService) {
        this.r2StorageService = r2StorageService;
    }

    @GetMapping("/config")
    @Operation(summary = "Get Cloudflare R2 upload limits and status")
    public MediaUploadConfigDto getConfig() {
        return r2StorageService.getUploadConfig();
    }

    @PostMapping("/presign")
    @Operation(summary = "Validate image metadata and issue a short-lived Cloudflare R2 Presigned PUT URL + Object Key")
    public PresignUploadResponse createPresignedUpload(@RequestBody PresignUploadRequest request) {
        return r2StorageService.createPresignedUpload(request);
    }
}
