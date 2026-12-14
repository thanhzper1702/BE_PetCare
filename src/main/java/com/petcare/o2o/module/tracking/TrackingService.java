package com.petcare.o2o.module.tracking;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.petcare.o2o.module.auth.SecurityAuditService;
import com.petcare.o2o.module.tracking.TrackingDtos.TrackingBatchResponse;
import com.petcare.o2o.module.tracking.TrackingDtos.TrackingEventInput;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TrackingService {

    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final int AFFILIATE_BURST_THRESHOLD = 3;

    private final TrackingEventRepository trackingEventRepository;
    private final SecurityAuditService securityAuditService;
    private final ObjectMapper objectMapper;

    public TrackingService(
        TrackingEventRepository trackingEventRepository,
        SecurityAuditService securityAuditService,
        ObjectMapper objectMapper
    ) {
        this.trackingEventRepository = trackingEventRepository;
        this.securityAuditService = securityAuditService;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public TrackingBatchResponse ingestBatch(
        List<TrackingEventInput> events,
        UUID authenticatedUserId,
        String ipAddress,
        String userAgent
    ) {
        int accepted = 0;
        int deduplicated = 0;
        int suspiciousCount = 0;

        long existingRecentClicks = trackingEventRepository.countByEventNameAndIpAddressAndOccurredAtAfter(
            "affiliate_click",
            ipAddress,
            LocalDateTime.now().minusSeconds(60)
        );
        int inBatchClicks = 0;
        Set<String> seenEventIdsInBatch = new HashSet<>();
        Set<String> seenPurchaseOrderIdsInBatch = new HashSet<>();

        for (TrackingEventInput input : events) {
            String eventId = normalizeOrUuid(input.eventId());
            if (!seenEventIdsInBatch.add(eventId) || trackingEventRepository.existsByEventId(eventId)) {
                deduplicated++;
                continue;
            }

            if ("purchase".equalsIgnoreCase(input.eventName()) && input.orderId() != null && !input.orderId().isBlank()) {
                String ordId = input.orderId().trim();
                if (!seenPurchaseOrderIdsInBatch.add(ordId)
                    || trackingEventRepository.existsByEventNameAndOrderId("purchase", ordId)) {
                    deduplicated++;
                    continue;
                }
            }

            boolean suspicious = false;
            if ("affiliate_click".equalsIgnoreCase(input.eventName())) {
                inBatchClicks++;
                long totalClicksInWindow = existingRecentClicks + inBatchClicks;
                if (totalClicksInWindow >= AFFILIATE_BURST_THRESHOLD || isBotOrMissingUa(userAgent)) {
                    suspicious = true;
                }
            }

            UUID resolvedUserId = authenticatedUserId != null
                ? authenticatedUserId
                : parseUuidOrNull(input.userId());

            TrackingEvent entity = new TrackingEvent();
            entity.setEventId(eventId);
            entity.setEventName(truncate(input.eventName().trim(), 60));
            entity.setOccurredAt(parseOccurredAt(input.occurredAt()));
            entity.setSessionId(truncate(input.sessionId().trim(), 100));
            entity.setUserId(resolvedUserId);
            entity.setPagePath(truncate(blankToDefault(input.pagePath(), "/"), 300));
            entity.setEntityType(truncate(blankToNull(input.entityType()), 40));
            entity.setEntityId(truncate(blankToNull(input.entityId()), 100));
            entity.setOrderId(truncate(blankToNull(input.orderId()), 100));
            entity.setValue(input.value());
            entity.setUtmSource(truncate(blankToDefault(input.utmSource(), "direct"), 60));
            entity.setUtmMedium(truncate(blankToNull(input.utmMedium()), 60));
            entity.setUtmCampaign(truncate(blankToNull(input.utmCampaign()), 120));
            entity.setRefCode(truncate(blankToNull(input.refCode()), 40));
            entity.setDeviceType(truncate(blankToDefault(input.deviceType(), inferDevice(userAgent)), 20));
            entity.setMetadataJson(serializeMetadata(input.metadata()));
            entity.setIpAddress(truncate(blankToDefault(ipAddress, "0.0.0.0"), 64));
            entity.setUserAgent(truncate(blankToNull(userAgent), 500));
            entity.setIsSuspicious(suspicious);

            trackingEventRepository.save(entity);
            accepted++;

            if (suspicious) {
                suspiciousCount++;
                securityAuditService.record(
                    resolvedUserId,
                    "AFFILIATE_BURST",
                    ipAddress,
                    userAgent,
                    "FLAGGED",
                    true,
                    "Suspicious affiliate_click detected: refCode=" + entity.getRefCode()
                        + ", clicksIn60s=" + (existingRecentClicks + inBatchClicks)
                );
            }
        }

        return new TrackingBatchResponse("ACCEPTED", accepted, deduplicated, suspiciousCount);
    }

    private boolean isBotOrMissingUa(String ua) {
        if (ua == null || ua.isBlank()) {
            return true;
        }
        String lower = ua.toLowerCase(Locale.ROOT);
        return lower.contains("bot")
            || lower.contains("spider")
            || lower.contains("crawler")
            || lower.contains("curl/")
            || lower.contains("python-requests")
            || lower.contains("headless");
    }

    private String inferDevice(String ua) {
        if (ua == null) return "desktop";
        String lower = ua.toLowerCase(Locale.ROOT);
        if (lower.contains("ipad") || lower.contains("tablet")) return "tablet";
        if (lower.contains("mobile") || lower.contains("android") || lower.contains("iphone")) return "mobile";
        return "desktop";
    }

    private LocalDateTime parseOccurredAt(String raw) {
        if (raw == null || raw.isBlank()) {
            return LocalDateTime.now();
        }
        try {
            return OffsetDateTime.parse(raw.trim()).atZoneSameInstant(VN_ZONE).toLocalDateTime();
        } catch (Exception ignored) {
            try {
                return Instant.parse(raw.trim()).atZone(VN_ZONE).toLocalDateTime();
            } catch (Exception ignored2) {
                try {
                    return LocalDateTime.parse(raw.trim());
                } catch (Exception ignored3) {
                    return LocalDateTime.now();
                }
            }
        }
    }

    private String serializeMetadata(Object metadata) {
        if (metadata == null) {
            return null;
        }
        try {
            return truncate(objectMapper.writeValueAsString(metadata), 2000);
        } catch (JsonProcessingException ex) {
            return null;
        }
    }

    private UUID parseUuidOrNull(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return UUID.fromString(raw.trim());
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private String normalizeOrUuid(String eventId) {
        if (eventId == null || eventId.isBlank()) {
            return UUID.randomUUID().toString();
        }
        return truncate(eventId.trim(), 100);
    }

    private String blankToNull(String val) {
        return (val == null || val.isBlank()) ? null : val.trim();
    }

    private String blankToDefault(String val, String def) {
        return (val == null || val.isBlank()) ? def : val.trim();
    }

    private String truncate(String val, int max) {
        if (val == null) return null;
        return val.length() <= max ? val : val.substring(0, max);
    }
}
