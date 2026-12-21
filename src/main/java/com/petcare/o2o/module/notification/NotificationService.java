package com.petcare.o2o.module.notification;

import com.petcare.o2o.common.exception.ForbiddenException;
import com.petcare.o2o.common.exception.ResourceNotFoundException;
import com.petcare.o2o.common.security.UserPrincipal;
import com.petcare.o2o.module.notification.NotificationDtos.NotificationDto;
import com.petcare.o2o.module.pet.Pet;
import com.petcare.o2o.module.pet.PetRepository;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class NotificationService {

    private static final DateTimeFormatter DATE_VN = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final NotificationRepository notificationRepository;
    private final PetRepository petRepository;

    public NotificationService(
        NotificationRepository notificationRepository,
        PetRepository petRepository
    ) {
        this.notificationRepository = notificationRepository;
        this.petRepository = petRepository;
    }

    @Transactional
    public List<NotificationDto> getMyNotifications(UserPrincipal principal) {
        syncUpcomingVaccineReminders(principal.getId());
        return notificationRepository.findTop50ByUserIdOrderByCreatedAtDesc(principal.getId()).stream()
            .map(NotificationDto::from)
            .toList();
    }

    private void syncUpcomingVaccineReminders(UUID userId) {
        List<Pet> pets = petRepository.findByUserIdOrderByCreatedAtDesc(userId);
        if (pets.isEmpty()) return;

        LocalDate today = LocalDate.now();
        for (Pet pet : pets) {
            if (pet.getLastVaccineDate() == null) continue;
            LocalDate nextDate = pet.getLastVaccineDate().plusYears(1);
            long diffDays = ChronoUnit.DAYS.between(today, nextDate);
            if (diffDays > 45) continue;

            String dedupeKey = "vaccine_" + pet.getId() + "_" + nextDate;
            String dateVi = nextDate.format(DATE_VN);
            String title = diffDays <= 0
                ? "Bé " + pet.getName() + " đã đến hạn tiêm phòng nhắc lại"
                : "Nhắc lịch tiêm phòng cho bé " + pet.getName();
            String message = diffDays <= 0
                ? "Mũi tiêm nhắc lại của bé " + pet.getName() + " dự kiến ngày " + dateVi + ". Đặt lịch khám thú y ngay để đảm bảo sức khỏe."
                : "Mũi tiêm nhắc lại của bé " + pet.getName() + " dự kiến ngày " + dateVi + " (còn " + diffDays + " ngày).";

            createNotification(
                userId,
                "VACCINE",
                "warning",
                title,
                message,
                "/tai-khoan/thu-cung",
                null,
                null,
                dedupeKey
            );
        }
    }

    @Transactional
    public NotificationDto markRead(UserPrincipal principal, UUID notificationId) {
        CustomerNotification item = notificationRepository.findById(notificationId)
            .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy thông báo."));
        if (!item.getUserId().equals(principal.getId())) {
            throw new ForbiddenException("Bạn không có quyền cập nhật thông báo này.");
        }
        item.setIsRead(true);
        return NotificationDto.from(notificationRepository.save(item));
    }

    @Transactional
    public int markAllRead(UserPrincipal principal) {
        return notificationRepository.markAllReadByUserId(principal.getId());
    }

    @Transactional
    public int clearRead(UserPrincipal principal) {
        return notificationRepository.deleteReadByUserId(principal.getId());
    }

    @Transactional
    public void createNotification(
        UUID userId,
        String category,
        String tone,
        String title,
        String message,
        String actionPath,
        String orderCode,
        UUID bookingId,
        String dedupeKey
    ) {
        if (userId == null) return;
        if (dedupeKey != null && notificationRepository.existsByUserIdAndDedupeKey(userId, dedupeKey)) {
            return;
        }
        CustomerNotification n = new CustomerNotification();
        n.setUserId(userId);
        n.setCategory(category);
        n.setTone(tone);
        n.setTitle(title);
        n.setMessage(message);
        n.setActionPath(actionPath);
        n.setOrderCode(orderCode);
        n.setBookingId(bookingId);
        n.setDedupeKey(dedupeKey);
        notificationRepository.save(n);
    }
}
