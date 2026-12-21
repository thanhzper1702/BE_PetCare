package com.petcare.o2o.module.tracking;

import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

public final class TrackingDtos {

    private TrackingDtos() {}

    public record TrackingBatchRequest(
        @NotEmpty(message = "Danh sách sự kiện không được để trống")
        @Size(max = 50, message = "Tối đa 50 sự kiện mỗi batch")
        @Valid List<TrackingEventInput> events
    ) {}

    public record TrackingEventInput(
        String eventId,
        @NotBlank(message = "eventName không được để trống") String eventName,
        @JsonAlias("timestamp") String occurredAt,
        @NotBlank(message = "sessionId không được để trống") String sessionId,
        String userId,
        String pagePath,
        String entityType,
        String entityId,
        String orderId,
        BigDecimal value,
        String utmSource,
        String utmMedium,
        String utmCampaign,
        String refCode,
        String deviceType,
        Map<String, Object> metadata
    ) {}

    public record TrackingBatchResponse(
        String status,
        int acceptedCount,
        int deduplicatedCount,
        int suspiciousCount
    ) {}
}
