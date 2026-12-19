package com.petcare.o2o.module.notification;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.LocalDateTime;

public final class NotificationDtos {

    private NotificationDtos() {}

    public record NotificationDto(
        String id,
        String category,
        String tone,
        String title,
        String message,
        LocalDateTime createdAt,
        @JsonProperty("isRead") boolean isRead,
        String actionPath,
        String orderCode,
        String bookingId,
        String dedupeKey
    ) {
        public static NotificationDto from(CustomerNotification n) {
            return new NotificationDto(
                n.getId().toString(),
                n.getCategory(),
                n.getTone(),
                n.getTitle(),
                n.getMessage(),
                n.getCreatedAt(),
                Boolean.TRUE.equals(n.getIsRead()),
                n.getActionPath(),
                n.getOrderCode(),
                n.getBookingId() != null ? n.getBookingId().toString() : null,
                n.getDedupeKey()
            );
        }
    }
}
