package com.petcare.o2o.module.tracking;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.petcare.o2o.module.auth.SecurityAuditService;
import com.petcare.o2o.module.tracking.TrackingDtos.TrackingBatchResponse;
import com.petcare.o2o.module.tracking.TrackingDtos.TrackingEventInput;
import com.petcare.o2o.module.order.Order;
import com.petcare.o2o.module.order.OrderPaidEvent;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.annotation.Propagation;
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

    private final org.springframework.context.ApplicationEventPublisher events;

    public TrackingService(
        org.springframework.context.ApplicationEventPublisher events,
        TrackingEventRepository trackingEventRepository,
        SecurityAuditService securityAuditService,
        ObjectMapper objectMapper
    ) {
        this.trackingEventRepository = trackingEventRepository;
        this.events = events;
        this.securityAuditService = securityAuditService;
        this.objectMapper = objectMapper;
    }

    // Payment stays committed even if the analytics sink is unavailable.
    @TransactionalEventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordPurchase(OrderPaidEvent paid) {
        Order order = paid.order();
        String id = order.getId().toString();
        if (trackingEventRepository.existsByEventNameAndOrderId("purchase", id)
                || trackingEventRepository.existsByEventNameAndOrderId("purchase", order.getOrderCode())) return;
        TrackingEvent event = new TrackingEvent();
        String session = order.getSessionId();
        event.setEventId("paid-" + id);
        event.setEventName("purchase");
        event.setOrderId(id);
        event.setEntityId(id);
        event.setEntityType("ORDER");
        event.setUserId(order.getUserId());
        event.setValue(order.getTotalAmount());
        event.setOccurredAt(LocalDateTime.now(VN_ZONE));
        event.setSessionId(session == null || session.isBlank() ? "order-" + id : session);
        event.setPagePath("VNPAY".equals(order.getPaymentMethod()) ? "/payment/vnpay-return" : "/tai-khoan/don-hang");
        event.setDeviceType("unknown");
        event.setIpAddress("server");
        event.setUserAgent("PetCare payment");
        event.setUtmSource(order.getUtmSource());
        event.setUtmMedium(order.getUtmMedium());
        event.setUtmCampaign(order.getUtmCampaign());
        event.setRefCode(order.getRefCode());
        trackingEventRepository.save(event);
        if (order.getGaClientId() != null) events.publishEvent(new GaPurchaseSender.Purchase(order));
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

        LocalDateTime serverNow = LocalDateTime.now(VN_ZONE);
        long existingRecentClicks = trackingEventRepository.countByEventNameAndIpAddressAndOccurredAtAfter(
            "affiliate_click",
            ipAddress,
            serverNow.minusSeconds(60)
        );
        int inBatchClicks = 0;
        Set<String> seenEventIdsInBatch = new HashSet<>();

        for (TrackingEventInput input : events) {
            String eventId = normalizeOrUuid(input.eventId());
            if (!seenEventIdsInBatch.add(eventId) || trackingEventRepository.existsByEventId(eventId)) {
                deduplicated++;
                continue;
            }

            String normalizedEventName = truncate(input.eventName().trim().toLowerCase(Locale.ROOT), 60);

            // Old browser clients can still send purchase. Only server-side settlement counts.
            if ("purchase".equals(normalizedEventName) || eventId.startsWith("paid-")) {
                deduplicated++;
                continue;
            }

            boolean suspicious = false;
            if ("affiliate_click".equals(normalizedEventName)) {
                inBatchClicks++;
                long totalClicksInWindow = existingRecentClicks + inBatchClicks;
                if (totalClicksInWindow >= AFFILIATE_BURST_THRESHOLD || isBotOrMissingUa(userAgent)) {
                    suspicious = true;
                }
            }

            // Never trust client-supplied userId on anonymous requests (prevents spoofing & FK 500s)
            UUID resolvedUserId = authenticatedUserId;

            String normalizedRef = blankToNull(input.refCode());
            if (normalizedRef != null) {
                normalizedRef = truncate(normalizedRef.toUpperCase(Locale.ROOT), 40);
            }

            // Always timestamp affiliate_click on server clock so backdated payloads cannot evade 60s burst check
            LocalDateTime occurredAt = "affiliate_click".equals(normalizedEventName)
                ? serverNow
                : parseOccurredAt(input.occurredAt(), serverNow);

            TrackingEvent entity = new TrackingEvent();
            entity.setEventId(eventId);
            entity.setEventName(normalizedEventName);
            entity.setOccurredAt(occurredAt);
            entity.setSessionId(truncate(input.sessionId().trim(), 100));
            entity.setUserId(resolvedUserId);
            String path = blankToDefault(input.pagePath(), "/").split("[?#]", 2)[0];
            entity.setPagePath(truncate(path, 300));
            entity.setEntityType(truncate(blankToNull(input.entityType()), 40));
            entity.setEntityId(truncate(blankToNull(input.entityId()), 100));
            entity.setOrderId(truncate(blankToNull(input.orderId()), 100));
            entity.setValue(input.value());
            entity.setUtmSource(truncate(blankToDefault(input.utmSource(), "direct").toLowerCase(Locale.ROOT), 60));
            entity.setUtmMedium(truncate(blankToNull(input.utmMedium()), 60));
            entity.setUtmCampaign(truncate(blankToNull(input.utmCampaign()), 120));
            entity.setRefCode(normalizedRef);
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

    private LocalDateTime parseOccurredAt(String raw, LocalDateTime fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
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
                    return fallback;
                }
            }
        }
    }

    private String serializeMetadata(java.util.Map<String, Object> metadata) {
        if (metadata == null) {
            return null;
        }
        try {
            var safe = new java.util.HashMap<String, Object>();
            for (String key : List.of("category", "brand", "quantity", "goToBooking", "itemCount", "isCrossSell", "branchId", "serviceId", "voucherCode")) {
                Object value = metadata.get(key);
                if (value instanceof Boolean || value instanceof Number || value instanceof String s && s.length() <= 120 && !s.matches(".*[?&=@].*")) safe.put(key, value);
            }
            return safe.isEmpty() ? null : objectMapper.writeValueAsString(safe);
        } catch (JsonProcessingException ex) {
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
