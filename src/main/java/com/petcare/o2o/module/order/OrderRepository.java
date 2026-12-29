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

    @Query("""
        SELECT o FROM Order o
        WHERE o.createdAt BETWEEN :start AND :end OR o.status IN ('PENDING_PAYMENT', 'PROCESSING')
        """)
    List<Order> findForAnalytics(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    interface FirstPurchase {
        UUID getUserId();
        LocalDateTime getFirstAt();
    }

    @Query("""
        SELECT o.userId AS userId, MIN(o.createdAt) AS firstAt FROM Order o
        WHERE (o.status IN ('PAID', 'COMPLETED') OR (o.status = 'PROCESSING' AND o.successfulPayment = true))
            AND o.userId IN :customers GROUP BY o.userId
        """)
    List<FirstPurchase> firstPurchases(@Param("customers") Collection<UUID> customers);

    List<Order> findByCreatedAtBetweenOrderByCreatedAtDesc(LocalDateTime start, LocalDateTime end);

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

    interface UserOrderCount {
        UUID getUserId();
        long getOrderCount();
    }

    @Query("SELECT o.userId AS userId, COUNT(o) AS orderCount FROM Order o GROUP BY o.userId")
    List<UserOrderCount> countOrdersByUser();

    boolean existsByUserIdOrReferrerUserId(UUID userId, UUID referrerUserId);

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
