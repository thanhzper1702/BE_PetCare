package com.petcare.o2o.module.review;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ReviewRepository extends JpaRepository<Review, UUID> {
    List<Review> findByProductIdOrderByCreatedAtDesc(UUID productId);

    List<Review> findByServiceIdOrderByCreatedAtDesc(UUID serviceId);

    List<Review> findByUserIdOrderByCreatedAtDesc(UUID userId);

    boolean existsByUserId(UUID userId);

    boolean existsByProductId(UUID productId);

    boolean existsByServiceId(UUID serviceId);

    boolean existsByUserIdAndOrderIdAndProductId(UUID userId, UUID orderId, UUID productId);

    boolean existsByUserIdAndOrderIdAndServiceId(UUID userId, UUID orderId, UUID serviceId);

    long countByProductId(UUID productId);

    long countByServiceId(UUID serviceId);

    @Query("SELECT AVG(CAST(r.rating AS double)) FROM Review r WHERE r.productId = :productId")
    Double avgRatingByProductId(@Param("productId") UUID productId);

    @Query("SELECT AVG(CAST(r.rating AS double)) FROM Review r WHERE r.serviceId = :serviceId")
    Double avgRatingByServiceId(@Param("serviceId") UUID serviceId);

    @Query("""
        SELECT COUNT(r) > 0 FROM Review r
        WHERE r.userId <> :userId AND r.mediaJson IS NOT NULL AND r.mediaJson LIKE CONCAT('%', :objectKey, '%')
        """)
    boolean existsMediaKeyOwnedByAnotherUser(@Param("userId") UUID userId, @Param("objectKey") String objectKey);

    @Query("""
        SELECT COUNT(r) > 0 FROM Review r
        WHERE r.id <> :excludeReviewId AND r.mediaJson IS NOT NULL AND r.mediaJson LIKE CONCAT('%', :objectKey, '%')
        """)
    boolean existsMediaKeyInOtherReview(@Param("excludeReviewId") UUID excludeReviewId, @Param("objectKey") String objectKey);
}
