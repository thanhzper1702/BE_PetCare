package com.petcare.o2o.module.tracking;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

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
}
