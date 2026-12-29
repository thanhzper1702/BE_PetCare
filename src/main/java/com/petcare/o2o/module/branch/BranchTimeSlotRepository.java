package com.petcare.o2o.module.branch;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BranchTimeSlotRepository extends JpaRepository<BranchTimeSlot, UUID> {

    List<BranchTimeSlot> findBySlotDateBetween(LocalDate start, LocalDate end);

    List<BranchTimeSlot> findByBranchIdAndSlotDateOrderByStartTimeAsc(UUID branchId, LocalDate slotDate);

    Optional<BranchTimeSlot> findByBranchIdAndSlotDateAndStartTime(
        UUID branchId,
        LocalDate slotDate,
        LocalTime startTime
    );

    @Modifying
    @Query("""
        UPDATE BranchTimeSlot s
        SET s.bookedCount = s.bookedCount + 1,
            s.version = s.version + 1
        WHERE s.id = :id
          AND s.bookedCount < s.maxCapacity
        """)
    int reserveSlotAtomically(@Param("id") UUID id);

    @Modifying
    @Query("""
        UPDATE BranchTimeSlot s
        SET s.bookedCount = CASE WHEN s.bookedCount > 0 THEN s.bookedCount - 1 ELSE 0 END,
            s.version = s.version + 1
        WHERE s.id = :id
        """)
    int releaseSlotAtomically(@Param("id") UUID id);
}
