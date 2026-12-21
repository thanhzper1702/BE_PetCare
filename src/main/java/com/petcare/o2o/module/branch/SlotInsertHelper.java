package com.petcare.o2o.module.branch;

import java.util.List;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Runs slot initialization in an isolated REQUIRES_NEW transaction so that a concurrent
 * UNIQUE(branch_id, slot_date, start_time) collision never poisons the caller's PostgreSQL transaction.
 */
@Component
class SlotInsertHelper {

    private final BranchTimeSlotRepository slotRepository;

    SlotInsertHelper(BranchTimeSlotRepository slotRepository) {
        this.slotRepository = slotRepository;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    void insertBatch(List<BranchTimeSlot> slots) {
        slotRepository.saveAllAndFlush(slots);
    }
}
