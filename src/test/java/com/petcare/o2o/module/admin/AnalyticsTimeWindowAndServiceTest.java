package com.petcare.o2o.module.admin;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.petcare.o2o.module.admin.AdminDtos.AdminAnalyticsOverviewDto;
import com.petcare.o2o.module.admin.AdminDtos.RevenuePointDto;
import com.petcare.o2o.module.admin.AnalyticsTimeWindow.Granularity;
import com.petcare.o2o.module.admin.AnalyticsTimeWindow.PeriodType;
import com.petcare.o2o.module.admin.AnalyticsTimeWindow.ResolvedWindow;
import com.petcare.o2o.module.auth.SecurityAuditLogRepository;
import com.petcare.o2o.module.booking.Booking;
import com.petcare.o2o.module.booking.BookingRepository;
import com.petcare.o2o.module.branch.Branch;
import com.petcare.o2o.module.branch.BranchRepository;
import com.petcare.o2o.module.branch.BranchTimeSlotRepository;
import com.petcare.o2o.module.catalog.PetService;
import com.petcare.o2o.module.catalog.PetServiceRepository;
import com.petcare.o2o.module.catalog.Product;
import com.petcare.o2o.module.catalog.ProductRepository;
import com.petcare.o2o.module.order.Order;
import com.petcare.o2o.module.order.OrderItem;
import com.petcare.o2o.module.order.OrderItemRepository;
import com.petcare.o2o.module.order.OrderRepository;
import com.petcare.o2o.module.tracking.TrackingEventRepository;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AnalyticsTimeWindowAndServiceTest {

    @SuppressWarnings("unchecked")
    private static <T> T stubRepo(Class<T> iface, Map<String, Object> stubbedReturns) {
        return (T) Proxy.newProxyInstance(
            iface.getClassLoader(),
            new Class<?>[]{iface},
            (proxy, method, args) -> {
                if (stubbedReturns.containsKey(method.getName())) {
                    return stubbedReturns.get(method.getName());
                }
                Class<?> ret = method.getReturnType();
                if (ret == List.class) return List.of();
                if (ret == boolean.class) return false;
                if (ret == int.class || ret == long.class) return 0;
                return null;
            }
        );
    }

    private AdminAnalyticsService createService(
        List<Order> orders,
        List<OrderItem> items,
        List<Booking> bookings,
        List<Branch> branches,
        List<Product> products,
        List<PetService> services
    ) {
        return new AdminAnalyticsService(
            stubRepo(OrderRepository.class, Map.of("findForAnalytics", orders)),
            stubRepo(OrderItemRepository.class, Map.of("findByOrderIdIn", items)),
            stubRepo(BookingRepository.class, Map.of("findByOrderIdIn", bookings)),
            stubRepo(BranchRepository.class, Map.of("findAllByOrderByCodeAsc", branches)),
            stubRepo(BranchTimeSlotRepository.class, Map.of()),
            stubRepo(ProductRepository.class, Map.of("findAll", products)),
            stubRepo(PetServiceRepository.class, Map.of("findAll", services)),
            stubRepo(TrackingEventRepository.class, Map.of()),
            stubRepo(SecurityAuditLogRepository.class, Map.of()),
            new ObjectMapper()
        );
    }

    @Test
    void resolveDayProduces24HourBucketsAndMarksFutureHours() {
        LocalDateTime now = LocalDateTime.of(2026, 12, 15, 16, 30);
        ResolvedWindow window = AnalyticsTimeWindow.resolve(
            "DAY", "2026-12-15", null, null, null, null, null, now
        );

        assertThat(window.granularity()).isEqualTo(Granularity.HOUR);
        assertThat(window.buckets()).hasSize(24);
        assertThat(window.buckets().get(0).label()).isEqualTo("00h");
        assertThat(window.buckets().get(16).isFuture()).isFalse();
        assertThat(window.buckets().get(17).isFuture()).isTrue();
        assertThat(window.isOngoing()).isTrue();
        assertThat(window.previousComparisonStart()).isEqualTo(LocalDateTime.of(2026, 12, 14, 0, 0));
        assertThat(window.previousComparisonEnd()).isEqualTo(LocalDateTime.of(2026, 12, 14, 16, 30));
    }

    @Test
    void resolveWeekStartsMondayEndsSundayWith7BucketsAcrossYearBoundary() {
        LocalDateTime now = LocalDateTime.of(2026, 12, 31, 10, 0);
        ResolvedWindow window = AnalyticsTimeWindow.resolve(
            "WEEK", "2026-12-30", null, null, null, null, null, now
        );

        assertThat(window.startDate()).isEqualTo(LocalDate.of(2026, 12, 28));
        assertThat(window.endDate()).isEqualTo(LocalDate.of(2027, 1, 3));
        assertThat(window.buckets()).hasSize(7);
        assertThat(window.buckets().get(0).label()).isEqualTo("T2");
        assertThat(window.buckets().get(6).label()).isEqualTo("CN");
        assertThat(window.buckets().get(3).isFuture()).isFalse(); // 2026-12-31
        assertThat(window.buckets().get(4).isFuture()).isTrue();  // 2027-01-01
    }

    @Test
    void resolveMonthHandlesLeapYearFeb2024AndRegularFeb2025() {
        LocalDateTime now = LocalDateTime.of(2026, 12, 15, 12, 0);
        ResolvedWindow leapFeb = AnalyticsTimeWindow.resolve(
            "MONTH", "2024-02-15", null, null, "DAY", null, null, now
        );
        ResolvedWindow normalFeb = AnalyticsTimeWindow.resolve(
            "MONTH", "2025-02-15", null, null, "DAY", null, null, now
        );

        assertThat(leapFeb.buckets()).hasSize(29);
        assertThat(normalFeb.buckets()).hasSize(28);
        assertThat(leapFeb.buckets().get(28).periodKey()).isEqualTo("2024-02-29");
    }

    @Test
    void resolveMonthComparisonMatchesSameElapsedTimeWhenOngoing() {
        LocalDateTime now = LocalDateTime.of(2026, 12, 15, 16, 0);
        ResolvedWindow month = AnalyticsTimeWindow.resolve(
            "MONTH", "2026-12-20", null, null, null, null, null, now
        );

        assertThat(month.startDate()).isEqualTo(LocalDate.of(2026, 12, 1));
        assertThat(month.endDate()).isEqualTo(LocalDate.of(2026, 12, 31));
        assertThat(month.previousComparisonStart()).isEqualTo(LocalDateTime.of(2026, 11, 1, 0, 0));
        assertThat(month.previousComparisonEnd()).isEqualTo(LocalDateTime.of(2026, 11, 15, 16, 0));
    }

    @Test
    void resolveYearSupports12MonthsAnd4Quarters() {
        LocalDateTime now = LocalDateTime.of(2026, 12, 15, 12, 0);
        ResolvedWindow monthly = AnalyticsTimeWindow.resolve(
            "YEAR", "2025-06-15", null, null, null, null, null, now
        );
        ResolvedWindow quarterly = AnalyticsTimeWindow.resolve(
            "YEAR", "2025-06-15", null, null, "QUARTER", null, null, now
        );

        assertThat(monthly.granularity()).isEqualTo(Granularity.MONTH);
        assertThat(monthly.buckets()).hasSize(12);
        assertThat(monthly.buckets().get(0).label()).isEqualTo("T1");
        assertThat(monthly.buckets().get(11).label()).isEqualTo("T12");

        assertThat(quarterly.granularity()).isEqualTo(Granularity.QUARTER);
        assertThat(quarterly.buckets()).hasSize(4);
        assertThat(quarterly.buckets().get(0).label()).isEqualTo("Q1");
        assertThat(quarterly.buckets().get(3).label()).isEqualTo("Q4");
    }

    @Test
    void resolveCustomAutoSelectsGranularityBySpan() {
        LocalDateTime now = LocalDateTime.of(2026, 12, 31, 12, 0);
        ResolvedWindow oneDay = AnalyticsTimeWindow.resolve("CUSTOM", null, "2026-12-10", "2026-12-10", null, null, null, now);
        ResolvedWindow tenDays = AnalyticsTimeWindow.resolve("CUSTOM", null, "2026-12-01", "2026-12-10", null, null, null, now);
        ResolvedWindow fortyDays = AnalyticsTimeWindow.resolve("CUSTOM", null, "2026-10-01", "2026-11-09", null, null, null, now);
        ResolvedWindow hundredDays = AnalyticsTimeWindow.resolve("CUSTOM", null, "2026-06-01", "2026-09-20", null, null, null, now);
        ResolvedWindow multiYear = AnalyticsTimeWindow.resolve("CUSTOM", null, "2024-01-01", "2025-06-30", null, null, null, now);

        assertThat(oneDay.granularity()).isEqualTo(Granularity.HOUR);
        assertThat(tenDays.granularity()).isEqualTo(Granularity.DAY);
        assertThat(fortyDays.granularity()).isEqualTo(Granularity.WEEK);
        assertThat(hundredDays.granularity()).isEqualTo(Granularity.MONTH);
        assertThat(multiYear.granularity()).isEqualTo(Granularity.QUARTER);
        assertThat(oneDay.periodType()).isEqualTo(PeriodType.CUSTOM);
    }

    @Test
    void switchingDayVsWeekGranularityInSameMonthKeepsExactRevenueSumAndFilters() {
        UUID branchId = UUID.randomUUID();
        Branch branch = new Branch();
        branch.setId(branchId);
        branch.setCode("Q1");
        branch.setName("PetCare Quận 1");
        branch.setCity("TP.HCM");
        branch.setDistrict("Quận 1");
        branch.setLat(10.77);
        branch.setLng(106.70);

        UUID otherBranchId = UUID.randomUUID();
        Branch otherBranch = new Branch();
        otherBranch.setId(otherBranchId);
        otherBranch.setCode("CG");
        otherBranch.setName("PetCare Cầu Giấy");
        otherBranch.setCity("Hà Nội");
        otherBranch.setDistrict("Cầu Giấy");
        otherBranch.setLat(21.03);
        otherBranch.setLng(105.79);

        UUID productId = UUID.randomUUID();
        Product product = new Product();
        product.setId(productId);
        product.setName("Pate Cá Hồi");
        product.setCategory("FOOD");
        product.setStockQty(20);

        UUID serviceId = UUID.randomUUID();
        PetService service = new PetService();
        service.setId(serviceId);
        service.setName("Tắm & Spa");
        service.setCategory("SPA");

        UUID user1 = UUID.randomUUID();
        Order o1 = makeOrder("PC-01", user1, "PAID", "MIXED_CROSS_SELL", "facebook", branchId,
            LocalDateTime.of(2025, 3, 2, 10, 0), new BigDecimal("450000"));
        Order o2 = makeOrder("PC-02", user1, "COMPLETED", "PRODUCT_ONLY", "google_seo", branchId,
            LocalDateTime.of(2025, 3, 18, 15, 0), new BigDecimal("250000"));
        o1.setPaymentMethod("PAY_AT_STORE");
        Order cancelled = makeOrder("PC-03", user1, "CANCELLED", "PRODUCT_ONLY", "facebook", branchId,
            LocalDateTime.of(2025, 3, 19, 11, 0), new BigDecimal("999000"));

        OrderItem item1 = new OrderItem();
        item1.setId(UUID.randomUUID());
        item1.setOrderId(o1.getId());
        item1.setProductId(productId);
        item1.setUnitPriceSnapshot(new BigDecimal("200000"));
        item1.setQuantity(1);

        OrderItem item2 = new OrderItem();
        item2.setId(UUID.randomUUID());
        item2.setOrderId(o2.getId());
        item2.setProductId(productId);
        item2.setUnitPriceSnapshot(new BigDecimal("250000"));
        item2.setQuantity(1);

        Booking bk1 = new Booking();
        bk1.setId(UUID.randomUUID());
        bk1.setOrderId(o1.getId());
        bk1.setBranchId(branchId);
        bk1.setServiceId(serviceId);
        bk1.setBookingDate(LocalDate.of(2025, 3, 2));
        bk1.setStartTime(LocalTime.of(10, 0));
        bk1.setEndTime(LocalTime.of(11, 0));
        bk1.setStatus("COMPLETED");
        bk1.setServicePriceSnapshot(new BigDecimal("300000"));

        AdminAnalyticsService analyticsService = createService(
            List.of(o1, o2, cancelled),
            List.of(item1, item2),
            List.of(bk1),
            List.of(branch, otherBranch),
            List.of(product),
            List.of(service)
        );

        AdminAnalyticsOverviewDto daily = analyticsService.getOverview(
            "MONTH", "2025-03-10", null, null, "DAY", null, "ALL", "ALL", "ALL", "ALL", null, true
        );
        AdminAnalyticsOverviewDto weekly = analyticsService.getOverview(
            "MONTH", "2025-03-10", null, null, "WEEK", null, "ALL", "ALL", "ALL", "ALL", null, true
        );

        assertThat(daily.resolvedStartDate()).isEqualTo("2025-03-01");
        assertThat(daily.resolvedEndDate()).isEqualTo("2025-03-31");
        assertThat(daily.revenueSeries()).hasSize(31);
        assertThat(weekly.resolvedGranularity()).isEqualTo("WEEK");

        BigDecimal dailySum = daily.revenueSeries().stream()
            .map(RevenuePointDto::revenue).filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal weeklySum = weekly.revenueSeries().stream()
            .map(RevenuePointDto::revenue).filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add);

        assertThat(daily.kpis().totalRevenue()).isEqualByComparingTo("700000");
        assertThat(weekly.kpis().totalRevenue()).isEqualByComparingTo("700000");
        assertThat(dailySum).isEqualByComparingTo(daily.kpis().totalRevenue());
        assertThat(weeklySum).isEqualByComparingTo(weekly.kpis().totalRevenue());
        assertThat(daily.kpis().revenueGrowthPct()).isNull();
        for (RevenuePointDto pt : daily.revenueSeries()) {
            assertThat(pt.productRevenue().add(pt.serviceRevenue())).isEqualByComparingTo(pt.revenue());
            assertThat(pt.vnpayRevenue().add(pt.storeRevenue())).isEqualByComparingTo(pt.revenue());
        }

        // This mixed order was discounted from 500,000 to 450,000. Every breakdown uses net amounts.
        assertThat(daily.categoryMix().stream().map(AdminDtos.CategoryMixItemDto::revenue)
            .reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("700000");
        assertThat(daily.topProducts().getFirst().revenue()).isEqualByComparingTo("430000");
        assertThat(daily.topServices().getFirst().revenue()).isEqualByComparingTo("270000");
        var spa = analyticsService.getOverview(
            "MONTH", "2025-03-10", null, null, "DAY", null, "ALL", "ALL", "SPA", "ALL", null, true
        );
        assertThat(spa.kpis().totalRevenue()).isEqualByComparingTo("270000");
        assertThat(spa.revenueSeries().get(1).vnpayRevenue()).isZero();
        assertThat(spa.revenueSeries().get(1).storeRevenue()).isEqualByComparingTo("270000");
        assertThat(spa.revenueSeries().get(1).productRevenue()).isEqualByComparingTo("0");
        assertThat(spa.revenueSeries().get(1).serviceRevenue()).isEqualByComparingTo("270000");
        assertThat(spa.safety().monthlyTrend()).hasSize(31);
        assertThat(spa.safety().recentAlerts()).isEmpty();

        // Cross-filtering by utmSource, branchId, segment, category narrows series & KPI accurately
        AdminAnalyticsOverviewDto fbOnly = analyticsService.getOverview(
            "MONTH", "2025-03-10", null, null, "DAY", null, branchId.toString(), "facebook", "ALL", "CROSS_SELL", null, true
        );
        assertThat(fbOnly.kpis().totalRevenue()).isEqualByComparingTo("450000");

        AdminAnalyticsOverviewDto otherBrEmpty = analyticsService.getOverview(
            "MONTH", "2025-03-10", null, null, "DAY", null, otherBranchId.toString(), "ALL", "ALL", "ALL", null, true
        );
        assertThat(otherBrEmpty.kpis().totalRevenue()).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    void releasedBookingsRemainInTheServiceIncidentCountsButNotInRevenue() {
        var service = new PetService();
        service.setId(UUID.randomUUID());
        service.setCategory("SPA");
        service.setName("Spa");
        var orders = List.of("FAILED", "CANCELLED", "PAID").stream().map(status ->
            makeOrder(status, UUID.randomUUID(), status, "BOOKING_ONLY", "direct", UUID.randomUUID(),
                LocalDateTime.of(2025, 3, 2, 10, 0), BigDecimal.TEN)).toList();
        var bookings = orders.stream().map(order -> {
            var booking = new Booking();
            booking.setId(UUID.randomUUID());
            booking.setOrderId(order.getId());
            booking.setServiceId(service.getId());
            booking.setStatus("CANCELLED");
            return booking;
        }).toList();
        var report = createService(orders, List.of(), bookings, List.of(), List.of(), List.of(service))
            .getOverview("DAY", "2025-03-02", null, null, "HOUR", null, "ALL", "ALL", "SPA", "ALL", null, true);
        assertThat(report.kpis().totalOrders()).isEqualTo(2);
        assertThat(report.kpis().totalRevenue()).isZero();
        assertThat(report.safety().failedOrders()).isEqualTo(1);
        assertThat(report.safety().cancelledOrders()).isEqualTo(1);
    }

    @Test
    void cancellationSpikeRequiresBaselineAndAtLeastThreeCancelledOrders() {
        UUID customer = UUID.randomUUID();
        UUID branch = UUID.randomUUID();
        LocalDateTime first = LocalDateTime.of(2025, 3, 2, 10, 0);
        var previous = makeOrder("previous", customer, "PAID", "PRODUCT_ONLY", "direct", branch, first.minusDays(1), BigDecimal.TEN);
        var cancelled = java.util.stream.IntStream.range(0, 3)
            .mapToObj(i -> makeOrder("cancel-" + i, customer, "CANCELLED", "PRODUCT_ONLY", "direct", branch,
                first.plusHours(i), BigDecimal.TEN)).toList();
        var orders = new java.util.ArrayList<>(cancelled);
        assertThat(safetyForDay(orders).cancellationSpike()).isFalse();
        orders.add(previous);
        var result = safetyForDay(orders);
        assertThat(result.cancellationSpike()).isTrue();
        assertThat(result.previousCancelRatePct()).isZero();
        assertThat(result.cancelledOrders()).isEqualTo(3);
        assertThat(result.recentAlerts()).extracting(AdminDtos.SafetyAlertItemDto::id).containsExactly("cancel-spike");
        orders.removeFirst();
        assertThat(safetyForDay(orders).cancellationSpike()).isFalse();
    }

    private AdminDtos.OperationalSafetyDto safetyForDay(List<Order> orders) {
        return createService(orders, List.of(), List.of(), List.of(), List.of(), List.of())
            .getOverview("DAY", "2025-03-02", null, null, "HOUR", null, "ALL", "ALL", "ALL", "ALL", null, true)
            .safety();
    }

    @Test
    void currentDayReturnsNullForFutureHoursAndZeroForElapsedEmptyHours() {
        AdminAnalyticsService analyticsService = createService(
            List.of(), List.of(), List.of(), List.of(), List.of(), List.of()
        );

        String today = LocalDate.now(AnalyticsTimeWindow.VN_ZONE).toString();
        AdminAnalyticsOverviewDto res = analyticsService.getOverview(
            "DAY", today, null, null, "HOUR", null, "ALL", "ALL", "ALL", "ALL", null, true
        );

        assertThat(res.revenueSeries()).hasSize(24);
        assertThat(res.revenueSeries().get(0).revenue()).isEqualByComparingTo(BigDecimal.ZERO);
        int currentHour = LocalDateTime.now(AnalyticsTimeWindow.VN_ZONE).getHour();
        if (currentHour < 23) {
            assertThat(res.revenueSeries().get(23).revenue()).isNull();
            assertThat(res.revenueSeries().get(23).orders()).isNull();
        }
        assertThat(res.kpis().totalRevenue()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(res.kpis().revenueGrowthPct()).isEqualTo(0.0);
    }

    private Order makeOrder(
        String code, UUID userId, String status, String orderType, String utm, UUID branchId,
        LocalDateTime createdAt, BigDecimal totalAmount
    ) {
        Order o = new Order();
        o.setId(UUID.randomUUID());
        o.setOrderCode(code);
        o.setUserId(userId);
        o.setStatus(status);
        o.setOrderType(orderType);
        o.setUtmSource(utm);
        o.setPickupBranchId(branchId);
        o.setCreatedAt(createdAt);
        o.setTotalAmount(totalAmount);
        o.setSubtotal(totalAmount);
        o.setDeliveryMethod("PICKUP");
        return o;
    }
}
