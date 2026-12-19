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
        String branchName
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
        String expiresAt
    ) {}

    public record PatchVoucherRequest(Boolean active, Boolean toggleActive) {}

    public record AnalyticsKpisDto(
        BigDecimal totalRevenue,
        int revenueGrowthPct,
        String revenueGrowthLabel,
        int totalOrders,
        int completedOrders,
        int crossSellRatePct,
        int crossSellAovLiftPct,
        int avgUtilizationPct,
        BigDecimal avgClv
    ) {}

    public record ActionItemsDto(
        int processingOrders,
        int pendingOrders,
        int lowStockProducts,
        int outOfStockProducts
    ) {}

    public record MonthlyRevenuePointDto(
        String monthKey,
        String label,
        BigDecimal revenue,
        int orders,
        int crossSellOrders
    ) {}

    public record UtmAttributionItemDto(
        String utmSource,
        String label,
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
        int utilizationPct,
        int bookings,
        int capacity,
        BigDecimal revenue
    ) {}

    public record CrossSellBreakdownItemDto(
        String segment,
        String label,
        int orders,
        int sharePct,
        BigDecimal avgOrderValue
    ) {}

    public record ClvSegmentItemDto(
        String tier,
        int customers,
        BigDecimal avgClv,
        int revenueSharePct
    ) {}

    public record TopPerformerItemDto(
        String id,
        String name,
        int units,
        BigDecimal revenue,
        int sharePct
    ) {}

    public record SafetyMonthlyPointDto(
        String label,
        int failedPayments,
        int cancelledOrders,
        int suspiciousClicks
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
        int blockedClicks,
        int authAnomalies,
        List<SafetyMonthlyPointDto> monthlyTrend,
        List<SafetyAlertItemDto> recentAlerts
    ) {}

    public record AdminAnalyticsOverviewDto(
        AnalyticsKpisDto kpis,
        ActionItemsDto actionItems,
        List<MonthlyRevenuePointDto> monthlyTrend,
        List<UtmAttributionItemDto> utmAttribution,
        List<HeatmapBranchDto> heatmapBranches,
        List<String> heatmapSlots,
        List<TimeSlotHeatmapCellDto> heatmapCells,
        List<CrossSellBreakdownItemDto> crossSell,
        List<ClvSegmentItemDto> clvSegments,
        List<TopPerformerItemDto> topProducts,
        List<TopPerformerItemDto> topServices,
        OperationalSafetyDto safety
    ) {}
}
