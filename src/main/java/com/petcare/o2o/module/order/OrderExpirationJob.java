package com.petcare.o2o.module.order;

import java.time.LocalDateTime;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class OrderExpirationJob {

    private static final Logger log = LoggerFactory.getLogger(OrderExpirationJob.class);

    private final OrderRepository orderRepository;
    private final OrderLifecycleService orderLifecycleService;

    public OrderExpirationJob(OrderRepository orderRepository, OrderLifecycleService orderLifecycleService) {
        this.orderRepository = orderRepository;
        this.orderLifecycleService = orderLifecycleService;
    }

    @Scheduled(fixedDelayString = "${app.booking.expiration-check-ms:30000}")
    public void cancelExpiredPendingOrders() {
        List<Order> expired = orderRepository.findByStatusAndExpiresAtLessThanEqual(
            "PENDING_PAYMENT",
            LocalDateTime.now()
        );
        if (expired.isEmpty()) {
            return;
        }
        int cancelledCount = 0;
        for (Order ord : expired) {
            if (orderLifecycleService.expireOrderIfPending(ord.getId())) {
                cancelledCount++;
            }
        }
        if (cancelledCount > 0) {
            log.info("[OrderExpirationJob] Đã tự hủy {} đơn quá hạn 5 phút và hoàn trả khung giờ/tồn kho.", cancelledCount);
        }
    }
}
