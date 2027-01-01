package com.petcare.o2o.module.notification;

import com.petcare.o2o.module.auth.User;
import com.petcare.o2o.module.auth.UserRepository;
import com.petcare.o2o.module.booking.Booking;
import com.petcare.o2o.module.booking.BookingRepository;
import com.petcare.o2o.module.branch.Branch;
import com.petcare.o2o.module.branch.BranchRepository;
import com.petcare.o2o.module.catalog.PetService;
import com.petcare.o2o.module.catalog.PetServiceRepository;
import com.petcare.o2o.module.pet.CareReminder;
import com.petcare.o2o.module.pet.CareReminderRepository;
import com.petcare.o2o.module.pet.Pet;
import com.petcare.o2o.module.pet.PetRepository;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
public class CareReminderJob {

    private static final Logger log = LoggerFactory.getLogger(CareReminderJob.class);
    private static final DateTimeFormatter DATE_VN = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final CareReminderRepository careReminderRepository;
    private final UserRepository userRepository;
    private final PetRepository petRepository;
    private final BookingRepository bookingRepository;
    private final BranchRepository branchRepository;
    private final PetServiceRepository petServiceRepository;
    private final EmailService emailService;
    private final TransactionTemplate transactionTemplate;

    public CareReminderJob(
        CareReminderRepository careReminderRepository,
        UserRepository userRepository,
        PetRepository petRepository,
        BookingRepository bookingRepository,
        BranchRepository branchRepository,
        PetServiceRepository petServiceRepository,
        EmailService emailService,
        TransactionTemplate transactionTemplate
    ) {
        this.careReminderRepository = careReminderRepository;
        this.userRepository = userRepository;
        this.petRepository = petRepository;
        this.bookingRepository = bookingRepository;
        this.branchRepository = branchRepository;
        this.petServiceRepository = petServiceRepository;
        this.emailService = emailService;
        this.transactionTemplate = transactionTemplate;
    }

    @Scheduled(cron = "0 0 8 * * *", zone = "Asia/Ho_Chi_Minh")
    public void dispatchDueReminders() {
        List<CareReminder> dueList = careReminderRepository.findByStatusAndDueDateLessThanEqual(
            "PENDING",
            LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(1)
        );

        for (CareReminder reminder : dueList) {
            User user = userRepository.findById(reminder.getUserId()).orElse(null);
            Pet pet = petRepository.findById(reminder.getPetId()).orElse(null);
            Booking booking = bookingRepository.findById(reminder.getBookingId()).orElse(null);
            if (booking == null || "CANCELLED".equals(booking.getStatus())) {
                transactionTemplate.executeWithoutResult(status -> {
                    CareReminder managed = careReminderRepository.findById(reminder.getId()).orElse(null);
                    if (managed != null && "PENDING".equals(managed.getStatus())) {
                        managed.setStatus("CANCELLED");
                        careReminderRepository.save(managed);
                    }
                });
                continue;
            }
            Branch branch = branchRepository.findById(booking.getBranchId()).orElse(null);
            PetService service = petServiceRepository.findById(reminder.getRecommendedServiceId()).orElse(null);

            if (user == null || pet == null || branch == null || service == null) {
                continue;
            }

            if (Boolean.FALSE.equals(user.getActive()) || !Boolean.TRUE.equals(user.getNotifyVaccineEmail())) {
                continue;
            }
            // Send HTTP email strictly outside DB transaction so Brevo latency never pins a Hikari connection
            boolean accepted = emailService.sendCareReminderEmail(
                user.getEmail(),
                user.getFullName(),
                reminder.getReminderType(),
                pet.getName(),
                branch.getName(),
                service.getName(),
                service.getId().toString(),
                branch.getId().toString(),
                reminder.getDueDate().format(DATE_VN)
            );
            transactionTemplate.executeWithoutResult(status -> {
                CareReminder managed = careReminderRepository.findById(reminder.getId()).orElse(null);
                if (managed == null || !"PENDING".equals(managed.getStatus())) return;
                if (!accepted) {
                    managed.recordFailure();
                    log.warn("Provider did not accept reminder {}", managed.getId());
                } else {
                    managed.markSent();
                    log.info("Dispatched care reminder {} for pet {}", managed.getId(), pet.getName());
                }
                careReminderRepository.save(managed);
            });
        }
    }
}
