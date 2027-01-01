package com.petcare.o2o.module.tracking;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TrackingEventRepository extends JpaRepository<TrackingEvent, UUID> {

    List<TrackingEvent> findByOccurredAtBetween(LocalDateTime from, LocalDateTime to);

    boolean existsByEventId(String eventId);

    boolean existsByEventNameAndOrderId(String eventName, String orderId);

    long countByEventNameAndIpAddressAndOccurredAtAfter(
        String eventName,
        String ipAddress,
        LocalDateTime cutoff
    );

    long countByEventNameAndRefCodeAndIsSuspiciousFalse(String eventName, String refCode);

    long countByEventNameAndRefCode(String eventName, String refCode);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE TrackingEvent t SET t.userId = NULL WHERE t.userId = :userId")
    int clearUserReference(@Param("userId") UUID userId);

    @Query("""
        SELECT t FROM TrackingEvent t
        WHERE (:eventName IS NULL OR LOWER(t.eventName) = LOWER(:eventName))
          AND (:utmSource IS NULL OR LOWER(t.utmSource) = LOWER(:utmSource))
        ORDER BY t.occurredAt DESC
        """)
    List<TrackingEvent> findFilteredRecent(
        @Param("eventName") String eventName,
        @Param("utmSource") String utmSource,
        org.springframework.data.domain.Pageable pageable
    );
}
