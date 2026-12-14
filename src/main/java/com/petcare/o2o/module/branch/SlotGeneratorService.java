package com.petcare.o2o.module.branch;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SlotGeneratorService {

    private static final int DEFAULT_CAPACITY = 4;
    private static final List<LocalTime[]> BASE_SLOTS = List.of(
        new LocalTime[] { LocalTime.of(8, 30), LocalTime.of(9, 30) },
        new LocalTime[] { LocalTime.of(9, 30), LocalTime.of(10, 30) },
        new LocalTime[] { LocalTime.of(10, 30), LocalTime.of(11, 30) },
        new LocalTime[] { LocalTime.of(13, 30), LocalTime.of(14, 30) },
        new LocalTime[] { LocalTime.of(14, 30), LocalTime.of(15, 30) },
        new LocalTime[] { LocalTime.of(15, 30), LocalTime.of(16, 30) },
        new LocalTime[] { LocalTime.of(16, 30), LocalTime.of(17, 30) },
        new LocalTime[] { LocalTime.of(18, 0), LocalTime.of(19, 0) },
        new LocalTime[] { LocalTime.of(19, 0), LocalTime.of(20, 0) }
    );

    private final BranchTimeSlotRepository slotRepository;

    public SlotGeneratorService(BranchTimeSlotRepository slotRepository) {
        this.slotRepository = slotRepository;
    }

    @Transactional
    public List<BranchTimeSlot> ensureSlotsForDate(UUID branchId, LocalDate date) {
        List<BranchTimeSlot> existing = slotRepository.findByBranchIdAndSlotDateOrderByStartTimeAsc(branchId, date);
        if (!existing.isEmpty()) {
            return existing;
        }

        LocalDate today = LocalDate.now();
        if (date.isBefore(today) || date.isAfter(today.plusDays(30))) {
            return existing;
        }

        List<BranchTimeSlot> toCreate = new ArrayList<>(BASE_SLOTS.size());
        for (LocalTime[] pair : BASE_SLOTS) {
            BranchTimeSlot slot = new BranchTimeSlot();
            slot.setBranchId(branchId);
            slot.setSlotDate(date);
            slot.setStartTime(pair[0]);
            slot.setEndTime(pair[1]);
            slot.setMaxCapacity(DEFAULT_CAPACITY);
            slot.setBookedCount(0);
            toCreate.add(slot);
        }

        try {
            slotRepository.saveAllAndFlush(toCreate);
        } catch (DataIntegrityViolationException ignored) {
            // Another concurrent request already initialized slots for this branch/date
        }
        return slotRepository.findByBranchIdAndSlotDateOrderByStartTimeAsc(branchId, date);
    }

    @Transactional
    public BranchTimeSlot ensureSpecificSlot(UUID branchId, LocalDate date, LocalTime startTime, LocalTime endTime) {
        ensureSlotsForDate(branchId, date);
        return slotRepository.findByBranchIdAndSlotDateAndStartTime(branchId, date, startTime)
            .orElseGet(() -> {
                BranchTimeSlot custom = new BranchTimeSlot();
                custom.setBranchId(branchId);
                custom.setSlotDate(date);
                custom.setStartTime(startTime);
                custom.setEndTime(endTime);
                custom.setMaxCapacity(DEFAULT_CAPACITY);
                custom.setBookedCount(0);
                return slotRepository.saveAndFlush(custom);
            });
    }
}
