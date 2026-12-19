package com.petcare.o2o.module.notification;

import com.petcare.o2o.module.booking.BookingRepository;
import com.petcare.o2o.module.order.Order;
import com.petcare.o2o.module.order.OrderItemRepository;
import com.petcare.o2o.module.order.OrderRepository;
import java.time.LocalDateTime;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class AbandonedOrderReminderJob {

    private static final Logger log = LoggerFactory.getLogger(AbandonedOrderReminderJob.class);

    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final BookingRepository bookingRepository;
    private final EmailService emailService;

    public AbandonedOrderReminderJob(
        OrderRepository orderRepository,
        OrderItemRepository orderItemRepository,
        BookingRepository bookingRepository,
        EmailService emailService
    ) {
        this.orderRepository = orderRepository;
        this.orderItemRepository = orderItemRepository;
        this.bookingRepository = bookingRepository;
        this.emailService = emailService;
    }

    @Scheduled(fixedDelay = 60000)
    @Transactional
    public void sendAbandonedOrderReminders() {
        LocalDateTime cutoff = LocalDateTime.now().minusMinutes(5);
        List<Order> candidates = orderRepository.findByStatusInAndAbandonedEmailSentAtIsNullAndCreatedAtBefore(
            List.of("CANCELLED", "FAILED"),
            cutoff
        );

        for (Order order : candidates) {
            if (!"FAILED".equals(order.getStatus()) && !"EXPIRED_5M_UNPAID".equals(order.getCancelReason())) {
                continue;
            }
            int itemCount = orderItemRepository.findByOrderId(order.getId()).size()
                + bookingRepository.findByOrderId(order.getId()).size();
            emailService.sendAbandonedOrderEmail(order, itemCount);
            order.setAbandonedEmailSentAt(LocalDateTime.now());
            orderRepository.save(order);
            log.info("Queued abandoned cart reminder for order {}", order.getOrderCode());
        }
    }
}
