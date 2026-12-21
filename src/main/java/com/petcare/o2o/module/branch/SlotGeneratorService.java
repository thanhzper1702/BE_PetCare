package com.petcare.o2o.module.branch;

import com.petcare.o2o.common.exception.BadRequestException;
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

    public static final int MAX_BOOKING_ADVANCE_DAYS = 30;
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
    private final SlotInsertHelper slotInsertHelper;

    public SlotGeneratorService(
        BranchTimeSlotRepository slotRepository,
        SlotInsertHelper slotInsertHelper
    ) {
        this.slotRepository = slotRepository;
        this.slotInsertHelper = slotInsertHelper;
    }

    public boolean isStandardSlot(LocalTime startTime, LocalTime endTime) {
        if (startTime == null || endTime == null) return false;
        for (LocalTime[] pair : BASE_SLOTS) {
            if (pair[0].equals(startTime) && pair[1].equals(endTime)) {
                return true;
            }
        }
        return false;
    }

    @Transactional
    public List<BranchTimeSlot> ensureSlotsForDate(UUID branchId, LocalDate date) {
        List<BranchTimeSlot> existing = slotRepository.findByBranchIdAndSlotDateOrderByStartTimeAsc(branchId, date);
        if (!existing.isEmpty()) {
            return existing;
        }

        LocalDate today = LocalDate.now();
        if (date.isBefore(today) || date.isAfter(today.plusDays(MAX_BOOKING_ADVANCE_DAYS))) {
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
            slotInsertHelper.insertBatch(toCreate);
        } catch (DataIntegrityViolationException ignored) {
            // Concurrent initialization rolled back cleanly in REQUIRES_NEW; safe to re-query in PostgreSQL
        }
        return slotRepository.findByBranchIdAndSlotDateOrderByStartTimeAsc(branchId, date);
    }

    @Transactional
    public BranchTimeSlot ensureSpecificSlot(UUID branchId, LocalDate date, LocalTime startTime, LocalTime endTime) {
        if (!isStandardSlot(startTime, endTime)) {
            throw new BadRequestException("Khung giờ " + startTime + " - " + endTime + " không nằm trong danh sách khung giờ tiêu chuẩn của chi nhánh.");
        }
        LocalDate today = LocalDate.now();
        if (date.isAfter(today.plusDays(MAX_BOOKING_ADVANCE_DAYS))) {
            throw new BadRequestException("Chỉ hỗ trợ đặt lịch trước tối đa " + MAX_BOOKING_ADVANCE_DAYS + " ngày.");
        }
        ensureSlotsForDate(branchId, date);
        return slotRepository.findByBranchIdAndSlotDateAndStartTime(branchId, date, startTime)
            .orElseThrow(() -> new BadRequestException("Không tìm thấy khung giờ khả dụng cho ngày đã chọn."));
    }
}
