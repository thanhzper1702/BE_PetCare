package com.petcare.o2o.module.booking;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface BookingRepository extends JpaRepository<Booking, UUID> {
    interface StaffCheckinCount {
        UUID getStaffId();
        long getCheckinCount();
    }

    List<Booking> findByOrderId(UUID orderId);

    List<Booking> findByOrderIdIn(List<UUID> orderIds);

    Optional<Booking> findByQrToken(String qrToken);

    boolean existsByPetId(UUID petId);

    boolean existsByServiceId(UUID serviceId);

    boolean existsByCheckedInByStaffId(UUID staffId);

    @Query("""
        SELECT b.checkedInByStaffId AS staffId, COUNT(b) AS checkinCount
        FROM Booking b
        WHERE b.checkedInByStaffId IS NOT NULL
        GROUP BY b.checkedInByStaffId
        """)
    List<StaffCheckinCount> countCheckinsByStaff();
}
