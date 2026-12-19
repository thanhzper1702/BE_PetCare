package com.petcare.o2o.module.booking;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BookingRepository extends JpaRepository<Booking, UUID> {
    List<Booking> findByOrderId(UUID orderId);

    List<Booking> findByOrderIdIn(List<UUID> orderIds);

    Optional<Booking> findByQrToken(String qrToken);

    boolean existsByPetId(UUID petId);

    boolean existsByServiceId(UUID serviceId);
}
