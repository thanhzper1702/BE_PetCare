package com.petcare.o2o.module.notification;

import com.petcare.o2o.common.exception.ForbiddenException;
import com.petcare.o2o.common.exception.ResourceNotFoundException;
import com.petcare.o2o.common.security.UserPrincipal;
import com.petcare.o2o.module.notification.NotificationDtos.NotificationDto;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class NotificationService {

    private final NotificationRepository notificationRepository;

    public NotificationService(NotificationRepository notificationRepository) {
        this.notificationRepository = notificationRepository;
    }

    @Transactional(readOnly = true)
    public List<NotificationDto> getMyNotifications(UserPrincipal principal) {
        return notificationRepository.findTop50ByUserIdOrderByCreatedAtDesc(principal.getId()).stream()
            .map(NotificationDto::from)
            .toList();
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
