package com.petcare.o2o.module.pet;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CareReminderRepository extends JpaRepository<CareReminder, UUID> {
    List<CareReminder> findByStatusAndDueDateLessThanEqual(String status, LocalDate targetDate);

    boolean existsByUserId(UUID userId);

    java.util.Optional<CareReminder> findByBookingId(UUID bookingId);

    boolean existsByBookingId(UUID bookingId);

    boolean existsByRecommendedServiceId(UUID serviceId);

    void deleteByBookingId(UUID bookingId);
}
