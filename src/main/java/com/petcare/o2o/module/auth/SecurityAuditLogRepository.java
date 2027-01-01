package com.petcare.o2o.module.auth;

import java.time.LocalDateTime;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SecurityAuditLogRepository extends JpaRepository<SecurityAuditLog, UUID> {
    java.util.List<SecurityAuditLog> findByIsAnomalousTrueAndCreatedAtBetweenOrderByCreatedAtDesc(
        LocalDateTime from, LocalDateTime to
    );

    long countByIpAddressAndActionAndCreatedAtAfter(String ipAddress, String action, LocalDateTime after);

    long countByUserIdAndActionAndStatusAndCreatedAtAfter(
        UUID userId,
        String action,
        String status,
        LocalDateTime after
    );

    long countByActionAndDetailsContainingIgnoreCaseAndCreatedAtAfter(
        String action,
        String emailFragment,
        LocalDateTime after
    );

    Page<SecurityAuditLog> findByIsAnomalousTrueOrderByCreatedAtDesc(Pageable pageable);

    java.util.List<SecurityAuditLog> findByIsAnomalousTrueOrderByCreatedAtDesc();

    Page<SecurityAuditLog> findAllByOrderByCreatedAtDesc(Pageable pageable);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE SecurityAuditLog l SET l.userId = NULL WHERE l.userId = :userId")
    int clearUserReference(@Param("userId") UUID userId);
}
