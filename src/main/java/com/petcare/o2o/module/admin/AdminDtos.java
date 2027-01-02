package com.petcare.o2o.module.admin;

import com.petcare.o2o.module.order.OrderDtos.OrderBookingDto;
import com.petcare.o2o.module.order.OrderDtos.OrderProductItemDto;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public final class AdminDtos {

    private AdminDtos() {}

    public record AdminOrderRecordDto(
        String orderId,
        String orderCode,
        LocalDateTime createdAt,
        LocalDateTime expiresAt,
        String status,
        BigDecimal subtotal,
        BigDecimal discountAmount,
        BigDecimal shippingFee,
        BigDecimal totalAmount,
        String deliveryMethod,
        String paymentMethod,
        String paymentStatus,
        String fulfillmentStatus,
        String refundStatus,
        String shippingAddress,
        String voucherCode,
        String utmSource,
        String refCode,
        String invoicePdfUrl,
        List<OrderProductItemDto> productItems,
        List<OrderBookingDto> bookings,
        String customerName,
        String customerEmail,
        String customerPhone,
        String branchId,
        String branchName,
        boolean revenueRecognized
    ) {}

    public record UpdateOrderStatusRequest(String status) {}

    public record UpdateBookingStatusRequest(String orderId, String status) {}

    public record ProductUpsertRequest(
        String sku,
        String name,
        String brand,
        String category,
        String petType,
        BigDecimal price,
        BigDecimal originalPrice,
        Integer stock,
        String imageUrl,
        String imageObjectKey,
        String shortDescription,
        String description,
        Boolean isFlashSale,
        Integer flashSaleLimit
    ) {}

    public record PatchProductRequest(
        Integer stockDelta,
        Boolean toggleFlashSale
    ) {}

    public record ServiceUpsertRequest(
        String name,
        String category,
        String petType,
        Integer durationMinutes,
        BigDecimal price,
        BigDecimal originalPrice,
        String imageUrl,
        String imageObjectKey,
        String shortDescription,
        String description,
        Integer reminderCycleDays,
        List<String> branchIds
    ) {}

    public record VoucherUpsertRequest(
        String code,
        String description,
        BigDecimal minSubtotal,
        String discountType,
        BigDecimal discountValue,
        Integer discountPercent,
        BigDecimal flatDiscount,
        BigDecimal maxDiscount,
        Boolean active,
        Integer usageLimit,
        Integer perCustomer,
        Boolean newCustomerOnly,
        Boolean stackable,
        String expiresAt
    ) {}

    public record PatchVoucherRequest(Boolean active, Boolean toggleActive) {}

    public record AnalyticsKpisDto(
        BigDecimal totalRevenue,
        BigDecimal processingOrderValue,
        BigDecimal previousRevenue,
        Double revenueGrowthPct,
        String revenueGrowthLabel,
        int totalOrders,
        int completedOrders,
        double crossSellRatePct,
        double crossSellAovLiftPct,
        double avgUtilizationPct,
        int bookedSlots,
        int slotCapacity,
        int bookingCustomers,
        int accessoryCustomers,
        int mixedCustomers,
        double mixedOrderSharePct,
        BigDecimal avgPeriodSpend,
        BigDecimal avgClv
    ) {}

    public record ActionItemsDto(
        int processingOrders,
        int pendingOrders,
        int lowStockProducts,
        int outOfStockProducts
    ) {}

    public record RevenuePointDto(
        String periodKey,
        String label,
        String fullLabel,
        String periodStart,
        String periodEnd,
        BigDecimal revenue,
        Integer orders,
        BigDecimal productRevenue,
        BigDecimal serviceRevenue,
        BigDecimal vnpayRevenue,
        BigDecimal storeRevenue,
        BigDecimal codRevenue,
        BigDecimal avgOrderValue,
        Integer crossSellOrders,
        Double growthPct
    ) {}

    public record MonthlyRevenuePointDto(
        String monthKey,
        String label,
        BigDecimal revenue,
        int orders,
        int crossSellOrders,
        BigDecimal avgOrderValue
    ) {}

    public record UtmAttributionItemDto(
        String utmSource,
        String label,
        int visits,
        int convertedSessions,
        int orders,
        BigDecimal revenue,
        double conversionRate
    ) {}

    public record HeatmapBranchDto(
        String branchId,
        String branchShortName
    ) {}

    public record TimeSlotHeatmapCellDto(
        String branchId,
        String branchShortName,
        String startTime,
        double utilizationPct,
        int held,
        int bookings,
        int capacity,
        BigDecimal revenue
    ) {}

    public record CrossSellBreakdownItemDto(
        String segment,
        String label,
        int orders,
        BigDecimal revenue,
        double sharePct,
        BigDecimal avgOrderValue
    ) {}

    public record ClvSegmentItemDto(
        String tier,
        int customers,
        BigDecimal avgClv,
        BigDecimal totalRevenue,
        double revenueSharePct
    ) {}

    public record TopPerformerItemDto(
        String id,
        String name,
        int units,
        BigDecimal revenue,
        double sharePct,
        Integer stock
    ) {}

    public record CategoryMixItemDto(
        String categoryKey,
        String label,
        String kind,
        int units,
        BigDecimal revenue,
        double sharePct
    ) {}

    public record BranchDistributionItemDto(
        String branchId,
        String name,
        String shortName,
        String city,
        String district,
        Double lat,
        Double lng,
        int orders,
        int bookings,
        BigDecimal revenue,
        BigDecimal productRevenue,
        BigDecimal serviceRevenue,
        int avgUtilizationPct,
        double sharePct
    ) {}

    public record FulfillmentPointDto(
        String monthKey,
        String label,
        int completedCount,
        int pendingCount,
        int cancelledCount,
        int total,
        double slaPct
    ) {}

    public record CustomerRetentionPointDto(
        String monthKey,
        String label,
        int newCustomers,
        int returningCustomers,
        int uniqueCustomers,
        double repeatRatePct
    ) {}

    public record SafetyMonthlyPointDto(
        String monthKey,
        String label,
        int failedPayments,
        int cancelledOrders,
        int suspiciousClicks,
        int authAlerts
    ) {}

    public record SafetyAlertItemDto(
        String id,
        String title,
        String category,
        String severity,
        String detail,
        LocalDateTime timestamp
    ) {}

    public record OperationalSafetyDto(
        double paymentFailRatePct,
        double abnormalCancelRatePct,
        Double previousCancelRatePct,
        boolean cancellationSpike,
        int totalOrders,
        int failedOrders,
        int cancelledOrders,
        int blockedClicks,
        int authAnomalies,
        List<SafetyMonthlyPointDto> monthlyTrend,
        List<SafetyAlertItemDto> recentAlerts
    ) {}

    public record FunnelStageDto(String key, int sessions, double conversionPct, double dropOffPct) {}

    public record ConversionFunnelDto(List<FunnelStageDto> stages, double overallConversionPct,
        int convertedSessions, double purchaseRatePct) {}

    public record AdminAnalyticsOverviewDto(
        AnalyticsKpisDto kpis,
        ActionItemsDto actionItems,
        List<MonthlyRevenuePointDto> monthlyTrend,
        List<RevenuePointDto> revenueSeries,
        String resolvedPeriodType,
        String resolvedAnchorDate,
        String resolvedStartDate,
        String resolvedEndDate,
        String resolvedGranularity,
        List<UtmAttributionItemDto> utmAttribution,
        List<HeatmapBranchDto> heatmapBranches,
        List<String> heatmapSlots,
        List<TimeSlotHeatmapCellDto> heatmapCells,
        List<CrossSellBreakdownItemDto> crossSell,
        List<ClvSegmentItemDto> clvSegments,
        List<TopPerformerItemDto> topProducts,
        List<TopPerformerItemDto> slowProducts,
        List<TopPerformerItemDto> topServices,
        List<TopPerformerItemDto> slowServices,
        List<CategoryMixItemDto> categoryMix,
        List<BranchDistributionItemDto> branchDistribution,
        List<FulfillmentPointDto> fulfillmentSla,
        List<CustomerRetentionPointDto> customerRetention,
        OperationalSafetyDto safety,
        ConversionFunnelDto funnel
    ) {}

    public record AdminTrackingEventDto(
        String eventId,
        String eventName,
        LocalDateTime timestamp,
        String sessionId,
        String userId,
        String pagePath,
        String entityType,
        String entityId,
        String orderId,
        BigDecimal value,
        String utmSource,
        String utmMedium,
        String utmCampaign,
        String refCode,
        String deviceType,
        boolean isSuspicious
    ) {}

    public record AdminUserDto(
        String id,
        String fullName,
        String email,
        String phone,
        String role,
        String branchId,
        String branchName,
        String referralCode,
        boolean active,
        LocalDateTime createdAt,
        long checkinCount,
        long orderCount
    ) {}

    public record CreateAdminUserRequest(
        String fullName,
        String email,
        String phone,
        String password,
        String role,
        String branchId,
        Boolean active
    ) {}

    public record UpdateAdminUserRequest(
        String fullName,
        String phone,
        String role,
        String branchId,
        String newPassword,
        Boolean active
    ) {}

    public record PatchAdminUserRequest(
        Boolean active,
        Boolean toggleActive
    ) {}
}
