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
import org.springframework.transaction.support.TransactionTemplate;

@Component
public class AbandonedOrderReminderJob {

    private static final Logger log = LoggerFactory.getLogger(AbandonedOrderReminderJob.class);

    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final BookingRepository bookingRepository;
    private final EmailService emailService;
    private final TransactionTemplate transactionTemplate;

    public AbandonedOrderReminderJob(
        OrderRepository orderRepository,
        OrderItemRepository orderItemRepository,
        BookingRepository bookingRepository,
        EmailService emailService,
        TransactionTemplate transactionTemplate
    ) {
        this.orderRepository = orderRepository;
        this.orderItemRepository = orderItemRepository;
        this.bookingRepository = bookingRepository;
        this.emailService = emailService;
        this.transactionTemplate = transactionTemplate;
    }

    @Scheduled(fixedDelay = 60000)
    public void sendAbandonedOrderReminders() {
        LocalDateTime cutoff = LocalDateTime.now().minusMinutes(5);
        List<Order> candidates = orderRepository.abandonedCandidates(cutoff.minusDays(1), cutoff);
        for (Order order : candidates) {
            int itemCount = orderItemRepository.findByOrderId(order.getId()).size()
                + bookingRepository.findByOrderId(order.getId()).size();
            // Send HTTP email strictly outside DB transaction so Brevo latency never pins a Hikari connection
            boolean sent = emailService.sendAbandonedOrderEmail(order, itemCount);
            transactionTemplate.executeWithoutResult(status -> {
                Order managed = orderRepository.findById(order.getId()).orElse(null);
                if (managed == null || managed.getAbandonedEmailSentAt() != null) return;
                if (!sent) {
                    managed.recordAbandonedEmailFailure();
                } else {
                    managed.setAbandonedEmailSentAt(LocalDateTime.now());
                    log.info("Queued abandoned cart reminder for order {}", managed.getOrderCode());
                }
                orderRepository.save(managed);
            });
        }
    }
}
