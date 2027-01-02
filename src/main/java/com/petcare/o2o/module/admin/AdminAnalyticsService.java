package com.petcare.o2o.module.admin;

import static com.petcare.o2o.module.admin.AnalyticsOrderFilters.normalizeUtm;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.petcare.o2o.module.admin.AdminDtos.ActionItemsDto;
import com.petcare.o2o.module.admin.AdminDtos.AdminAnalyticsOverviewDto;
import com.petcare.o2o.module.admin.AdminDtos.AnalyticsKpisDto;
import com.petcare.o2o.module.admin.AdminDtos.BranchDistributionItemDto;
import com.petcare.o2o.module.admin.AdminDtos.CategoryMixItemDto;
import com.petcare.o2o.module.admin.AdminDtos.ClvSegmentItemDto;
import com.petcare.o2o.module.admin.AdminDtos.ConversionFunnelDto;
import com.petcare.o2o.module.admin.AdminDtos.CrossSellBreakdownItemDto;
import com.petcare.o2o.module.admin.AdminDtos.CustomerRetentionPointDto;
import com.petcare.o2o.module.admin.AdminDtos.FulfillmentPointDto;
import com.petcare.o2o.module.admin.AdminDtos.HeatmapBranchDto;
import com.petcare.o2o.module.admin.AdminDtos.MonthlyRevenuePointDto;
import com.petcare.o2o.module.admin.AdminDtos.OperationalSafetyDto;
import com.petcare.o2o.module.admin.AdminDtos.RevenuePointDto;
import com.petcare.o2o.module.admin.AdminDtos.SafetyAlertItemDto;
import com.petcare.o2o.module.admin.AdminDtos.SafetyMonthlyPointDto;
import com.petcare.o2o.module.admin.AdminDtos.TimeSlotHeatmapCellDto;
import com.petcare.o2o.module.admin.AdminDtos.TopPerformerItemDto;
import com.petcare.o2o.module.admin.AdminDtos.UtmAttributionItemDto;
import com.petcare.o2o.module.admin.AnalyticsTimeWindow.Granularity;
import com.petcare.o2o.module.admin.AnalyticsTimeWindow.PeriodType;
import com.petcare.o2o.module.admin.AnalyticsTimeWindow.ResolvedWindow;
import com.petcare.o2o.module.admin.AnalyticsTimeWindow.TimeBucket;
import com.petcare.o2o.module.auth.SecurityAuditLog;
import com.petcare.o2o.module.auth.SecurityAuditLogRepository;
import com.petcare.o2o.module.booking.Booking;
import com.petcare.o2o.module.booking.BookingRepository;
import com.petcare.o2o.module.branch.Branch;
import com.petcare.o2o.module.branch.BranchRepository;
import com.petcare.o2o.module.branch.BranchTimeSlot;
import com.petcare.o2o.module.branch.BranchTimeSlotRepository;
import com.petcare.o2o.module.catalog.PetService;
import com.petcare.o2o.module.catalog.PetServiceRepository;
import com.petcare.o2o.module.catalog.Product;
import com.petcare.o2o.module.catalog.ProductRepository;
import com.petcare.o2o.module.order.Order;
import com.petcare.o2o.module.order.OrderItem;
import com.petcare.o2o.module.order.OrderItemRepository;
import com.petcare.o2o.module.order.OrderRepository;
import com.petcare.o2o.module.tracking.TrackingEvent;
import com.petcare.o2o.module.tracking.TrackingEventRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminAnalyticsService {

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ISO_LOCAL_DATE;
    private static final DateTimeFormatter MONTH_KEY_FMT = DateTimeFormatter.ofPattern("yyyy-MM");
    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");
    private static final Map<String, String> UTM_LABELS = Map.of(
        "facebook", "Facebook Ads",
        "google_seo", "Google SEO",
        "tiktok", "TikTok Video",
        "affiliate", "Affiliate CTV",
        "email", "Email Nhắc lịch",
        "direct", "Truy cập trực tiếp"
    );
    private static final Map<String, String> CATEGORY_LABELS = Map.ofEntries(
        Map.entry("FOOD", "Thức ăn dinh dưỡng"),
        Map.entry("ACCESSORY", "Phụ kiện"),
        Map.entry("HYGIENE", "Vệ sinh & Chăm sóc"),
        Map.entry("HEALTH", "Sức khỏe thú y"),
        Map.entry("TOY", "Đồ chơi"),
        Map.entry("SPA", "Tắm & Thư giãn Spa"),
        Map.entry("GROOMING", "Cắt tỉa Tạo kiểu"),
        Map.entry("VET_CHECKUP", "Khám Thú y định kỳ"),
        Map.entry("VACCINATION", "Tiêm phòng Vaccine"),
        Map.entry("HOTEL", "Khách sạn Thú cưng")
    );
    private static final Set<String> PRODUCT_CATEGORIES = Set.of(
        "FOOD", "ACCESSORY", "HYGIENE", "HEALTH", "TOY"
    );
    private static final Set<String> SERVICE_CATEGORIES = Set.of(
        "SPA", "GROOMING", "VET_CHECKUP", "VACCINATION", "HOTEL"
    );

    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final BookingRepository bookingRepository;
    private final BranchRepository branchRepository;
    private final BranchTimeSlotRepository slotRepository;
    private final ProductRepository productRepository;
    private final PetServiceRepository petServiceRepository;
    private final TrackingEventRepository trackingEventRepository;
    private final SecurityAuditLogRepository auditLogRepository;
    private final ObjectMapper objectMapper;

    public AdminAnalyticsService(
        OrderRepository orderRepository,
        OrderItemRepository orderItemRepository,
        BookingRepository bookingRepository,
        BranchRepository branchRepository,
        BranchTimeSlotRepository slotRepository,
        ProductRepository productRepository,
        PetServiceRepository petServiceRepository,
        TrackingEventRepository trackingEventRepository,
        SecurityAuditLogRepository auditLogRepository,
        ObjectMapper objectMapper
    ) {
        this.orderRepository = orderRepository;
        this.orderItemRepository = orderItemRepository;
        this.bookingRepository = bookingRepository;
        this.branchRepository = branchRepository;
        this.slotRepository = slotRepository;
        this.productRepository = productRepository;
        this.petServiceRepository = petServiceRepository;
        this.trackingEventRepository = trackingEventRepository;
        this.auditLogRepository = auditLogRepository;
        this.objectMapper = objectMapper;
    }

    @Transactional(readOnly = true)
    public AdminAnalyticsOverviewDto getOverview(
        String range,
        String branchIdFilter,
        String utmSourceFilter,
        String selectedMonth,
        boolean includeAlertDetails
    ) {
        return getOverview(
            null, null, null, null, null, range,
            branchIdFilter, utmSourceFilter, "ALL", "ALL", selectedMonth, includeAlertDetails
        );
    }

    @Transactional(readOnly = true)
    public AdminAnalyticsOverviewDto getOverview(
        String periodType,
        String anchorDate,
        String startDate,
        String endDate,
        String groupBy,
        String legacyRange,
        String branchIdFilter,
        String utmSourceFilter,
        String categoryFilter,
        String segmentFilter,
        String selectedMonth,
        boolean includeAlertDetails
    ) {
        ResolvedWindow window = AnalyticsTimeWindow.resolve(
            periodType, anchorDate, startDate, endDate, groupBy, legacyRange, selectedMonth, null
        );
        LocalDateTime windowStart = window.startDate().atStartOfDay();
        LocalDateTime windowEnd = window.endDate().atTime(LocalTime.MAX);

        List<Branch> branches = branchRepository.findAllByOrderByCodeAsc();
        Map<UUID, Branch> branchMap = branches.stream().collect(Collectors.toMap(Branch::getId, b -> b));
        List<Product> allProducts = productRepository.findAll();
        Map<UUID, Product> productMap = allProducts.stream().collect(Collectors.toMap(Product::getId, p -> p));
        List<PetService> allServices = petServiceRepository.findAll();
        Map<UUID, PetService> serviceMap = allServices.stream().collect(Collectors.toMap(PetService::getId, s -> s));

        // Only legacy clients need the six-month history. Keep live queues independent of the selected period.
        LocalDateTime historyStart = window.previousComparisonStart();
        if (periodType == null) {
            LocalDateTime legacyStart = YearMonth.from(window.endDate()).minusMonths(5).atDay(1).atStartOfDay();
            if (legacyStart.isBefore(historyStart)) historyStart = legacyStart;
        }
        List<Order> allOrders = orderRepository.findForAnalytics(historyStart, windowEnd, window.startDate(), window.endDate());
        List<UUID> orderIds = allOrders.stream().map(Order::getId).toList();
        List<OrderItem> allItems = orderIds.isEmpty() ? List.of() : orderItemRepository.findByOrderIdIn(orderIds);
        List<Booking> allBookings = orderIds.isEmpty() ? List.of() : bookingRepository.findByOrderIdIn(orderIds);
        Map<UUID, List<OrderItem>> itemsByOrder = allItems.stream().collect(Collectors.groupingBy(OrderItem::getOrderId));
        Map<UUID, List<Booking>> bookingsByOrder = allBookings.stream().collect(Collectors.groupingBy(Booking::getOrderId));

        UUID resolvedBranchUuid = resolveBranchUuid(branchIdFilter, branches);
        boolean unassignedBranch = AnalyticsOrderFilters.UNASSIGNED_BRANCH.equalsIgnoreCase(branchIdFilter);
        String selectedBranchId = unassignedBranch ? AnalyticsOrderFilters.UNASSIGNED_BRANCH
            : resolvedBranchUuid == null ? null : resolvedBranchUuid.toString();
        Map<UUID, String> reportingBranches = allOrders.stream().collect(Collectors.toMap(Order::getId,
            o -> AnalyticsOrderFilters.reportingBranch(o.getPickupBranchId(),
                bookingsByOrder.getOrDefault(o.getId(), List.of()))));
        boolean hasUtmFilter = utmSourceFilter != null && !utmSourceFilter.isBlank() && !"ALL".equalsIgnoreCase(utmSourceFilter);
        String normCat = categoryFilter != null && !categoryFilter.isBlank() && !"ALL".equalsIgnoreCase(categoryFilter)
            ? categoryFilter.trim().toUpperCase(Locale.ROOT)
            : "ALL";
        String normSeg = segmentFilter != null && !segmentFilter.isBlank() && !"ALL".equalsIgnoreCase(segmentFilter)
            ? segmentFilter.trim().toUpperCase(Locale.ROOT)
            : "ALL";

        AnalyticsRevenue amounts = new AnalyticsRevenue(
            allOrders, normCat, itemsByOrder, bookingsByOrder, productMap, serviceMap
        );

        // Base filter helper (branch, utm, category, segment)
        List<Order> ordersInWindowAll = allOrders.stream()
            .filter(o -> !o.getCreatedAt().isBefore(windowStart) && !o.getCreatedAt().isAfter(windowEnd))
            .toList();

        List<Order> ordersAfterBranchUtmCatSeg = ordersInWindowAll.stream()
            .filter(o -> !hasUtmFilter || utmSourceFilter.equalsIgnoreCase(normalizeUtm(o.getUtmSource())))
            .filter(o -> selectedBranchId == null || selectedBranchId.equals(reportingBranches.get(o.getId())))
            .filter(o -> matchesCategory(o, normCat, itemsByOrder, bookingsByOrder, productMap, serviceMap))
            .filter(o -> matchesSegment(o, normSeg, itemsByOrder, bookingsByOrder))
            .toList();

        List<Order> validOrders = ordersAfterBranchUtmCatSeg.stream()
            .filter(Order::recognizesRevenue)
            .toList();

        // Time-bucketed revenue & channel series
        List<RevenuePointDto> revenueSeries = buildRevenueSeries(
            window, validOrders, itemsByOrder, bookingsByOrder, amounts
        );

        // Sum revenue & orders directly from series points so chart & KPI agree 100%
        BigDecimal totalRevenue = revenueSeries.stream()
            .map(RevenuePointDto::revenue)
            .filter(Objects::nonNull)
            .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal processingOrderValue = ordersAfterBranchUtmCatSeg.stream()
            .filter(o -> "PROCESSING".equals(o.getStatus()) && !o.recognizesRevenue())
            .map(amounts::total)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        int completedOrders = (int) ordersAfterBranchUtmCatSeg.stream()
            .filter(o -> "COMPLETED".equals(o.getStatus()))
            .count();
        int totalOrders = ordersAfterBranchUtmCatSeg.size();
        int crossSellCount = (int) validOrders.stream()
            .filter(o -> isCrossSellOrder(o, itemsByOrder, bookingsByOrder))
            .count();
        double mixedOrderSharePct = validOrders.isEmpty()
            ? 0.0
            : roundOneDecimal((crossSellCount * 100.0) / validOrders.size());

        // Same elapsed point-in-time period comparison
        BigDecimal currWindowCmpRev = allOrders.stream()
            .filter(o -> !o.getCreatedAt().isBefore(windowStart) && !o.getCreatedAt().isAfter(window.currentComparisonEnd()))
            .filter(Order::recognizesRevenue)
            .filter(o -> !hasUtmFilter || utmSourceFilter.equalsIgnoreCase(normalizeUtm(o.getUtmSource())))
            .filter(o -> selectedBranchId == null || selectedBranchId.equals(reportingBranches.get(o.getId())))
            .filter(o -> matchesCategory(o, normCat, itemsByOrder, bookingsByOrder, productMap, serviceMap))
            .filter(o -> matchesSegment(o, normSeg, itemsByOrder, bookingsByOrder))
            .map(amounts::total)
            .reduce(BigDecimal.ZERO, BigDecimal::add);

        List<Order> previousOrders = allOrders.stream()
            .filter(o -> !o.getCreatedAt().isBefore(window.previousComparisonStart()) && !o.getCreatedAt().isAfter(window.previousComparisonEnd()))
            .filter(o -> !hasUtmFilter || utmSourceFilter.equalsIgnoreCase(normalizeUtm(o.getUtmSource())))
            .filter(o -> selectedBranchId == null || selectedBranchId.equals(reportingBranches.get(o.getId())))
            .filter(o -> matchesCategory(o, normCat, itemsByOrder, bookingsByOrder, productMap, serviceMap))
            .filter(o -> matchesSegment(o, normSeg, itemsByOrder, bookingsByOrder))
            .toList();
        BigDecimal previousRevenue = previousOrders.stream()
            .filter(Order::recognizesRevenue)
            .map(amounts::total)
            .reduce(BigDecimal.ZERO, BigDecimal::add);

        Double growthPct = null;
        if (previousRevenue.compareTo(BigDecimal.ZERO) > 0) {
            growthPct = roundOneDecimal(
                currWindowCmpRev.subtract(previousRevenue)
                    .multiply(BigDecimal.valueOf(100))
                    .divide(previousRevenue, 4, RoundingMode.HALF_UP)
                    .doubleValue()
            );
        } else if (currWindowCmpRev.compareTo(BigDecimal.ZERO) == 0) {
            growthPct = 0.0;
        }

        // Cross-sell breakdown computed BEFORE segment filter so CrossSell bars remain selectable
        List<Order> validOrdersBeforeSegment = ordersInWindowAll.stream()
            .filter(o -> !hasUtmFilter || utmSourceFilter.equalsIgnoreCase(normalizeUtm(o.getUtmSource())))
            .filter(o -> selectedBranchId == null || selectedBranchId.equals(reportingBranches.get(o.getId())))
            .filter(o -> matchesCategory(o, normCat, itemsByOrder, bookingsByOrder, productMap, serviceMap))
            .filter(Order::recognizesRevenue)
            .toList();
        List<CrossSellBreakdownItemDto> crossSell = buildCrossSellBreakdown(
            validOrdersBeforeSegment, itemsByOrder, bookingsByOrder, amounts
        );
        BigDecimal crossSellAov = crossSell.stream()
            .filter(c -> "CROSS_SELL".equals(c.segment()))
            .map(CrossSellBreakdownItemDto::avgOrderValue)
            .findFirst().orElse(BigDecimal.ZERO);
        BigDecimal bookingOnlyAov = crossSell.stream()
            .filter(c -> "BOOKING_ONLY".equals(c.segment()))
            .map(CrossSellBreakdownItemDto::avgOrderValue)
            .findFirst().orElse(BigDecimal.ZERO);
        BigDecimal baselineAov = bookingOnlyAov.compareTo(BigDecimal.ZERO) > 0
            ? bookingOnlyAov
            : crossSell.stream()
                .filter(c -> "PRODUCT_ONLY".equals(c.segment()))
                .map(CrossSellBreakdownItemDto::avgOrderValue)
                .findFirst().orElse(BigDecimal.ZERO);
        double crossSellAovLiftPct = (baselineAov.compareTo(BigDecimal.ZERO) > 0 && crossSellAov.compareTo(BigDecimal.ZERO) > 0)
            ? roundOneDecimal(
                crossSellAov.subtract(baselineAov)
                    .multiply(BigDecimal.valueOf(100))
                    .divide(baselineAov, 4, RoundingMode.HALF_UP)
                    .doubleValue()
            )
            : 0.0;

        // The cohort follows the filters. Lifetime spend includes all earlier purchases across channels.
        Set<UUID> customers = validOrders.stream().map(Order::getUserId).collect(Collectors.toSet());
        List<OrderRepository.CustomerValue> lifetime = customers.isEmpty() ? List.of()
            : orderRepository.lifetimeValues(customers, window.endDate().plusDays(1).atStartOfDay());
        BigDecimal lifetimeRevenue = lifetime.stream().map(OrderRepository.CustomerValue::getSpend)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        List<ClvSegmentItemDto> clvSegments = buildClvSegments(lifetime, lifetimeRevenue);
        BigDecimal avgClv = average(lifetimeRevenue, lifetime.size());
        BigDecimal avgPeriodSpend = average(totalRevenue, customers.size());

        Set<UUID> bookingCustomers = new HashSet<>();
        Set<UUID> accessoryCustomers = new HashSet<>();
        Set<UUID> mixedCustomers = new HashSet<>();
        for (Order o : validOrdersBeforeSegment) {
            if (bookingsByOrder.getOrDefault(o.getId(), List.of()).stream()
                .noneMatch(b -> !"CANCELLED".equals(b.getStatus()))) continue;
            bookingCustomers.add(o.getUserId());
            List<OrderItem> items = itemsByOrder.getOrDefault(o.getId(), List.of());
            if (!items.isEmpty()) mixedCustomers.add(o.getUserId());
            if (items.stream().map(i -> productMap.get(i.getProductId())).filter(Objects::nonNull)
                    .anyMatch(p -> "ACCESSORY".equals(p.getCategory()))) {
                accessoryCustomers.add(o.getUserId());
            }
        }
        double crossSellRatePct = bookingCustomers.isEmpty() ? 0
            : roundOneDecimal(100.0 * accessoryCustomers.size() / bookingCustomers.size());

        // Category Mix computed BEFORE category filter so slices stay visible for cross-filtering
        List<Order> validOrdersBeforeCat = ordersInWindowAll.stream()
            .filter(o -> !hasUtmFilter || utmSourceFilter.equalsIgnoreCase(normalizeUtm(o.getUtmSource())))
            .filter(o -> selectedBranchId == null || selectedBranchId.equals(reportingBranches.get(o.getId())))
            .filter(o -> matchesSegment(o, normSeg, itemsByOrder, bookingsByOrder))
            .filter(Order::recognizesRevenue)
            .toList();
        List<CategoryMixItemDto> categoryMix = buildCategoryMix(
            validOrdersBeforeCat, itemsByOrder, bookingsByOrder, productMap, serviceMap, amounts
        );

        // Geo / Heatmap orders computed BEFORE branchId filter so all branches stay comparable
        List<Order> ordersBeforeBranch = ordersInWindowAll.stream()
            .filter(o -> !hasUtmFilter || utmSourceFilter.equalsIgnoreCase(normalizeUtm(o.getUtmSource())))
            .filter(o -> matchesCategory(o, normCat, itemsByOrder, bookingsByOrder, productMap, serviceMap))
            .filter(o -> matchesSegment(o, normSeg, itemsByOrder, bookingsByOrder))
            .toList();
        List<HeatmapBranchDto> heatmapBranches = branches.stream()
            .map(b -> new HeatmapBranchDto(b.getId().toString(), shortenBranch(b)))
            .toList();
        List<BranchTimeSlot> slots = slotRepository.findBySlotDateBetween(window.startDate(), window.endDate());
        List<String> hours = slots.stream().map(slot -> slot.getStartTime().format(HH_MM)).distinct().sorted().toList();
        Map<UUID, Order> serviceOrders = allOrders.stream()
            .filter(o -> !Set.of("FAILED", "CANCELLED").contains(o.getStatus()))
            .filter(o -> !hasUtmFilter || utmSourceFilter.equalsIgnoreCase(normalizeUtm(o.getUtmSource())))
            .filter(o -> matchesCategory(o, normCat, itemsByOrder, bookingsByOrder, productMap, serviceMap))
            .filter(o -> matchesSegment(o, normSeg, itemsByOrder, bookingsByOrder))
            .collect(Collectors.toMap(Order::getId, o -> o));
        List<TimeSlotHeatmapCellDto> heatmapCells = buildHeatmapCells(
            branches, allBookings, serviceOrders, slots, hours, normCat, serviceMap, amounts
        );
        List<TimeSlotHeatmapCellDto> relevantHeatmapCells = selectedBranchId == null
            ? heatmapCells
            : heatmapCells.stream().filter(c -> selectedBranchId.equals(c.branchId())).toList();
        int bookedSlots = relevantHeatmapCells.stream().mapToInt(TimeSlotHeatmapCellDto::bookings).sum();
        int slotCapacity = relevantHeatmapCells.stream().mapToInt(TimeSlotHeatmapCellDto::capacity).sum();
        double avgUtilizationPct = utilization(bookedSlots, slotCapacity);

        List<BranchDistributionItemDto> branchDistribution = buildBranchDistribution(
            branches, ordersBeforeBranch, heatmapCells, bookingsByOrder, reportingBranches, amounts
        );

        // Current real-time operational queues & inventory alerts (filtered by branch/category when active)
        int processingOrders = (int) allOrders.stream()
            .filter(o -> Set.of("PROCESSING", "PAID").contains(o.getStatus()))
            .filter(o -> selectedBranchId == null || selectedBranchId.equals(reportingBranches.get(o.getId())))
            .filter(o -> matchesCategory(o, normCat, itemsByOrder, bookingsByOrder, productMap, serviceMap))
            .count();
        int pendingOrders = (int) allOrders.stream()
            .filter(o -> "PENDING_PAYMENT".equals(o.getStatus()))
            .filter(o -> selectedBranchId == null || selectedBranchId.equals(reportingBranches.get(o.getId())))
            .filter(o -> matchesCategory(o, normCat, itemsByOrder, bookingsByOrder, productMap, serviceMap))
            .count();
        int lowStockProducts = (int) allProducts.stream()
            .filter(p -> "ALL".equals(normCat) || normCat.equalsIgnoreCase(p.getCategory()))
            .filter(p -> p.getStockQty() > 0 && p.getStockQty() <= 5)
            .count();
        int outOfStockProducts = (int) allProducts.stream()
            .filter(p -> "ALL".equals(normCat) || normCat.equalsIgnoreCase(p.getCategory()))
            .filter(p -> p.getStockQty() <= 0)
            .count();

        // UTM attribution (scoped BEFORE utmFilter so channel bars stay clickable)
        List<Order> utmBaseOrders = ordersInWindowAll.stream()
            .filter(o -> selectedBranchId == null || selectedBranchId.equals(reportingBranches.get(o.getId())))
            .filter(o -> matchesCategory(o, normCat, itemsByOrder, bookingsByOrder, productMap, serviceMap))
            .filter(o -> matchesSegment(o, normSeg, itemsByOrder, bookingsByOrder))
            .toList();

        List<TrackingEvent> windowEvents = trackingEventRepository.findByOccurredAtBetween(windowStart, windowEnd);
        List<TrackingEvent> scopedEvents = filterSessions(
            windowEvents, utmBaseOrders, branchMap.get(resolvedBranchUuid), unassignedBranch, normCat, normSeg, allProducts, allServices
        );
        List<UtmAttributionItemDto> utmAttribution = buildUtmAttribution(utmBaseOrders, scopedEvents, amounts);
        List<TrackingEvent> filteredEvents = scopedEvents.stream()
            .filter(event -> !hasUtmFilter || utmSourceFilter.equalsIgnoreCase(normalizeUtm(event.getUtmSource())))
            .toList();
        ConversionFunnelDto funnel = ConversionFunnel.summarize(filteredEvents, ordersAfterBranchUtmCatSeg);

        // Top & Slow products/services strictly in the selected period & filters
        List<TopPerformerItemDto> topProducts = buildProductPerformers(validOrders, allProducts, itemsByOrder, normCat, amounts, false);
        List<TopPerformerItemDto> slowProducts = buildProductPerformers(validOrders, allProducts, itemsByOrder, normCat, amounts, true);
        List<TopPerformerItemDto> topServices = buildServicePerformers(validOrders, allServices, bookingsByOrder, normCat, amounts, false);
        List<TopPerformerItemDto> slowServices = buildServicePerformers(validOrders, allServices, bookingsByOrder, normCat, amounts, true);

        // Fulfillment SLA aligned to window buckets
        List<FulfillmentPointDto> fulfillmentSla = buildFulfillmentSla(window, ordersAfterBranchUtmCatSeg);

        // Customer Retention aligned to elapsed window buckets
        List<CustomerRetentionPointDto> customerRetention = buildCustomerRetention(
            window, validOrders
        );

        // Backward-compatible monthlyTrend list
        List<MonthlyRevenuePointDto> monthlyTrend = buildBackwardCompatibleMonthlyTrend(
            revenueSeries, allOrders, window, selectedBranchId, reportingBranches, utmSourceFilter, hasUtmFilter, normCat, normSeg,
            itemsByOrder, bookingsByOrder, productMap, serviceMap, amounts, periodType == null
        );

        OperationalSafetyDto safety = buildOperationalSafety(
            ordersAfterBranchUtmCatSeg, previousOrders, filteredEvents, window, includeAlertDetails
        );

        AnalyticsKpisDto kpis = new AnalyticsKpisDto(
            totalRevenue,
            processingOrderValue,
            previousRevenue,
            growthPct,
            window.comparisonLabel(),
            totalOrders,
            completedOrders,
            crossSellRatePct,
            crossSellAovLiftPct,
            avgUtilizationPct,
            bookedSlots, slotCapacity,
            bookingCustomers.size(), accessoryCustomers.size(), mixedCustomers.size(),
            mixedOrderSharePct, avgPeriodSpend,
            avgClv
        );
        ActionItemsDto actionItems = new ActionItemsDto(
            processingOrders, pendingOrders, lowStockProducts, outOfStockProducts
        );

        return new AdminAnalyticsOverviewDto(
            kpis,
            actionItems,
            monthlyTrend,
            revenueSeries,
            window.periodType().name(),
            window.anchorDate().format(DATE_FMT),
            window.startDate().format(DATE_FMT),
            window.endDate().format(DATE_FMT),
            window.granularity().name(),
            utmAttribution,
            heatmapBranches,
            hours,
            heatmapCells,
            crossSell,
            clvSegments,
            topProducts,
            slowProducts,
            topServices,
            slowServices,
            categoryMix,
            branchDistribution,
            fulfillmentSla,
            customerRetention,
            safety,
            funnel
        );
    }

    private List<RevenuePointDto> buildRevenueSeries(
        ResolvedWindow window,
        List<Order> validOrders,
        Map<UUID, List<OrderItem>> itemsByOrder,
        Map<UUID, List<Booking>> bookingsByOrder,
        AnalyticsRevenue amounts
    ) {
        List<RevenuePointDto> points = new ArrayList<>();
        BigDecimal prevElapsedRev = null;

        // Buckets are chronological and disjoint. Scan orders once after sorting.
        List<Order> chronological = validOrders.stream().sorted(Comparator.comparing(Order::getCreatedAt)).toList();
        int cursor = 0;
        for (TimeBucket b : window.buckets()) {
            while (cursor < chronological.size() && chronological.get(cursor).getCreatedAt().isBefore(b.start())) cursor++;
            int first = cursor;
            while (cursor < chronological.size() && !chronological.get(cursor).getCreatedAt().isAfter(b.endInclusive())) cursor++;
            List<Order> bucketOrders = chronological.subList(first, cursor);

            boolean treatAsFuture = b.isFuture() && bucketOrders.isEmpty();
            if (treatAsFuture) {
                points.add(new RevenuePointDto(
                    b.periodKey(),
                    b.label(),
                    b.fullLabel(),
                    b.start().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME),
                    b.endInclusive().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME),
                    null, null, null, null, null, null, null, null, null, null
                ));
                continue;
            }

            BigDecimal rev = BigDecimal.ZERO;
            BigDecimal prodRev = BigDecimal.ZERO;
            BigDecimal srvRev = BigDecimal.ZERO;
            BigDecimal vnpayRev = BigDecimal.ZERO;
            BigDecimal storeRev = BigDecimal.ZERO;
            BigDecimal codRev = BigDecimal.ZERO;
            int crossCount = 0;

            for (Order o : bucketOrders) {
                AnalyticsRevenue.Split split = amounts.split(o);
                rev = rev.add(split.total());
                prodRev = prodRev.add(split.productRevenue());
                srvRev = srvRev.add(split.serviceRevenue());
                if ("COD".equals(o.effectivePaymentMethod())) {
                    codRev = codRev.add(split.total());
                } else if ("PAY_AT_STORE".equals(o.effectivePaymentMethod())) {
                    storeRev = storeRev.add(split.total());
                } else {
                    vnpayRev = vnpayRev.add(split.total());
                }
                if (isCrossSellOrder(o, itemsByOrder, bookingsByOrder)) {
                    crossCount += 1;
                }
            }

            int count = bucketOrders.size();
            BigDecimal aov = count > 0
                ? rev.divide(BigDecimal.valueOf(count), 0, RoundingMode.HALF_UP)
                : BigDecimal.ZERO;

            Double bucketGrowth = null;
            if (prevElapsedRev != null && prevElapsedRev.compareTo(BigDecimal.ZERO) > 0) {
                bucketGrowth = roundOneDecimal(
                    rev.subtract(prevElapsedRev)
                        .multiply(BigDecimal.valueOf(100))
                        .divide(prevElapsedRev, 4, RoundingMode.HALF_UP)
                        .doubleValue()
                );
            }
            prevElapsedRev = rev;

            points.add(new RevenuePointDto(
                b.periodKey(),
                b.label(),
                b.fullLabel(),
                b.start().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME),
                b.endInclusive().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME),
                rev,
                count,
                prodRev,
                srvRev,
                vnpayRev,
                storeRev,
                codRev,
                aov,
                crossCount,
                bucketGrowth
            ));
        }
        return points;
    }

    private List<MonthlyRevenuePointDto> buildBackwardCompatibleMonthlyTrend(
        List<RevenuePointDto> revenueSeries,
        List<Order> allOrders,
        ResolvedWindow window,
        String selectedBranchId,
        Map<UUID, String> reportingBranches,
        String utmSourceFilter,
        boolean hasUtmFilter,
        String normCat,
        String normSeg,
        Map<UUID, List<OrderItem>> itemsByOrder,
        Map<UUID, List<Booking>> bookingsByOrder,
        Map<UUID, Product> productMap,
        Map<UUID, PetService> serviceMap,
        AnalyticsRevenue amounts,
        boolean legacy
    ) {
        if (window.granularity() == Granularity.MONTH) {
            return revenueSeries.stream()
                .filter(pt -> pt.revenue() != null)
                .map(pt -> new MonthlyRevenuePointDto(
                    pt.periodKey(),
                    pt.label(),
                    pt.revenue(),
                    pt.orders() != null ? pt.orders() : 0,
                    pt.crossSellOrders() != null ? pt.crossSellOrders() : 0,
                    pt.avgOrderValue() != null ? pt.avgOrderValue() : BigDecimal.ZERO
                ))
                .toList();
        }
        YearMonth endYm = YearMonth.from(window.endDate());
        Map<YearMonth, List<Order>> byMonth = new LinkedHashMap<>();
        YearMonth first = legacy ? endYm.minusMonths(5) : YearMonth.from(window.startDate());
        for (YearMonth ym = first; !ym.isAfter(endYm); ym = ym.plusMonths(1)) {
            byMonth.put(ym, new ArrayList<>());
        }
        for (Order o : allOrders) {
            if (!o.recognizesRevenue()) continue;
            if (!legacy && (o.getCreatedAt().toLocalDate().isBefore(window.startDate()) || o.getCreatedAt().toLocalDate().isAfter(window.endDate()))) continue;
            if (hasUtmFilter && !utmSourceFilter.equalsIgnoreCase(normalizeUtm(o.getUtmSource()))) continue;
            if (selectedBranchId != null && !selectedBranchId.equals(reportingBranches.get(o.getId()))) continue;
            if (!matchesCategory(o, normCat, itemsByOrder, bookingsByOrder, productMap, serviceMap)) continue;
            if (!matchesSegment(o, normSeg, itemsByOrder, bookingsByOrder)) continue;
            YearMonth ym = YearMonth.from(o.getCreatedAt());
            if (byMonth.containsKey(ym)) {
                byMonth.get(ym).add(o);
            }
        }
        return byMonth.entrySet().stream()
            .map(e -> {
                YearMonth ym = e.getKey();
                List<Order> list = e.getValue();
                BigDecimal rev = list.stream()
                    .map(amounts::total)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
                int cross = (int) list.stream().filter(o -> isCrossSellOrder(o, itemsByOrder, bookingsByOrder)).count();
                BigDecimal aov = list.isEmpty() ? BigDecimal.ZERO : rev.divide(BigDecimal.valueOf(list.size()), 0, RoundingMode.HALF_UP);
                return new MonthlyRevenuePointDto(
                    ym.format(MONTH_KEY_FMT),
                    String.format("Thg %02d/%02d", ym.getMonthValue(), ym.getYear() % 100),
                    rev,
                    list.size(),
                    cross,
                    aov
                );
            })
            .toList();
    }

    private boolean matchesCategory(
        Order ord,
        String normCat,
        Map<UUID, List<OrderItem>> itemsByOrder,
        Map<UUID, List<Booking>> bookingsByOrder,
        Map<UUID, Product> productMap,
        Map<UUID, PetService> serviceMap
    ) {
        if ("ALL".equals(normCat)) return true;
        if (PRODUCT_CATEGORIES.contains(normCat)) {
            return itemsByOrder.getOrDefault(ord.getId(), List.of()).stream().anyMatch(it -> {
                Product p = productMap.get(it.getProductId());
                return p != null && normCat.equalsIgnoreCase(p.getCategory());
            });
        }
        if (SERVICE_CATEGORIES.contains(normCat)) {
            return bookingsByOrder.getOrDefault(ord.getId(), List.of()).stream().anyMatch(bk -> {
                if (!AnalyticsOrderFilters.includesBooking(ord.getStatus(), bk.getStatus())) return false;
                PetService s = serviceMap.get(bk.getServiceId());
                return s != null && normCat.equalsIgnoreCase(s.getCategory());
            });
        }
        return true;
    }

    private boolean matchesSegment(
        Order ord,
        String normSeg,
        Map<UUID, List<OrderItem>> itemsByOrder,
        Map<UUID, List<Booking>> bookingsByOrder
    ) {
        return AnalyticsOrderFilters.matchesSegment(normSeg, ord.getOrderType(),
            !itemsByOrder.getOrDefault(ord.getId(), List.of()).isEmpty(),
            bookingsByOrder.getOrDefault(ord.getId(), List.of()).stream()
                .anyMatch(b -> AnalyticsOrderFilters.includesBooking(ord.getStatus(), b.getStatus())));
    }

    private boolean isCrossSellOrder(
        Order ord,
        Map<UUID, List<OrderItem>> itemsByOrder,
        Map<UUID, List<Booking>> bookingsByOrder
    ) {
        return matchesSegment(ord, "CROSS_SELL", itemsByOrder, bookingsByOrder);
    }

    // Keep the entire session, including page views that carry no category or branch themselves.
    private List<TrackingEvent> filterSessions(
        List<TrackingEvent> events, List<Order> matchingOrders, Branch branch, boolean unassignedBranch,
        String category, String segment,
        List<Product> products, List<PetService> services
    ) {
        if (!unassignedBranch && branch == null && "ALL".equals(category) && "ALL".equals(segment)) return events;
        Set<String> orderSessions = matchingOrders.stream().map(Order::getSessionId)
            .filter(id -> id != null && !id.isBlank()).collect(Collectors.toSet());
        // Order type and lack of an assigned branch are only known after checkout.
        if (unassignedBranch || !"ALL".equals(segment)) {
            return events.stream().filter(e -> orderSessions.contains(e.getSessionId())).toList();
        }
        Set<String> productIds = new HashSet<>();
        Set<String> serviceIds = new HashSet<>();
        for (Product p : products) {
            if (category.equalsIgnoreCase(p.getCategory())) {
                productIds.add(p.getId().toString());
                if (p.getCode() != null) productIds.add(p.getCode());
            }
        }
        for (PetService s : services) {
            if (category.equalsIgnoreCase(s.getCategory())) {
                serviceIds.add(s.getId().toString());
                if (s.getCode() != null) serviceIds.add(s.getCode());
            }
        }
        Set<String> branchSessions = new HashSet<>(orderSessions);
        Set<String> categorySessions = new HashSet<>(orderSessions);
        for (TrackingEvent e : events) {
            if (Boolean.TRUE.equals(e.getIsSuspicious()) || e.getSessionId() == null || e.getSessionId().isBlank()) continue;
            if (branch != null && referencesBranch(e, branch)) branchSessions.add(e.getSessionId());
            if (("PRODUCT".equalsIgnoreCase(e.getEntityType()) && productIds.contains(e.getEntityId()))
                || ("SERVICE".equalsIgnoreCase(e.getEntityType()) && serviceIds.contains(e.getEntityId()))) {
                categorySessions.add(e.getSessionId());
            }
        }
        return events.stream()
            .filter(e -> branch == null || branchSessions.contains(e.getSessionId()))
            .filter(e -> "ALL".equals(category) || categorySessions.contains(e.getSessionId()))
            .toList();
    }

    private boolean referencesBranch(TrackingEvent event, Branch branch) {
        String reference = "BRANCH".equals(event.getEntityType()) ? event.getEntityId() : null;
        if (reference == null && event.getMetadataJson() != null) {
            try {
                var metadata = objectMapper.readTree(event.getMetadataJson());
                reference = metadata == null ? null : metadata.path("branchId").asText(null);
            } catch (JsonProcessingException ignored) {
                return false;
            }
        }
        return branch.getId().toString().equals(reference) || branch.getCode().equals(reference);
    }

    private UUID resolveBranchUuid(String branchIdFilter, List<Branch> branches) {
        if (branchIdFilter == null || branchIdFilter.isBlank() || "ALL".equalsIgnoreCase(branchIdFilter)) {
            return null;
        }
        try {
            return UUID.fromString(branchIdFilter.trim());
        } catch (IllegalArgumentException ex) {
            return branches.stream()
                .filter(b -> b.getCode().equalsIgnoreCase(branchIdFilter.trim()))
                .map(Branch::getId)
                .findFirst()
                .orElse(null);
        }
    }

    private static double utilization(int booked, int capacity) {
        return capacity > 0 ? Math.round(10000.0 * booked / capacity) / 100.0 : 0;
    }

    private static BigDecimal average(BigDecimal total, int count) {
        return count == 0 ? BigDecimal.ZERO : total.divide(BigDecimal.valueOf(count), 0, RoundingMode.HALF_UP);
    }

    private String shortenBranch(Branch b) {
        if (b.getName().contains("Quận 1")) return "Q.1 · HCM";
        if (b.getName().contains("Phú Nhuận")) return "Phú Nhuận · HCM";
        if (b.getName().contains("Thủ Đức")) return "Thủ Đức · HCM";
        if (b.getName().contains("Cầu Giấy")) return "Cầu Giấy · HN";
        return b.getDistrict() != null && !b.getDistrict().isBlank() ? b.getDistrict() : b.getName();
    }

    private List<UtmAttributionItemDto> buildUtmAttribution(
        List<Order> orders,
        List<TrackingEvent> events,
        AnalyticsRevenue amounts
    ) {
        Map<String, List<Order>> validByUtm = orders.stream()
            .filter(Order::recognizesRevenue)
            .collect(Collectors.groupingBy(o -> normalizeUtm(o.getUtmSource())));
        Map<String, Set<String>> sessions = events.stream()
            .filter(e -> !Boolean.TRUE.equals(e.getIsSuspicious()))
            .filter(e -> e.getSessionId() != null && !e.getSessionId().isBlank())
            .collect(Collectors.groupingBy(e -> normalizeUtm(e.getUtmSource()),
                Collectors.mapping(TrackingEvent::getSessionId, Collectors.toSet())));

        Set<String> keys = new java.util.LinkedHashSet<>(List.of("facebook", "google_seo", "tiktok", "affiliate", "email", "direct"));
        keys.addAll(validByUtm.keySet());
        keys.addAll(sessions.keySet());

        return keys.stream()
            .map(src -> {
                List<Order> list = validByUtm.getOrDefault(src, List.of());
                BigDecimal rev = list.stream()
                    .map(amounts::total)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
                Set<String> channelSessions = sessions.getOrDefault(src, Set.of());
                int visits = channelSessions.size();
                int converted = (int) list.stream().map(Order::getSessionId)
                    .filter(Objects::nonNull).filter(channelSessions::contains).distinct().count();
                double cr = visits == 0 ? 0.0 : roundOneDecimal(converted * 100.0 / visits);
                return new UtmAttributionItemDto(
                    src,
                    UTM_LABELS.getOrDefault(src, src),
                    visits,
                    converted,
                    list.size(),
                    rev,
                    cr
                );
            })
            .sorted(Comparator.comparing(UtmAttributionItemDto::revenue).reversed())
            .toList();
    }

    private List<TimeSlotHeatmapCellDto> buildHeatmapCells(
        List<Branch> branches,
        List<Booking> allBookings,
        Map<UUID, Order> scopedOrders,
        List<BranchTimeSlot> allSlots,
        List<String> hours,
        String normCat,
        Map<UUID, PetService> serviceMap,
        AnalyticsRevenue amounts
    ) {
        Map<UUID, BranchTimeSlot> bySlot = allSlots.stream()
            .collect(Collectors.toMap(BranchTimeSlot::getId, slot -> slot));
        Map<String, List<BranchTimeSlot>> slotsByBranchTime = allSlots.stream()
            .collect(Collectors.groupingBy(s -> s.getBranchId() + "_" + s.getStartTime().format(HH_MM)));

        Map<String, List<Booking>> bookingsByBranchTime = allBookings.stream()
            .filter(b -> !Set.of("CANCELLED", "NO_SHOW").contains(b.getStatus()))
            .filter(b -> scopedOrders.containsKey(b.getOrderId()) && bySlot.containsKey(b.getSlotId()))
            .filter(b -> {
                if ("ALL".equals(normCat) || !SERVICE_CATEGORIES.contains(normCat)) return true;
                PetService s = serviceMap.get(b.getServiceId());
                return s != null && normCat.equalsIgnoreCase(s.getCategory());
            })
            .collect(Collectors.groupingBy(b -> {
                BranchTimeSlot slot = bySlot.get(b.getSlotId());
                return slot.getBranchId() + "_" + slot.getStartTime().format(HH_MM);
            }));

        List<TimeSlotHeatmapCellDto> cells = new ArrayList<>();
        for (Branch b : branches) {
            String shortName = shortenBranch(b);
            for (String slotTime : hours) {
                String key = b.getId() + "_" + slotTime;
                List<BranchTimeSlot> slots = slotsByBranchTime.getOrDefault(key, List.of());
                List<Booking> bks = bookingsByBranchTime.getOrDefault(key, List.of());
                int capacity = slots.stream().mapToInt(BranchTimeSlot::getMaxCapacity).sum();
                int held = (int) bks.stream().filter(bk -> "PENDING_PAYMENT".equals(bk.getStatus())).count();
                int booked = bks.size() - held;
                double pct = utilization(booked, capacity);
                BigDecimal rev = bks.stream()
                    .filter(bk -> scopedOrders.get(bk.getOrderId()).recognizesRevenue())
                    .map(amounts::service)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
                cells.add(new TimeSlotHeatmapCellDto(
                    b.getId().toString(),
                    shortName,
                    slotTime,
                    pct,
                    held,
                    booked,
                    capacity,
                    rev
                ));
            }
        }
        return cells;
    }

    private List<CategoryMixItemDto> buildCategoryMix(
        List<Order> validOrders,
        Map<UUID, List<OrderItem>> itemsByOrder,
        Map<UUID, List<Booking>> bookingsByOrder,
        Map<UUID, Product> productMap,
        Map<UUID, PetService> serviceMap,
        AnalyticsRevenue amounts
    ) {
        record CatAccum(String kind, int units, BigDecimal revenue) {}
        Map<String, CatAccum> map = new HashMap<>();

        for (Order o : validOrders) {
            for (OrderItem it : itemsByOrder.getOrDefault(o.getId(), List.of())) {
                Product p = productMap.get(it.getProductId());
                String catKey = p != null ? p.getCategory() : "ACCESSORY";
                BigDecimal line = amounts.product(it);
                CatAccum cur = map.getOrDefault(catKey, new CatAccum("PRODUCT", 0, BigDecimal.ZERO));
                map.put(catKey, new CatAccum("PRODUCT", cur.units() + it.getQuantity(), cur.revenue().add(line)));
            }
            for (Booking bk : bookingsByOrder.getOrDefault(o.getId(), List.of())) {
                if ("CANCELLED".equals(bk.getStatus())) continue;
                PetService s = serviceMap.get(bk.getServiceId());
                String catKey = s != null ? s.getCategory() : "SPA";
                CatAccum cur = map.getOrDefault(catKey, new CatAccum("SERVICE", 0, BigDecimal.ZERO));
                map.put(catKey, new CatAccum("SERVICE", cur.units() + 1, cur.revenue().add(amounts.service(bk))));
            }
        }

        BigDecimal total = map.values().stream()
            .map(CatAccum::revenue)
            .reduce(BigDecimal.ZERO, BigDecimal::add);

        return map.entrySet().stream()
            .sorted(Map.Entry.<String, CatAccum>comparingByValue(Comparator.comparing(CatAccum::revenue)).reversed())
            .map(e -> {
                CatAccum v = e.getValue();
                double share = total.compareTo(BigDecimal.ZERO) > 0
                    ? roundOneDecimal(v.revenue().multiply(BigDecimal.valueOf(100)).divide(total, 4, RoundingMode.HALF_UP).doubleValue())
                    : 0.0;
                return new CategoryMixItemDto(
                    e.getKey(),
                    CATEGORY_LABELS.getOrDefault(e.getKey(), e.getKey()),
                    v.kind(),
                    v.units(),
                    v.revenue(),
                    share
                );
            })
            .toList();
    }

    private List<BranchDistributionItemDto> buildBranchDistribution(
        List<Branch> branches,
        List<Order> ordersBeforeBranch,
        List<TimeSlotHeatmapCellDto> heatmapCells,
        Map<UUID, List<Booking>> bookingsByOrder,
        Map<UUID, String> reportingBranches,
        AnalyticsRevenue amounts
    ) {
        Map<UUID, int[]> utilByBranch = new HashMap<>();
        for (TimeSlotHeatmapCellDto cell : heatmapCells) {
            UUID bId = UUID.fromString(cell.branchId());
            int[] arr = utilByBranch.computeIfAbsent(bId, k -> new int[]{0, 0});
            arr[0] += cell.bookings();
            arr[1] += cell.capacity();
        }

        record BranchStats(int orders, int bookings, BigDecimal rev, BigDecimal prodRev, BigDecimal srvRev) {}
        Map<String, BranchStats> statsMap = new HashMap<>();
        for (Order o : ordersBeforeBranch) {
            if (!o.recognizesRevenue()) continue;
            List<Booking> bks = bookingsByOrder.getOrDefault(o.getId(), List.of());
            String targetBranch = reportingBranches.get(o.getId());
            AnalyticsRevenue.Split split = amounts.split(o);
            int bkCount = (int) bks.stream().filter(b -> !"CANCELLED".equals(b.getStatus())).count();
            BranchStats cur = statsMap.getOrDefault(targetBranch, new BranchStats(0, 0, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO));
            statsMap.put(targetBranch, new BranchStats(
                cur.orders() + 1,
                cur.bookings() + bkCount,
                cur.rev().add(split.total()),
                cur.prodRev().add(split.productRevenue()),
                cur.srvRev().add(split.serviceRevenue())
            ));
        }

        BigDecimal totalRev = statsMap.values().stream()
            .map(BranchStats::rev)
            .reduce(BigDecimal.ZERO, BigDecimal::add);

        BranchStats empty = new BranchStats(0, 0, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);
        List<BranchDistributionItemDto> result = new ArrayList<>(branches.stream()
            .map(br -> {
                BranchStats s = statsMap.getOrDefault(br.getId().toString(), empty);
                int[] util = utilByBranch.getOrDefault(br.getId(), new int[]{0, 0});
                int avgUtil = util[1] > 0 ? Math.round(100f * util[0] / util[1]) : 0;
                double share = totalRev.compareTo(BigDecimal.ZERO) > 0
                    ? roundOneDecimal(s.rev().multiply(BigDecimal.valueOf(100)).divide(totalRev, 4, RoundingMode.HALF_UP).doubleValue())
                    : 0.0;
                return new BranchDistributionItemDto(
                    br.getId().toString(),
                    br.getName(),
                    shortenBranch(br),
                    br.getCity(),
                    br.getDistrict(),
                    br.getLat() != null ? br.getLat() : 10.7769,
                    br.getLng() != null ? br.getLng() : 106.6951,
                    s.orders(),
                    s.bookings(),
                    s.rev(),
                    s.prodRev(),
                    s.srvRev(),
                    avgUtil,
                    share
                );
            })
            .sorted(Comparator.comparing(BranchDistributionItemDto::revenue).reversed())
            .toList());

        BranchStats unassigned = statsMap.getOrDefault(AnalyticsOrderFilters.UNASSIGNED_BRANCH, empty);
        double share = totalRev.signum() > 0
            ? roundOneDecimal(unassigned.rev().multiply(BigDecimal.valueOf(100))
                .divide(totalRev, 4, RoundingMode.HALF_UP).doubleValue())
            : 0.0;
        result.add(new BranchDistributionItemDto(
            AnalyticsOrderFilters.UNASSIGNED_BRANCH, "Chưa gắn chi nhánh", "Chưa gắn chi nhánh", "", "",
            null, null, unassigned.orders(), 0, unassigned.rev(), unassigned.prodRev(), unassigned.srvRev(), 0, share
        ));
        return result;
    }

    private List<CrossSellBreakdownItemDto> buildCrossSellBreakdown(
        List<Order> validOrders,
        Map<UUID, List<OrderItem>> itemsByOrder,
        Map<UUID, List<Booking>> bookingsByOrder,
        AnalyticsRevenue amounts
    ) {
        int total = validOrders.size();
        List<Order> cross = new ArrayList<>();
        List<Order> bookOnly = new ArrayList<>();
        List<Order> prodOnly = new ArrayList<>();
        for (Order o : validOrders) {
            if (isCrossSellOrder(o, itemsByOrder, bookingsByOrder)) cross.add(o);
            else if (matchesSegment(o, "BOOKING_ONLY", itemsByOrder, bookingsByOrder)) bookOnly.add(o);
            else prodOnly.add(o);
        }
        return List.of(
            buildCrossSegment("CROSS_SELL", "Dịch vụ + sản phẩm", cross, total, amounts),
            buildCrossSegment("BOOKING_ONLY", "Chỉ đặt lịch dịch vụ", bookOnly, total, amounts),
            buildCrossSegment("PRODUCT_ONLY", "Chỉ mua sản phẩm", prodOnly, total, amounts)
        );
    }

    private CrossSellBreakdownItemDto buildCrossSegment(
        String seg,
        String label,
        List<Order> list,
        int total,
        AnalyticsRevenue amounts
    ) {
        int count = list.size();
        double share = total > 0 ? roundOneDecimal((count * 100.0) / total) : 0.0;
        BigDecimal sum = list.stream()
            .map(amounts::total)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal aov = count > 0 ? sum.divide(BigDecimal.valueOf(count), 0, RoundingMode.HALF_UP) : BigDecimal.ZERO;
        return new CrossSellBreakdownItemDto(seg, label, count, sum, share, aov);
    }

    private List<ClvSegmentItemDto> buildClvSegments(List<OrderRepository.CustomerValue> history, BigDecimal total) {
        String[] names = {"Mới (1 đơn)", "Quay lại (2–3 đơn)", "Thân thiết (4–6 đơn)", "VIP (7+ đơn)"};
        int[] counts = new int[names.length];
        BigDecimal[] amounts = {BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO};
        for (OrderRepository.CustomerValue customer : history) {
            long orders = customer.getPurchases();
            int tier = orders <= 1 ? 0 : orders <= 3 ? 1 : orders <= 6 ? 2 : 3;
            counts[tier]++;
            amounts[tier] = amounts[tier].add(customer.getSpend());
        }
        List<ClvSegmentItemDto> result = new ArrayList<>();
        for (int i = 0; i < names.length; i++) {
            double share = total.signum() > 0 ? roundOneDecimal(amounts[i].doubleValue() * 100 / total.doubleValue()) : 0;
            result.add(new ClvSegmentItemDto(names[i], counts[i], average(amounts[i], counts[i]), amounts[i], share));
        }
        return result;
    }

    private List<TopPerformerItemDto> buildProductPerformers(
        List<Order> validOrders,
        List<Product> allProducts,
        Map<UUID, List<OrderItem>> itemsByOrder,
        String normCat,
        AnalyticsRevenue amounts,
        boolean slowMode
    ) {
        List<Product> scopedCatalog = allProducts.stream()
            .filter(p -> "ALL".equals(normCat) || (PRODUCT_CATEGORIES.contains(normCat) && normCat.equalsIgnoreCase(p.getCategory())))
            .toList();

        Map<UUID, Integer> units = new HashMap<>();
        Map<UUID, BigDecimal> revs = new HashMap<>();
        for (Product p : scopedCatalog) {
            units.put(p.getId(), 0);
            revs.put(p.getId(), BigDecimal.ZERO);
        }
        for (Order o : validOrders) {
            for (OrderItem it : itemsByOrder.getOrDefault(o.getId(), List.of())) {
                if (!units.containsKey(it.getProductId())) continue;
                units.merge(it.getProductId(), it.getQuantity(), Integer::sum);
                BigDecimal lineRev = amounts.product(it);
                revs.merge(it.getProductId(), lineRev, BigDecimal::add);
            }
        }
        BigDecimal totalProdRev = revs.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        Comparator<Product> comparator = slowMode
            ? Comparator.comparingInt((Product p) -> units.getOrDefault(p.getId(), 0))
                .thenComparing(p -> revs.getOrDefault(p.getId(), BigDecimal.ZERO))
                .thenComparingInt(Product::getStockQty)
            : Comparator.comparing((Product p) -> revs.getOrDefault(p.getId(), BigDecimal.ZERO)).reversed()
                .thenComparing(Comparator.comparingInt((Product p) -> units.getOrDefault(p.getId(), 0)).reversed());

        return scopedCatalog.stream()
            .filter(p -> slowMode || units.getOrDefault(p.getId(), 0) > 0)
            .sorted(comparator)
            .limit(5)
            .map(p -> {
                BigDecimal rev = revs.getOrDefault(p.getId(), BigDecimal.ZERO);
                int u = units.getOrDefault(p.getId(), 0);
                double share = totalProdRev.compareTo(BigDecimal.ZERO) > 0
                    ? roundOneDecimal(rev.multiply(BigDecimal.valueOf(100)).divide(totalProdRev, 4, RoundingMode.HALF_UP).doubleValue())
                    : 0.0;
                return new TopPerformerItemDto(p.getId().toString(), p.getName(), u, rev, share, p.getStockQty());
            })
            .toList();
    }

    private List<TopPerformerItemDto> buildServicePerformers(
        List<Order> validOrders,
        List<PetService> allServices,
        Map<UUID, List<Booking>> bookingsByOrder,
        String normCat,
        AnalyticsRevenue amounts,
        boolean slowMode
    ) {
        List<PetService> scopedCatalog = allServices.stream()
            .filter(s -> "ALL".equals(normCat) || (SERVICE_CATEGORIES.contains(normCat) && normCat.equalsIgnoreCase(s.getCategory())))
            .toList();

        Map<UUID, Integer> units = new HashMap<>();
        Map<UUID, BigDecimal> revs = new HashMap<>();
        for (PetService s : scopedCatalog) {
            units.put(s.getId(), 0);
            revs.put(s.getId(), BigDecimal.ZERO);
        }
        for (Order o : validOrders) {
            for (Booking bk : bookingsByOrder.getOrDefault(o.getId(), List.of())) {
                if ("CANCELLED".equals(bk.getStatus())) continue;
                if (!units.containsKey(bk.getServiceId())) continue;
                units.merge(bk.getServiceId(), 1, Integer::sum);
                revs.merge(bk.getServiceId(), amounts.service(bk), BigDecimal::add);
            }
        }
        BigDecimal totalSrvRev = revs.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        Comparator<PetService> comparator = slowMode
            ? Comparator.comparingInt((PetService s) -> units.getOrDefault(s.getId(), 0))
                .thenComparing(s -> revs.getOrDefault(s.getId(), BigDecimal.ZERO))
            : Comparator.comparing((PetService s) -> revs.getOrDefault(s.getId(), BigDecimal.ZERO)).reversed()
                .thenComparing(Comparator.comparingInt((PetService s) -> units.getOrDefault(s.getId(), 0)).reversed());

        return scopedCatalog.stream()
            .filter(s -> slowMode || units.getOrDefault(s.getId(), 0) > 0)
            .sorted(comparator)
            .limit(5)
            .map(s -> {
                BigDecimal rev = revs.getOrDefault(s.getId(), BigDecimal.ZERO);
                int u = units.getOrDefault(s.getId(), 0);
                double share = totalSrvRev.compareTo(BigDecimal.ZERO) > 0
                    ? roundOneDecimal(rev.multiply(BigDecimal.valueOf(100)).divide(totalSrvRev, 4, RoundingMode.HALF_UP).doubleValue())
                    : 0.0;
                return new TopPerformerItemDto(s.getId().toString(), s.getName(), u, rev, share, null);
            })
            .toList();
    }

    private List<FulfillmentPointDto> buildFulfillmentSla(ResolvedWindow window, List<Order> scopedOrders) {
        List<FulfillmentPointDto> list = new ArrayList<>();
        for (TimeBucket b : window.buckets()) {
            List<Order> bucketOrders = scopedOrders.stream()
                .filter(o -> !o.getCreatedAt().isBefore(b.start()) && !o.getCreatedAt().isAfter(b.endInclusive()))
                .toList();
            if (b.isFuture() && bucketOrders.isEmpty()) continue;
            int completed = 0;
            int pending = 0;
            int cancelled = 0;
            for (Order o : bucketOrders) {
                if ("COMPLETED".equals(o.getStatus())) completed++;
                else if ("PAID".equals(o.getStatus()) || "PROCESSING".equals(o.getStatus()) || "PENDING_PAYMENT".equals(o.getStatus())) pending++;
                else cancelled++;
            }
            int total = bucketOrders.size();
            double slaPct = total > 0 ? roundOneDecimal((completed * 100.0) / total) : 0.0;
            list.add(new FulfillmentPointDto(b.periodKey(), b.label(), completed, pending, cancelled, total, slaPct));
        }
        return list;
    }

    private List<CustomerRetentionPointDto> buildCustomerRetention(
        ResolvedWindow window,
        List<Order> validOrdersInWindow
    ) {
        Set<UUID> customers = validOrdersInWindow.stream().map(Order::getUserId).collect(Collectors.toSet());
        Map<UUID, LocalDateTime> firstOrderByUser = customers.isEmpty() ? Map.of() :
            orderRepository.firstPurchases(customers).stream()
                .collect(Collectors.toMap(OrderRepository.FirstPurchase::getUserId, OrderRepository.FirstPurchase::getFirstAt));

        List<CustomerRetentionPointDto> list = new ArrayList<>();
        for (TimeBucket b : window.buckets()) {
            List<Order> bucketOrders = validOrdersInWindow.stream()
                .filter(o -> !o.getCreatedAt().isBefore(b.start()) && !o.getCreatedAt().isAfter(b.endInclusive()))
                .toList();
            if (b.isFuture() && bucketOrders.isEmpty()) continue;

            Set<UUID> returningUsers = new HashSet<>();
            Set<UUID> newUsers = new HashSet<>();
            for (Order o : bucketOrders) {
                LocalDateTime first = firstOrderByUser.get(o.getUserId());
                if (first != null && o.getCreatedAt().isAfter(first)) {
                    returningUsers.add(o.getUserId());
                } else {
                    newUsers.add(o.getUserId());
                }
            }
            newUsers.removeAll(returningUsers);
            int n = newUsers.size();
            int r = returningUsers.size();
            int uniq = n + r;
            double rate = uniq > 0 ? roundOneDecimal((r * 100.0) / uniq) : 0.0;
            list.add(new CustomerRetentionPointDto(b.periodKey(), b.label(), n, r, uniq, rate));
        }
        return list;
    }

    private OperationalSafetyDto buildOperationalSafety(
        List<Order> filteredOrders, List<Order> previousOrders, List<TrackingEvent> scopedEvents,
        ResolvedWindow window, boolean includeAlertDetails
    ) {
        int total = filteredOrders.size();
        int failedCount = (int) filteredOrders.stream().filter(o -> "FAILED".equals(o.getStatus())).count();
        int cancelledCount = (int) filteredOrders.stream().filter(o -> "CANCELLED".equals(o.getStatus())).count();
        double failPct = total > 0 ? roundOneDecimal(failedCount * 100.0 / total) : 0.0;
        double cancelPct = total > 0 ? roundOneDecimal(cancelledCount * 100.0 / total) : 0.0;
        long previousCancelled = previousOrders.stream().filter(o -> "CANCELLED".equals(o.getStatus())).count();
        Double previousRate = previousOrders.isEmpty() ? null : roundOneDecimal(previousCancelled * 100.0 / previousOrders.size());
        // A small sample can produce a high percentage from just one cancellation.
        boolean spike = previousRate != null && cancelledCount >= 3 && cancelPct >= previousRate + 10;
        List<TrackingEvent> suspicious = scopedEvents.stream()
            .filter(e -> Boolean.TRUE.equals(e.getIsSuspicious())).toList();
        List<SecurityAuditLog> scopedAnomalies = auditLogRepository.findByIsAnomalousTrueAndCreatedAtBetweenOrderByCreatedAtDesc(
            window.startDate().atStartOfDay(), window.endDate().atTime(LocalTime.MAX)
        );
        List<SecurityAuditLog> authLogs = scopedAnomalies.stream().filter(l -> isAuthAnomaly(l.getAction())).toList();
        List<SafetyMonthlyPointDto> trend = new ArrayList<>();
        for (TimeBucket bucket : window.buckets()) {
            if (bucket.isFuture()) continue;
            int failed = 0;
            int cancelled = 0;
            for (Order order : filteredOrders) {
                if (!inBucket(order.getCreatedAt(), bucket)) continue;
                if ("FAILED".equals(order.getStatus())) failed++;
                if ("CANCELLED".equals(order.getStatus())) cancelled++;
            }
            int spam = (int) suspicious.stream().filter(e -> inBucket(e.getOccurredAt(), bucket)).count();
            int auth = (int) authLogs.stream().filter(l -> inBucket(l.getCreatedAt(), bucket)).count();
            trend.add(new SafetyMonthlyPointDto(bucket.periodKey(), bucket.label(), failed, cancelled, spam, auth));
        }

        List<SafetyAlertItemDto> alerts = new ArrayList<>();
        for (SecurityAuditLog log : scopedAnomalies.stream().limit(10).toList()) {
            String act = Objects.requireNonNullElse(log.getAction(), "AUTH");
            String cat = act.contains("VNPAY") ? "PAYMENT"
                : act.contains("AFFILIATE") ? "CLICK_FRAUD"
                : act.contains("CANCEL") ? "CANCEL" : "AUTH";
            alerts.add(new SafetyAlertItemDto(
                log.getId().toString(),
                "Cảnh báo bảo mật: " + act,
                cat,
                "warning",
                log.getDetails() != null ? log.getDetails() : ("IP " + log.getIpAddress()),
                log.getCreatedAt()
            ));
        }
        filteredOrders.stream()
            .filter(o -> "CANCELLED".equals(o.getStatus()) && "EXPIRED_5M_UNPAID".equals(o.getCancelReason()))
            .sorted(Comparator.comparing(Order::getCreatedAt).reversed())
            .limit(4)
            .forEach(o -> alerts.add(new SafetyAlertItemDto(
                "exp-" + o.getId(),
                "Tự động hủy đơn quá hạn 5 phút #" + o.getOrderCode(),
                "CANCEL",
                "neutral",
                "Hệ thống tự hủy đơn chưa thanh toán sau 5 phút và đã hoàn trả khung giờ / tồn kho.",
                Objects.requireNonNullElse(o.getExpiresAt(), o.getCreatedAt())
            )));

        alerts.sort(Comparator.comparing(SafetyAlertItemDto::timestamp).reversed());
        // Reserve room for aggregate warnings even when there are many recent audit records.
        List<SafetyAlertItemDto> warnings = new ArrayList<>();
        if (failPct > 5) {
            warnings.add(new SafetyAlertItemDto("payment-rate", "Tỷ lệ đơn thanh toán lỗi vượt 5%",
                "PAYMENT", "danger", failedCount + "/" + total + " đơn trong kỳ thanh toán lỗi (" + failPct + "%).",
                window.currentComparisonEnd()));
        }
        if (spike) {
            warnings.add(new SafetyAlertItemDto("cancel-spike", "Tỷ lệ hủy đơn tăng bất thường",
                "CANCEL", "warning", cancelledCount + "/" + total + " đơn bị hủy (" + cancelPct
                    + "%), kỳ trước " + previousRate + "%.", window.currentComparisonEnd()));
        }
        if (!suspicious.isEmpty()) {
            warnings.add(new SafetyAlertItemDto("flagged-clicks", "Phát hiện click nghi vấn",
                "CLICK_FRAUD", "warning", suspicious.size() + " lượt được đánh dấu trong kỳ.",
                window.currentComparisonEnd()));
        }
        warnings.addAll(alerts);
        return new OperationalSafetyDto(
            failPct, cancelPct, previousRate, spike, total, failedCount, cancelledCount,
            suspicious.size(), authLogs.size(), trend,
            includeAlertDetails ? warnings.stream().limit(8).toList() : List.of()
        );
    }

    private boolean inBucket(LocalDateTime time, TimeBucket bucket) {
        return !time.isBefore(bucket.start()) && !time.isAfter(bucket.endInclusive());
    }

    private boolean isAuthAnomaly(String action) {
        return "LOGIN_FAILED".equals(action)
            || "LOGIN_RATE_LIMITED".equals(action)
            || "LOGIN_BRUTE_FORCE".equals(action)
            || "ACCESS_DENIED".equals(action)
            || "QR_CHECKIN".equals(action)
            || "QR_VERIFY".equals(action);
    }

    private double roundOneDecimal(double value) {
        return Math.round(value * 10.0) / 10.0;
    }
}
