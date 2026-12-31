package com.petcare.o2o.module.booking;

import com.petcare.o2o.common.exception.ConflictException;
import com.petcare.o2o.module.branch.Branch;
import com.petcare.o2o.module.branch.BranchRepository;
import com.petcare.o2o.module.branch.BranchService;
import com.petcare.o2o.module.branch.BranchTimeSlot;
import com.petcare.o2o.module.branch.BranchTimeSlotRepository;
import com.petcare.o2o.module.branch.SlotGeneratorService;
import com.petcare.o2o.module.catalog.PetService;
import com.petcare.o2o.module.catalog.PetServiceRepository;
import com.petcare.o2o.module.order.Order;
import com.petcare.o2o.module.pet.CareReminderRepository;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(propagation = Propagation.MANDATORY)
public class BookingChanges {
    private final BranchTimeSlotRepository slots;
    private final BranchRepository branches;
    private final PetServiceRepository services;
    private final CareReminderRepository reminders;
    private final QrTokenService qr;

    public BookingChanges(BranchTimeSlotRepository slots, BranchRepository branches, PetServiceRepository services,
            CareReminderRepository reminders, QrTokenService qr) {
        this.slots = slots;
        this.branches = branches;
        this.services = services;
        this.reminders = reminders;
        this.qr = qr;
    }

    public String markAbsent(Booking visit) {
        if (!"CONFIRMED".equals(visit.getStatus())
                || LocalDateTime.now().isBefore(visit.getBookingDate().atTime(visit.getEndTime()))) {
            throw new ConflictException("Chỉ ghi nhận vắng sau khi hết khung giờ chưa check-in.");
        }
        visit.setStatus("NO_SHOW");
        slots.releaseSlotAtomically(visit.getSlotId());
        reminders.findByBookingId(visit.getId()).ifPresent(r -> r.setStatus("CANCELLED"));
        return "Vắng hẹn · " + visit.getPetNameSnapshot();
    }

    public String reschedule(Order order, Booking visit, UUID slotId) {
        boolean absent = "NO_SHOW".equals(visit.getStatus());
        if ((!absent && !"CONFIRMED".equals(visit.getStatus())) || slotId == null || slotId.equals(visit.getSlotId())) {
            throw new ConflictException("Hãy chọn giờ mới cho lịch chưa check-in.");
        }
        BranchTimeSlot next = slots.findById(slotId).orElseThrow(() -> new ConflictException("Không tìm thấy khung giờ."));
        Branch branch = branches.findById(visit.getBranchId()).orElseThrow();
        PetService service = services.findById(visit.getServiceId()).orElseThrow();
        if (!next.getBranchId().equals(branch.getId()) || !branch.offersService(service.getId())
                || !next.getSlotDate().atTime(next.getStartTime()).isAfter(LocalDateTime.now())
                || next.getSlotDate().isAfter(LocalDate.now().plusDays(SlotGeneratorService.MAX_BOOKING_ADVANCE_DAYS))
                || !BranchService.fitsBeforeClosing(next.getStartTime(), service, branch.getOpenHours())
                || slots.reserveSlotAtomically(slotId) != 1) {
            throw new ConflictException("Khung giờ không còn phù hợp hoặc đã hết chỗ.");
        }
        if (!absent) slots.releaseSlotAtomically(visit.getSlotId());
        DateTimeFormatter format = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
        String previous = visit.getBookingDate().atTime(visit.getStartTime()).format(format);
        visit.setSlotId(slotId);
        visit.setBookingDate(next.getSlotDate());
        visit.setStartTime(next.getStartTime());
        visit.setEndTime(next.getEndTime());
        visit.setStatus("CONFIRMED");
        String signature = qr.computeBookingSignature(visit.getId(), order.getOrderCode(), branch.getCode(),
            visit.getBookingDate(), visit.getStartTime());
        visit.setQrSignature(signature);
        visit.setQrToken(qr.buildQrToken(order.getOrderCode(), branch.getCode(), visit.getBookingDate(),
            visit.getStartTime(), signature));
        reminders.findByBookingId(visit.getId()).ifPresent(r -> {
            if (service.getReminderCycleDays() != null) {
                r.setDueDate(next.getSlotDate().plusDays(service.getReminderCycleDays()));
                r.setStatus("PENDING");
                r.setSentAt(null);
            }
        });
        return "Đổi lịch " + visit.getPetNameSnapshot() + " từ " + previous + " sang "
            + next.getSlotDate().atTime(next.getStartTime()).format(format) + ". Vui lòng dùng vé QR mới";
    }
}
