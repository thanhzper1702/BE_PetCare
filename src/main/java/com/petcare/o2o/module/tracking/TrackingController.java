package com.petcare.o2o.module.tracking;

import com.petcare.o2o.common.security.UserPrincipal;
import com.petcare.o2o.common.util.IpUtils;
import com.petcare.o2o.module.tracking.TrackingDtos.TrackingBatchRequest;
import com.petcare.o2o.module.tracking.TrackingDtos.TrackingBatchResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/events")
@Tag(name = "Tracking Events", description = "First-party behavioral analytics and anti-fraud click ingestion")
public class TrackingController {

    private final TrackingService trackingService;

    public TrackingController(TrackingService trackingService) {
        this.trackingService = trackingService;
    }

    @PostMapping("/batch")
    @Operation(summary = "Ingest batched tracking events asynchronously/non-blocking (202 Accepted)")
    public ResponseEntity<TrackingBatchResponse> ingestBatch(
        @Valid @RequestBody TrackingBatchRequest request,
        @AuthenticationPrincipal UserPrincipal principal,
        HttpServletRequest httpRequest
    ) {
        UUID userId = principal != null ? principal.getId() : null;
        String ip = IpUtils.extractClientIp(httpRequest);
        String ua = IpUtils.extractUserAgent(httpRequest);

        TrackingBatchResponse response = trackingService.ingestBatch(request.events(), userId, ip, ua);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(response);
    }
}
