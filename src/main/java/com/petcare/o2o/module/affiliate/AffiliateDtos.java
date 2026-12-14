package com.petcare.o2o.module.affiliate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public final class AffiliateDtos {

    private AffiliateDtos() {}

    public record RecentConversionDto(
        String orderCode,
        LocalDateTime createdAt,
        BigDecimal orderAmount,
        BigDecimal commission,
        String status
    ) {}

    public record AffiliateSummaryDto(
        String referralCode,
        String referralUrl,
        BigDecimal commissionRate,
        long totalClicks,
        long validClicks,
        long suspiciousClicks,
        long convertedOrders,
        double conversionRate,
        BigDecimal estimatedCommission,
        List<RecentConversionDto> recentConversions
    ) {}
}
