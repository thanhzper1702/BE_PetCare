package com.petcare.o2o.module.admin;

import com.petcare.o2o.module.admin.AdminDtos.ActionItemsDto;
import com.petcare.o2o.module.admin.AdminDtos.AdminAnalyticsOverviewDto;
import com.petcare.o2o.module.admin.AdminDtos.AnalyticsKpisDto;
import com.petcare.o2o.module.admin.AdminDtos.ClvSegmentItemDto;
import com.petcare.o2o.module.admin.AdminDtos.CrossSellBreakdownItemDto;
import com.petcare.o2o.module.admin.AdminDtos.HeatmapBranchDto;
import com.petcare.o2o.module.admin.AdminDtos.MonthlyRevenuePointDto;
import com.petcare.o2o.module.admin.AdminDtos.OperationalSafetyDto;
import com.petcare.o2o.module.admin.AdminDtos.SafetyAlertItemDto;
import com.petcare.o2o.module.admin.AdminDtos.SafetyMonthlyPointDto;
import com.petcare.o2o.module.admin.AdminDtos.TimeSlotHeatmapCellDto;
import com.petcare.o2o.module.admin.AdminDtos.TopPerformerItemDto;
import com.petcare.o2o.module.admin.AdminDtos.UtmAttributionItemDto;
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
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminAnalyticsService {

    private static final List<String> HEATMAP_SLOTS = List.of(
        "08:30", "09:30", "10:30", "13:30", "14:30", "15:30", "16:30", "18:00", "19:00"
    );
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
    private static final Set<String> VALID_REVENUE_STATUSES = Set.of("PAID", "PROCESSING", "COMPLETED");

    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final BookingRepository bookingRepository;
    private final BranchRepository branchRepository;
    private final BranchTimeSlotRepository slotRepository;
    private final ProductRepository productRepository;
    private final PetServiceRepository petServiceRepository;
    private final TrackingEventRepository trackingEventRepository;
    private final SecurityAuditLogRepository auditLogRepository;

    public AdminAnalyticsService(
        OrderRepository orderRepository,
        OrderItemRepository orderItemRepository,
        BookingRepository bookingRepository,
        BranchRepository branchRepository,
        BranchTimeSlotRepository slotRepository,
        ProductRepository productRepository,
        PetServiceRepository petServiceRepository,
        TrackingEventRepository trackingEventRepository,
        SecurityAuditLogRepository auditLogRepository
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
    }

    @Transactional(readOnly = true)
    public AdminAnalyticsOverviewDto getOverview(
        String range,
        String branchIdFilter,
        String utmSourceFilter,
        String selectedMonth
    ) {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime cutoff = resolveCutoff(range, now);

        List<Branch> branches = branchRepository.findAllByOrderByCodeAsc();
        Map<UUID, Branch> branchMap = branches.stream().collect(Collectors.toMap(Branch::getId, b -> b));

        List<Order> allOrders = orderRepository.findAll();
        List<Booking> allBookings = bookingRepository.findAll();
        Map<UUID, List<Booking>> bookingsByOrder = allBookings.stream().collect(Collectors.groupingBy(Booking::getOrderId));

        UUID resolvedBranchUuid = resolveBranchUuid(branchIdFilter, branches);

        List<Order> rangeOrders = allOrders.stream()
            .filter(o -> cutoff == null || !o.getCreatedAt().isBefore(cutoff))
            .filter(o -> utmSourceFilter == null || utmSourceFilter.isBlank() || "ALL".equalsIgnoreCase(utmSourceFilter)
                || utmSourceFilter.equalsIgnoreCase(o.getUtmSource()))
            .filter(o -> resolvedBranchUuid == null || orderBelongsToBranch(o, bookingsByOrder.getOrDefault(o.getId(), List.of()), resolvedBranchUuid))
            .toList();

        List<Order> filteredOrders = rangeOrders.stream()
            .filter(o -> selectedMonth == null || selectedMonth.isBlank()
                || o.getCreatedAt().format(MONTH_KEY_FMT).equals(selectedMonth))
            .toList();

        List<Order> validOrders = filteredOrders.stream()
            .filter(o -> VALID_REVENUE_STATUSES.contains(o.getStatus()))
            .toList();

        BigDecimal totalRevenue = validOrders.stream()
            .map(Order::getTotalAmount)
            .reduce(BigDecimal.ZERO, BigDecimal::add);

        int completedOrders = validOrders.size();
        int totalOrders = filteredOrders.size();
        int crossSellCount = (int) validOrders.stream()
            .filter(o -> "MIXED_CROSS_SELL".equals(o.getOrderType()))
            .count();
        int crossSellRatePct = completedOrders > 0 ? Math.round((crossSellCount * 100f) / completedOrders) : 0;

        // Cross-sell breakdown & AOV lift
        List<CrossSellBreakdownItemDto> crossSell = buildCrossSellBreakdown(validOrders);
        BigDecimal crossSellAov = crossSell.stream()
            .filter(c -> "CROSS_SELL".equals(c.segment()))
            .map(CrossSellBreakdownItemDto::avgOrderValue)
            .findFirst().orElse(BigDecimal.ZERO);
        BigDecimal singleAov = validOrders.stream()
            .filter(o -> !"MIXED_CROSS_SELL".equals(o.getOrderType()))
            .map(Order::getTotalAmount)
            .reduce(BigDecimal::add)
            .map(sum -> {
                long singleCnt = validOrders.stream().filter(o -> !"MIXED_CROSS_SELL".equals(o.getOrderType())).count();
                return singleCnt > 0 ? sum.divide(BigDecimal.valueOf(singleCnt), 0, RoundingMode.HALF_UP) : BigDecimal.ZERO;
            })
            .orElse(BigDecimal.ZERO);
        int crossSellAovLiftPct = (singleAov.compareTo(BigDecimal.ZERO) > 0 && crossSellAov.compareTo(BigDecimal.ZERO) > 0)
            ? crossSellAov.subtract(singleAov).multiply(BigDecimal.valueOf(100)).divide(singleAov, 0, RoundingMode.HALF_UP).intValue()
            : 0;

        // CLV segments
        List<ClvSegmentItemDto> clvSegments = buildClvSegments(validOrders, totalRevenue);
        long uniqueCustomers = validOrders.stream().map(Order::getUserId).distinct().count();
        BigDecimal avgClv = uniqueCustomers > 0
            ? totalRevenue.divide(BigDecimal.valueOf(uniqueCustomers), 0, RoundingMode.HALF_UP)
            : BigDecimal.ZERO;

        // Heatmap
        List<HeatmapBranchDto> heatmapBranches = branches.stream()
            .map(b -> new HeatmapBranchDto(b.getId().toString(), shortenBranch(b)))
            .toList();
        List<TimeSlotHeatmapCellDto> heatmapCells = buildHeatmapCells(branches, allBookings, orderByStatusMap(filteredOrders));
        int avgUtilizationPct = heatmapCells.isEmpty() ? 0 : (int) Math.round(
            heatmapCells.stream().mapToInt(TimeSlotHeatmapCellDto::utilizationPct).average().orElse(0)
        );

        // Action items from current inventory & all orders
        List<Product> allProducts = productRepository.findAll();
        int processingOrders = (int) allOrders.stream().filter(o -> "PROCESSING".equals(o.getStatus())).count();
        int pendingOrders = (int) allOrders.stream().filter(o -> "PENDING_PAYMENT".equals(o.getStatus())).count();
        int lowStockProducts = (int) allProducts.stream().filter(p -> p.getStockQty() > 0 && p.getStockQty() <= 5).count();
        int outOfStockProducts = (int) allProducts.stream().filter(p -> p.getStockQty() <= 0).count();

        // Monthly trend (using rangeOrders before month drill-down so bars remain clickable)
        List<MonthlyRevenuePointDto> monthlyTrend = buildMonthlyTrend(rangeOrders, now);

        // Revenue growth vs previous month
        int growthPct = computeRecentGrowthPct(monthlyTrend);
        String growthLabel = monthlyTrend.size() >= 2 ? "so với tháng trước" : "kỳ hiện tại";

        // UTM attribution & Top products / services
        List<TrackingEvent> allEvents = trackingEventRepository.findAll();
        List<UtmAttributionItemDto> utmAttribution = buildUtmAttribution(filteredOrders, allEvents);

        Set<UUID> validOrderIds = validOrders.stream().map(Order::getId).collect(Collectors.toSet());
        List<TopPerformerItemDto> topProducts = buildTopProducts(validOrderIds, allProducts);
        List<TopPerformerItemDto> topServices = buildTopServices(validOrderIds, allBookings);

        // Operational safety
        OperationalSafetyDto safety = buildOperationalSafety(filteredOrders, allEvents, branchMap, now);

        AnalyticsKpisDto kpis = new AnalyticsKpisDto(
            totalRevenue,
            growthPct,
            growthLabel,
            totalOrders,
            completedOrders,
            crossSellRatePct,
            crossSellAovLiftPct,
            avgUtilizationPct,
            avgClv
        );
        ActionItemsDto actionItems = new ActionItemsDto(
            processingOrders,
            pendingOrders,
            lowStockProducts,
            outOfStockProducts
        );

        return new AdminAnalyticsOverviewDto(
            kpis,
            actionItems,
            monthlyTrend,
            utmAttribution,
            heatmapBranches,
            HEATMAP_SLOTS,
            heatmapCells,
            crossSell,
            clvSegments,
            topProducts,
            topServices,
            safety
        );
    }

    private LocalDateTime resolveCutoff(String range, LocalDateTime now) {
        if (range == null || "all".equalsIgnoreCase(range)) return null;
        return switch (range) {
            case "30d" -> now.minusDays(30);
            case "90d" -> now.minusDays(90);
            case "180d" -> now.minusDays(180);
            default -> now.minusDays(180);
        };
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

    private boolean orderBelongsToBranch(Order o, List<Booking> bookings, UUID branchId) {
        if (branchId.equals(o.getPickupBranchId())) return true;
        return bookings.stream().anyMatch(b -> branchId.equals(b.getBranchId()));
    }

    private Map<UUID, Order> orderByStatusMap(List<Order> orders) {
        return orders.stream().collect(Collectors.toMap(Order::getId, o -> o));
    }

    private String shortenBranch(Branch b) {
        return b.getDistrict() != null && !b.getDistrict().isBlank() ? b.getDistrict() : b.getName();
    }

    private List<MonthlyRevenuePointDto> buildMonthlyTrend(List<Order> rangeOrders, LocalDateTime now) {
        Map<YearMonth, List<Order>> byMonth = new LinkedHashMap<>();
        YearMonth current = YearMonth.from(now);
        for (int i = 5; i >= 0; i--) {
            byMonth.put(current.minusMonths(i), new ArrayList<>());
        }
        for (Order o : rangeOrders) {
            if (!VALID_REVENUE_STATUSES.contains(o.getStatus())) continue;
            YearMonth ym = YearMonth.from(o.getCreatedAt());
            byMonth.computeIfAbsent(ym, k -> new ArrayList<>()).add(o);
        }
        return byMonth.entrySet().stream()
            .sorted(Map.Entry.comparingByKey())
            .map(e -> {
                YearMonth ym = e.getKey();
                List<Order> list = e.getValue();
                BigDecimal rev = list.stream().map(Order::getTotalAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
                int cross = (int) list.stream().filter(o -> "MIXED_CROSS_SELL".equals(o.getOrderType())).count();
                String label = "Thg " + ym.getMonthValue() + "/" + String.valueOf(ym.getYear()).substring(2);
                return new MonthlyRevenuePointDto(ym.format(MONTH_KEY_FMT), label, rev, list.size(), cross);
            })
            .toList();
    }

    private int computeRecentGrowthPct(List<MonthlyRevenuePointDto> trend) {
        if (trend.size() < 2) return 0;
        BigDecimal curr = trend.get(trend.size() - 1).revenue();
        BigDecimal prev = trend.get(trend.size() - 2).revenue();
        if (prev.compareTo(BigDecimal.ZERO) <= 0) {
            return curr.compareTo(BigDecimal.ZERO) > 0 ? 100 : 0;
        }
        return curr.subtract(prev).multiply(BigDecimal.valueOf(100))
            .divide(prev, 0, RoundingMode.HALF_UP)
            .intValue();
    }

    private List<UtmAttributionItemDto> buildUtmAttribution(List<Order> orders, List<TrackingEvent> events) {
        Map<String, List<Order>> validByUtm = orders.stream()
            .filter(o -> VALID_REVENUE_STATUSES.contains(o.getStatus()))
            .collect(Collectors.groupingBy(o -> normalizeUtm(o.getUtmSource())));
        Map<String, Long> viewsByUtm = events.stream()
            .collect(Collectors.groupingBy(e -> normalizeUtm(e.getUtmSource()), Collectors.counting()));

        List<String> keys = new ArrayList<>(List.of("facebook", "google_seo", "tiktok", "affiliate", "email", "direct"));
        for (String k : validByUtm.keySet()) {
            if (!keys.contains(k)) keys.add(k);
        }

        return keys.stream()
            .map(src -> {
                List<Order> list = validByUtm.getOrDefault(src, List.of());
                BigDecimal rev = list.stream().map(Order::getTotalAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
                long visits = Math.max(list.size(), viewsByUtm.getOrDefault(src, 0L));
                double cr = visits > 0 ? Math.round(((list.size() * 1000.0) / visits)) / 10.0 : 0.0;
                return new UtmAttributionItemDto(
                    src,
                    UTM_LABELS.getOrDefault(src, src),
                    list.size(),
                    rev,
                    cr
                );
            })
            .sorted(Comparator.comparing(UtmAttributionItemDto::revenue).reversed())
            .toList();
    }

    private String normalizeUtm(String raw) {
        if (raw == null || raw.isBlank()) return "direct";
        return raw.trim().toLowerCase(Locale.ROOT);
    }

    private List<TimeSlotHeatmapCellDto> buildHeatmapCells(
        List<Branch> branches,
        List<Booking> allBookings,
        Map<UUID, Order> validFilterOrders
    ) {
        List<BranchTimeSlot> allSlots = slotRepository.findAll();
        Map<String, List<BranchTimeSlot>> slotsByBranchTime = allSlots.stream()
            .collect(Collectors.groupingBy(s -> s.getBranchId() + "_" + s.getStartTime().format(HH_MM)));

        Map<String, List<Booking>> bookingsByBranchTime = allBookings.stream()
            .filter(b -> !"CANCELLED".equals(b.getStatus()))
            .filter(b -> validFilterOrders.containsKey(b.getOrderId()))
            .collect(Collectors.groupingBy(b -> b.getBranchId() + "_" + b.getStartTime().format(HH_MM)));

        List<TimeSlotHeatmapCellDto> cells = new ArrayList<>();
        for (Branch b : branches) {
            String shortName = shortenBranch(b);
            for (String slotTime : HEATMAP_SLOTS) {
                String key = b.getId() + "_" + slotTime;
                List<BranchTimeSlot> slots = slotsByBranchTime.getOrDefault(key, List.of());
                List<Booking> bks = bookingsByBranchTime.getOrDefault(key, List.of());
                int capacity = slots.stream().mapToInt(BranchTimeSlot::getMaxCapacity).sum();
                int booked = bks.size();
                int pct = capacity > 0 ? Math.min(100, Math.round((booked * 100f) / capacity)) : 0;
                BigDecimal rev = bks.stream()
                    .map(Booking::getServicePriceSnapshot)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
                cells.add(new TimeSlotHeatmapCellDto(
                    b.getId().toString(),
                    shortName,
                    slotTime,
                    pct,
                    booked,
                    Math.max(capacity, 4),
                    rev
                ));
            }
        }
        return cells;
    }

    private List<CrossSellBreakdownItemDto> buildCrossSellBreakdown(List<Order> validOrders) {
        int total = validOrders.size();
        return List.of(
            buildCrossSegment("CROSS_SELL", "Đơn Cross-sell (Dịch vụ + SP)",
                validOrders.stream().filter(o -> "MIXED_CROSS_SELL".equals(o.getOrderType())).toList(), total),
            buildCrossSegment("BOOKING_ONLY", "Đơn chỉ đặt dịch vụ",
                validOrders.stream().filter(o -> "BOOKING_ONLY".equals(o.getOrderType())).toList(), total),
            buildCrossSegment("PRODUCT_ONLY", "Đơn chỉ mua sản phẩm",
                validOrders.stream().filter(o -> "PRODUCT_ONLY".equals(o.getOrderType())).toList(), total)
        );
    }

    private CrossSellBreakdownItemDto buildCrossSegment(String seg, String label, List<Order> list, int total) {
        int count = list.size();
        int share = total > 0 ? Math.round((count * 100f) / total) : 0;
        BigDecimal sum = list.stream().map(Order::getTotalAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal aov = count > 0 ? sum.divide(BigDecimal.valueOf(count), 0, RoundingMode.HALF_UP) : BigDecimal.ZERO;
        return new CrossSellBreakdownItemDto(seg, label, count, share, aov);
    }

    private List<ClvSegmentItemDto> buildClvSegments(List<Order> validOrders, BigDecimal totalRevenue) {
        Map<UUID, List<Order>> byUser = validOrders.stream().collect(Collectors.groupingBy(Order::getUserId));
        Map<String, List<List<Order>>> tiers = new LinkedHashMap<>();
        tiers.put("1 đơn (Mới)", new ArrayList<>());
        tiers.put("2 đơn", new ArrayList<>());
        tiers.put("3–4 đơn", new ArrayList<>());
        tiers.put("5+ đơn (VIP)", new ArrayList<>());

        for (List<Order> userOrders : byUser.values()) {
            int sz = userOrders.size();
            if (sz <= 1) tiers.get("1 đơn (Mới)").add(userOrders);
            else if (sz == 2) tiers.get("2 đơn").add(userOrders);
            else if (sz <= 4) tiers.get("3–4 đơn").add(userOrders);
            else tiers.get("5+ đơn (VIP)").add(userOrders);
        }

        return tiers.entrySet().stream()
            .map(e -> {
                List<List<Order>> custs = e.getValue();
                int count = custs.size();
                BigDecimal segRev = custs.stream()
                    .flatMap(List::stream)
                    .map(Order::getTotalAmount)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
                BigDecimal avg = count > 0 ? segRev.divide(BigDecimal.valueOf(count), 0, RoundingMode.HALF_UP) : BigDecimal.ZERO;
                int share = totalRevenue.compareTo(BigDecimal.ZERO) > 0
                    ? segRev.multiply(BigDecimal.valueOf(100)).divide(totalRevenue, 0, RoundingMode.HALF_UP).intValue()
                    : 0;
                return new ClvSegmentItemDto(e.getKey(), count, avg, share);
            })
            .toList();
    }

    private List<TopPerformerItemDto> buildTopProducts(Set<UUID> validOrderIds, List<Product> allProducts) {
        if (validOrderIds.isEmpty()) return List.of();
        Map<UUID, String> prodNames = allProducts.stream().collect(Collectors.toMap(Product::getId, Product::getName));
        List<OrderItem> items = orderItemRepository.findByOrderIdIn(new ArrayList<>(validOrderIds));

        Map<UUID, Integer> units = new HashMap<>();
        Map<UUID, BigDecimal> revs = new HashMap<>();
        BigDecimal totalProdRev = BigDecimal.ZERO;
        for (OrderItem it : items) {
            units.merge(it.getProductId(), it.getQuantity(), Integer::sum);
            BigDecimal lineRev = it.getUnitPriceSnapshot().multiply(BigDecimal.valueOf(it.getQuantity()));
            revs.merge(it.getProductId(), lineRev, BigDecimal::add);
            totalProdRev = totalProdRev.add(lineRev);
        }
        final BigDecimal denom = totalProdRev;
        return revs.entrySet().stream()
            .sorted(Map.Entry.<UUID, BigDecimal>comparingByValue().reversed())
            .limit(5)
            .map(e -> {
                int share = denom.compareTo(BigDecimal.ZERO) > 0
                    ? e.getValue().multiply(BigDecimal.valueOf(100)).divide(denom, 0, RoundingMode.HALF_UP).intValue()
                    : 0;
                return new TopPerformerItemDto(
                    e.getKey().toString(),
                    prodNames.getOrDefault(e.getKey(), "Sản phẩm PetCare"),
                    units.getOrDefault(e.getKey(), 0),
                    e.getValue(),
                    share
                );
            })
            .toList();
    }

    private List<TopPerformerItemDto> buildTopServices(Set<UUID> validOrderIds, List<Booking> allBookings) {
        if (validOrderIds.isEmpty()) return List.of();
        Map<UUID, String> srvNames = petServiceRepository.findAll().stream()
            .collect(Collectors.toMap(PetService::getId, PetService::getName));

        Map<UUID, Integer> units = new HashMap<>();
        Map<UUID, BigDecimal> revs = new HashMap<>();
        BigDecimal totalSrvRev = BigDecimal.ZERO;
        for (Booking bk : allBookings) {
            if (!validOrderIds.contains(bk.getOrderId()) || "CANCELLED".equals(bk.getStatus())) continue;
            units.merge(bk.getServiceId(), 1, Integer::sum);
            revs.merge(bk.getServiceId(), bk.getServicePriceSnapshot(), BigDecimal::add);
            totalSrvRev = totalSrvRev.add(bk.getServicePriceSnapshot());
        }
        final BigDecimal denom = totalSrvRev;
        return revs.entrySet().stream()
            .sorted(Map.Entry.<UUID, BigDecimal>comparingByValue().reversed())
            .limit(5)
            .map(e -> {
                int share = denom.compareTo(BigDecimal.ZERO) > 0
                    ? e.getValue().multiply(BigDecimal.valueOf(100)).divide(denom, 0, RoundingMode.HALF_UP).intValue()
                    : 0;
                return new TopPerformerItemDto(
                    e.getKey().toString(),
                    srvNames.getOrDefault(e.getKey(), "Dịch vụ PetCare"),
                    units.getOrDefault(e.getKey(), 0),
                    e.getValue(),
                    share
                );
            })
            .toList();
    }

    private OperationalSafetyDto buildOperationalSafety(
        List<Order> filteredOrders,
        List<TrackingEvent> allEvents,
        Map<UUID, Branch> branchMap,
        LocalDateTime now
    ) {
        int total = filteredOrders.size();
        long failedCount = filteredOrders.stream().filter(o -> "FAILED".equals(o.getStatus())).count();
        long cancelledCount = filteredOrders.stream().filter(o -> "CANCELLED".equals(o.getStatus())).count();

        double failPct = total > 0 ? Math.round((failedCount * 1000.0) / total) / 10.0 : 0.0;
        double cancelPct = total > 0 ? Math.round((cancelledCount * 1000.0) / total) / 10.0 : 0.0;

        int blockedClicks = (int) allEvents.stream().filter(e -> Boolean.TRUE.equals(e.getIsSuspicious())).count();
        List<SecurityAuditLog> recentAnomalies = auditLogRepository
            .findByIsAnomalousTrueOrderByCreatedAtDesc(PageRequest.of(0, 10))
            .getContent();
        int authAnomalies = (int) recentAnomalies.stream()
            .filter(l -> "LOGIN_BRUTE_FORCE".equals(l.getAction()) || "LOGIN_FAIL".equals(l.getAction()) || "ACCESS_DENIED".equals(l.getAction()))
            .count();

        YearMonth current = YearMonth.from(now);
        Map<YearMonth, List<Order>> ordersByMonth = filteredOrders.stream()
            .collect(Collectors.groupingBy(o -> YearMonth.from(o.getCreatedAt())));
        Map<YearMonth, List<TrackingEvent>> spamByMonth = allEvents.stream()
            .filter(e -> Boolean.TRUE.equals(e.getIsSuspicious()))
            .collect(Collectors.groupingBy(e -> YearMonth.from(e.getOccurredAt())));

        List<SafetyMonthlyPointDto> trend = new ArrayList<>();
        for (int i = 5; i >= 0; i--) {
            YearMonth ym = current.minusMonths(i);
            List<Order> mo = ordersByMonth.getOrDefault(ym, List.of());
            int failed = (int) mo.stream().filter(o -> "FAILED".equals(o.getStatus())).count();
            int cancelled = (int) mo.stream().filter(o -> "CANCELLED".equals(o.getStatus())).count();
            int spam = spamByMonth.getOrDefault(ym, List.of()).size();
            String label = "Thg " + ym.getMonthValue() + "/" + String.valueOf(ym.getYear()).substring(2);
            trend.add(new SafetyMonthlyPointDto(label, failed, cancelled, spam));
        }

        List<SafetyAlertItemDto> alerts = new ArrayList<>();
        for (SecurityAuditLog log : recentAnomalies) {
            String cat = log.getAction().contains("VNPAY") ? "PAYMENT"
                : (log.getAction().contains("CANCEL") ? "CANCEL" : "AUTH");
            alerts.add(new SafetyAlertItemDto(
                log.getId().toString(),
                "Cảnh báo bảo mật: " + log.getAction(),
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
                o.getExpiresAt()
            )));

        if (alerts.isEmpty()) {
            alerts.add(new SafetyAlertItemDto(
                "ok-baseline",
                "Hệ thống vận hành ổn định (" + branchMap.size() + " chi nhánh)",
                "AUTH",
                "neutral",
                "Chưa ghi nhận bất thường thanh toán, spam click hay tấn công brute-force trong kỳ lọc.",
                now
            ));
        }

        alerts.sort(Comparator.comparing(SafetyAlertItemDto::timestamp).reversed());
        return new OperationalSafetyDto(
            failPct,
            cancelPct,
            blockedClicks,
            authAnomalies,
            trend,
            alerts.stream().limit(8).toList()
        );
    }
}
