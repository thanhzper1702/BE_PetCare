package com.petcare.o2o.module.review;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ReviewRepository extends JpaRepository<Review, UUID> {
    List<Review> findByProductIdOrderByCreatedAtDesc(UUID productId);

    List<Review> findByServiceIdOrderByCreatedAtDesc(UUID serviceId);

    boolean existsByProductId(UUID productId);

    boolean existsByServiceId(UUID serviceId);
}
