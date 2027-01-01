package com.petcare.o2o.module.order;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import java.math.BigDecimal;
import java.time.LocalDate;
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

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from Order o where o.id = :id")
    Optional<Order> lockById(@Param("id") UUID id);

    @Query("""
        SELECT o FROM Order o
        WHERE o.createdAt BETWEEN :start AND :end OR o.status IN ('PENDING_PAYMENT', 'PROCESSING', 'PAID')
           OR o.id IN (SELECT b.orderId FROM Booking b WHERE b.bookingDate BETWEEN :fromDate AND :toDate)
        """)
    List<Order> findForAnalytics(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end,
        @Param("fromDate") LocalDate fromDate, @Param("toDate") LocalDate toDate);

    @Query("SELECT COUNT(o) FROM Order o WHERE o.userId=:customer AND o.status NOT IN ('CANCELLED','FAILED','EXPIRED')")
    long activeOrderCount(@Param("customer") UUID customer);

    @Query("SELECT COUNT(o) FROM Order o WHERE o.userId=:customer AND o.voucherId=:voucher AND o.status NOT IN ('CANCELLED','FAILED','EXPIRED')")
    long voucherUses(@Param("customer") UUID customer, @Param("voucher") UUID voucher);

    interface CustomerValue {
        UUID getUserId();
        long getPurchases();
        BigDecimal getSpend();
    }

    @Query("""
        SELECT o.userId AS userId, COUNT(o) AS purchases, SUM(o.totalAmount) AS spend
        FROM Order o WHERE o.userId IN :customers AND o.createdAt < :until
          AND (o.status IN ('PAID','COMPLETED') OR (o.status='PROCESSING' AND o.successfulPayment=true))
        GROUP BY o.userId
        """)
    List<CustomerValue> lifetimeValues(@Param("customers") Collection<UUID> customers,
                                       @Param("until") LocalDateTime until);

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

    @Query("""
        SELECT o FROM Order o WHERE o.abandonedEmailSentAt IS NULL AND o.abandonedEmailFailures < 3
          AND o.createdAt BETWEEN :since AND :cutoff AND lower(o.customerEmail) NOT LIKE '%.invalid'
          AND (o.status='FAILED' OR (o.status='CANCELLED' AND o.cancelReason='EXPIRED_5M_UNPAID'))
          AND EXISTS (SELECT u.id FROM User u WHERE u.id=o.userId AND u.notifyPromoEmail=true
                      AND u.active=true AND lower(u.email)=lower(o.customerEmail))
        """)
    List<Order> abandonedCandidates(@Param("since") LocalDateTime since, @Param("cutoff") LocalDateTime cutoff);

    List<Order> findTop10ByRefCodeAndStatusInOrderByCreatedAtDesc(String refCode, List<String> statuses);

    long countByRefCodeAndStatusIn(String refCode, List<String> statuses);

    @Query("""
        SELECT COUNT(o)
        FROM Order o
        WHERE o.refCode = :refCode
          AND (o.status IN ('PAID', 'COMPLETED') OR (o.status = 'PROCESSING' AND o.successfulPayment = true))
        """)
    long countRecognizedRevenueByRefCode(@Param("refCode") String refCode);

    @Query("""
        SELECT COALESCE(SUM(o.commissionAmount), 0)
        FROM Order o
        WHERE o.refCode = :refCode
          AND (o.status IN ('PAID', 'COMPLETED') OR (o.status = 'PROCESSING' AND o.successfulPayment = true))
        """)
    java.math.BigDecimal sumRecognizedCommissionByRefCode(@Param("refCode") String refCode);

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
