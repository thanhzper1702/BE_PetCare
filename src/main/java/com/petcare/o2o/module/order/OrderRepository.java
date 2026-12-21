package com.petcare.o2o.module.order;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OrderRepository extends JpaRepository<Order, UUID> {

    Optional<Order> findByOrderCode(String orderCode);

    List<Order> findByUserIdOrderByCreatedAtDesc(UUID userId);

    List<Order> findByStatusAndExpiresAtLessThanEqual(String status, LocalDateTime now);

    List<Order> findByStatusInAndAbandonedEmailSentAtIsNullAndCreatedAtBefore(
        List<String> statuses,
        LocalDateTime cutoff
    );

    List<Order> findTop10ByRefCodeAndStatusInOrderByCreatedAtDesc(String refCode, List<String> statuses);

    long countByRefCodeAndStatusIn(String refCode, List<String> statuses);

    @Query("""
        SELECT COALESCE(SUM(o.commissionAmount), 0)
        FROM Order o
        WHERE o.refCode = :refCode AND o.status IN :statuses
        """)
    java.math.BigDecimal sumCommissionByRefCodeAndStatuses(
        @Param("refCode") String refCode,
        @Param("statuses") List<String> statuses
    );

    boolean existsByUserIdAndStatusIn(UUID userId, List<String> statuses);

    boolean existsByVoucherId(UUID voucherId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
        UPDATE Order o
        SET o.status = 'PAID',
            o.invoiceSignature = :sig
        WHERE o.id = :id AND o.status = 'PENDING_PAYMENT'
        """)
    int markOrderPaidIfPending(@Param("id") UUID id, @Param("sig") String invoiceSignature);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
        UPDATE Order o
        SET o.status = 'CANCELLED',
            o.cancelReason = :reason
        WHERE o.id = :id AND o.status = 'PENDING_PAYMENT'
        """)
    int markOrderCancelledIfPending(@Param("id") UUID id, @Param("reason") String reason);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
        UPDATE Order o
        SET o.status = 'FAILED',
            o.cancelReason = :reason
        WHERE o.id = :id AND o.status = 'PENDING_PAYMENT'
        """)
    int markOrderFailedIfPending(@Param("id") UUID id, @Param("reason") String reason);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
        UPDATE Order o
        SET o.status = :nextStatus,
            o.cancelReason = :reason
        WHERE o.id = :id AND o.status IN :allowedStatuses
        """)
    int transitionOrderStatusIfIn(
        @Param("id") UUID id,
        @Param("allowedStatuses") Collection<String> allowedStatuses,
        @Param("nextStatus") String nextStatus,
        @Param("reason") String reason
    );
}
