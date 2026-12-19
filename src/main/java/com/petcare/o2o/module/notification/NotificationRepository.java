package com.petcare.o2o.module.notification;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface NotificationRepository extends JpaRepository<CustomerNotification, UUID> {

    List<CustomerNotification> findTop50ByUserIdOrderByCreatedAtDesc(UUID userId);

    boolean existsByUserIdAndDedupeKey(UUID userId, String dedupeKey);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE CustomerNotification n SET n.isRead = true WHERE n.userId = :userId AND n.isRead = false")
    int markAllReadByUserId(@Param("userId") UUID userId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM CustomerNotification n WHERE n.userId = :userId AND n.isRead = true")
    int deleteReadByUserId(@Param("userId") UUID userId);
}
