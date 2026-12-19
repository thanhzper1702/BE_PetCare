package com.petcare.o2o.module.notification;

import com.petcare.o2o.common.security.UserPrincipal;
import com.petcare.o2o.module.notification.NotificationDtos.NotificationDto;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/notifications")
@Tag(name = "Notifications", description = "Customer portal notifications")
@SecurityRequirement(name = "bearerAuth")
public class NotificationController {

    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @GetMapping
    public List<NotificationDto> myNotifications(@AuthenticationPrincipal UserPrincipal principal) {
        return notificationService.getMyNotifications(principal);
    }

    @PatchMapping("/{id}/read")
    public NotificationDto markRead(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable UUID id
    ) {
        return notificationService.markRead(principal, id);
    }

    @PatchMapping("/read-all")
    public Map<String, Object> markAllRead(@AuthenticationPrincipal UserPrincipal principal) {
        int updated = notificationService.markAllRead(principal);
        return Map.of("updated", updated);
    }

    @DeleteMapping("/read")
    public Map<String, Object> clearRead(@AuthenticationPrincipal UserPrincipal principal) {
        int deleted = notificationService.clearRead(principal);
        return Map.of("deleted", deleted);
    }
}
