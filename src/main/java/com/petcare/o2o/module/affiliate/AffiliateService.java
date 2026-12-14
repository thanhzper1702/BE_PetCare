package com.petcare.o2o.module.affiliate;

import com.petcare.o2o.common.exception.ResourceNotFoundException;
import com.petcare.o2o.config.AppProperties;
import com.petcare.o2o.module.affiliate.AffiliateDtos.AffiliateSummaryDto;
import com.petcare.o2o.module.affiliate.AffiliateDtos.RecentConversionDto;
import com.petcare.o2o.module.auth.User;
import com.petcare.o2o.module.auth.UserRepository;
import com.petcare.o2o.module.order.Order;
import com.petcare.o2o.module.order.OrderRepository;
import com.petcare.o2o.module.tracking.TrackingEventRepository;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AffiliateService {

    private static final BigDecimal COMMISSION_RATE = new BigDecimal("0.05");
    private static final List<String> EARNED_STATUSES = List.of("PAID", "COMPLETED");
    private static final List<String> VISIBLE_CONVERSION_STATUSES = List.of("PAID", "COMPLETED", "PENDING_PAYMENT");

    private final UserRepository userRepository;
    private final TrackingEventRepository trackingEventRepository;
    private final OrderRepository orderRepository;
    private final AppProperties appProperties;

    public AffiliateService(
        UserRepository userRepository,
        TrackingEventRepository trackingEventRepository,
        OrderRepository orderRepository,
        AppProperties appProperties
    ) {
        this.userRepository = userRepository;
        this.trackingEventRepository = trackingEventRepository;
        this.orderRepository = orderRepository;
        this.appProperties = appProperties;
    }

    @Transactional(readOnly = true)
    public AffiliateSummaryDto getSummary(UUID userId) {
        User user = userRepository.findById(userId)
            .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy người dùng"));

        String refCode = user.getReferralCode();
        String feBase = appProperties.feBaseUrl().replaceAll("/+$", "");
        String referralUrl = feBase + "/?ref=" + refCode + "&utm_source=affiliate&utm_medium=referral";

        long totalClicks = trackingEventRepository.countByEventNameAndRefCode("affiliate_click", refCode);
        long validClicks = trackingEventRepository.countByEventNameAndRefCodeAndIsSuspiciousFalse(
            "affiliate_click",
            refCode
        );
        long suspiciousClicks = Math.max(0L, totalClicks - validClicks);

        long convertedOrders = orderRepository.countByRefCodeAndStatusIn(refCode, EARNED_STATUSES);
        double conversionRate = validClicks > 0
            ? Math.round((convertedOrders * 1000.0) / validClicks) / 10.0
            : 0.0;

        BigDecimal estimatedCommission = orderRepository.sumCommissionByRefCodeAndStatuses(refCode, EARNED_STATUSES);
        if (estimatedCommission == null) {
            estimatedCommission = BigDecimal.ZERO;
        }

        List<Order> recentOrders = orderRepository.findTop10ByRefCodeAndStatusInOrderByCreatedAtDesc(
            refCode,
            VISIBLE_CONVERSION_STATUSES
        );

        List<RecentConversionDto> recentConversions = recentOrders.stream()
            .map(o -> new RecentConversionDto(
                o.getOrderCode(),
                o.getCreatedAt(),
                o.getTotalAmount(),
                o.getCommissionAmount(),
                o.getStatus()
            ))
            .toList();

        return new AffiliateSummaryDto(
            refCode,
            referralUrl,
            COMMISSION_RATE,
            totalClicks,
            validClicks,
            suspiciousClicks,
            convertedOrders,
            conversionRate,
            estimatedCommission,
            recentConversions
        );
    }
}
