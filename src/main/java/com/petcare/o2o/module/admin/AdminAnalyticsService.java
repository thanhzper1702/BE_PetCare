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
import com.petcare.o2o.module.admin.AdminDtos.ConversionFunnelDto;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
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
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime cutoff = resolveCutoff(range, now);

        List<Branch> branches = branchRepository.findAllByOrderByCodeAsc();
        Map<UUID, Branch> branchMap = branches.stream().collect(Collectors.toMap(Branch::getId, b -> b));

        List<Order> allOrders = orderRepository.findAll();
        List<Booking> allBookings = bookingRepository.findAll();
        Map<UUID, List<Booking>> bookingsByOrder = allBookings.stream().collect(Collectors.groupingBy(Booking::getOrderId));

        UUID resolvedBranchUuid = resolveBranchUuid(branchIdFilter, branches);

        List<Order> ordersInRange = allOrders.stream()
            .filter(o -> cutoff == null || !o.getCreatedAt().isBefore(cutoff))
            .toList();

        boolean hasUtmFilter = utmSourceFilter != null && !utmSourceFilter.isBlank() && !"ALL".equalsIgnoreCase(utmSourceFilter);
        boolean hasMonthFilter = selectedMonth != null && !selectedMonth.isBlank();

        // Monthly trend orders: scoped by range + branch + utm (BEFORE selectedMonth so month bars remain clickable)
        List<Order> rangeOrders = ordersInRange.stream()
            .filter(o -> !hasUtmFilter || utmSourceFilter.equalsIgnoreCase(normalizeUtm(o.getUtmSource())))
            .filter(o -> resolvedBranchUuid == null || orderBelongsToBranch(o, bookingsByOrder.getOrDefault(o.getId(), List.of()), resolvedBranchUuid))
            .toList();

        // Heatmap orders: scoped by range + utm + month (BEFORE branch filter so all 4 branch rows stay populated)
        List<Order> heatmapOrders = ordersInRange.stream()
            .filter(o -> !hasUtmFilter || utmSourceFilter.equalsIgnoreCase(normalizeUtm(o.getUtmSource())))
            .filter(o -> !hasMonthFilter || o.getCreatedAt().format(MONTH_KEY_FMT).equals(selectedMonth))
            .toList();

        // UTM attribution orders: scoped by range + branch + month (BEFORE utm filter so channel bars remain clickable)
        List<Order> utmBaseOrders = ordersInRange.stream()
            .filter(o -> resolvedBranchUuid == null || orderBelongsToBranch(o, bookingsByOrder.getOrDefault(o.getId(), List.of()), resolvedBranchUuid))
            .filter(o -> !hasMonthFilter || o.getCreatedAt().format(MONTH_KEY_FMT).equals(selectedMonth))
            .toList();

        List<Order> filteredOrders = rangeOrders.stream()
            .filter(o -> !hasMonthFilter || o.getCreatedAt().format(MONTH_KEY_FMT).equals(selectedMonth))
            .toList();

        List<Order> validOrders = filteredOrders.stream()
            .filter(o -> VALID_REVENUE_STATUSES.contains(o.getStatus()))
            .toList();

        BigDecimal totalRevenue = validOrders.stream()
            .map(Order::getTotalAmount)
            .reduce(BigDecimal.ZERO, BigDecimal::add);

        int completedOrders = (int) validOrders.stream()
            .filter(o -> "PAID".equals(o.getStatus()) || "COMPLETED".equals(o.getStatus()))
            .count();
        int totalOrders = filteredOrders.size();
        int crossSellCount = (int) validOrders.stream()
            .filter(o -> "MIXED_CROSS_SELL".equals(o.getOrderType()))
            .count();
        double crossSellRatePct = validOrders.isEmpty()
            ? 0.0
            : roundOneDecimal((crossSellCount * 100.0) / validOrders.size());

        // Cross-sell breakdown & AOV lift (CROSS_SELL vs BOOKING_ONLY baseline, fallback to PRODUCT_ONLY)
        List<CrossSellBreakdownItemDto> crossSell = buildCrossSellBreakdown(validOrders);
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

        // CLV segments
        List<ClvSegmentItemDto> clvSegments = buildClvSegments(validOrders, totalRevenue);
        long uniqueCustomers = validOrders.stream().map(Order::getUserId).distinct().count();
        BigDecimal avgClv = uniqueCustomers > 0
            ? totalRevenue.divide(BigDecimal.valueOf(uniqueCustomers), 0, RoundingMode.HALF_UP)
            : BigDecimal.ZERO;

        // Heatmap (cross-filter friendly: all branches populated, avgUtilizationPct scoped to selected branch)
        List<HeatmapBranchDto> heatmapBranches = branches.stream()
            .map(b -> new HeatmapBranchDto(b.getId().toString(), shortenBranch(b)))
            .toList();
        List<TimeSlotHeatmapCellDto> heatmapCells = buildHeatmapCells(
            branches, allBookings, orderByStatusMap(heatmapOrders), cutoff, now.toLocalDate(), selectedMonth
        );
        List<TimeSlotHeatmapCellDto> relevantHeatmapCells = resolvedBranchUuid == null
            ? heatmapCells
            : heatmapCells.stream().filter(c -> resolvedBranchUuid.toString().equals(c.branchId())).toList();
        int avgUtilizationPct = relevantHeatmapCells.isEmpty() ? 0 : (int) Math.round(
            relevantHeatmapCells.stream().mapToInt(TimeSlotHeatmapCellDto::utilizationPct).average().orElse(0)
        );

        // Action items from current inventory & all orders
        List<Product> allProducts = productRepository.findAll();
        int processingOrders = (int) allOrders.stream().filter(o -> "PROCESSING".equals(o.getStatus())).count();
        int pendingOrders = (int) allOrders.stream().filter(o -> "PENDING_PAYMENT".equals(o.getStatus())).count();
        int lowStockProducts = (int) allProducts.stream().filter(p -> p.getStockQty() > 0 && p.getStockQty() <= 5).count();
        int outOfStockProducts = (int) allProducts.stream().filter(p -> p.getStockQty() <= 0).count();

        // Monthly trend & growth comparison (respects selectedMonth drill-down)
        List<MonthlyRevenuePointDto> monthlyTrend = buildMonthlyTrend(rangeOrders, now);
        GrowthComparison growth = computeGrowthComparison(monthlyTrend, selectedMonth);

        // UTM attribution (scoped by range & selectedMonth, before utmFilter) & Top products / services
        List<TrackingEvent> rangeEvents = trackingEventRepository.findAll().stream()
            .filter(e -> cutoff == null || !e.getOccurredAt().isBefore(cutoff))
            .toList();
        List<TrackingEvent> scopedEvents = rangeEvents.stream()
            .filter(e -> !hasMonthFilter || e.getOccurredAt().format(MONTH_KEY_FMT).equals(selectedMonth))
            .toList();
        List<TrackingEvent> branchEvents = scopedEvents;
        if (resolvedBranchUuid != null) {
            Branch branch = branchMap.get(resolvedBranchUuid);
            Set<String> branchSessions = scopedEvents.stream()
                .filter(event -> !Boolean.TRUE.equals(event.getIsSuspicious()))
                .filter(event -> branch != null && referencesBranch(event, branch))
                .map(TrackingEvent::getSessionId)
                .collect(Collectors.toSet());
            utmBaseOrders.stream().map(Order::getSessionId).filter(Objects::nonNull).forEach(branchSessions::add);
            branchEvents = scopedEvents.stream().filter(event -> branchSessions.contains(event.getSessionId())).toList();
        }
        List<UtmAttributionItemDto> utmAttribution = buildUtmAttribution(utmBaseOrders, branchEvents);
        List<TrackingEvent> funnelEvents = branchEvents.stream()
            .filter(event -> !hasUtmFilter || utmSourceFilter.equalsIgnoreCase(normalizeUtm(event.getUtmSource())))
            .toList();
        ConversionFunnelDto funnel = ConversionFunnel.summarize(funnelEvents, filteredOrders);

        Set<UUID> validOrderIds = validOrders.stream().map(Order::getId).collect(Collectors.toSet());
        List<TopPerformerItemDto> topProducts = buildTopProducts(validOrderIds, allProducts);
        List<TopPerformerItemDto> topServices = buildTopServices(validOrderIds, allBookings);

        // Operational safety (rangeEvents/rangeOrders for monthly trend, scopedEvents/filteredOrders/selectedMonth for KPIs)
        OperationalSafetyDto safety = buildOperationalSafety(
            filteredOrders,
            rangeOrders,
            funnelEvents,
            rangeEvents.stream()
                .filter(event -> !hasUtmFilter || utmSourceFilter.equalsIgnoreCase(normalizeUtm(event.getUtmSource())))
                .toList(),
            cutoff,
            selectedMonth,
            branchMap,
            now,
            includeAlertDetails
        );

        AnalyticsKpisDto kpis = new AnalyticsKpisDto(
            totalRevenue,
            growth.pct(),
            growth.label(),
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
            safety,
            funnel
        );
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

    private LocalDateTime resolveCutoff(String range, LocalDateTime now) {
        if (range == null || "all".equalsIgnoreCase(range)) return null;
        return switch (range) {
            case "30d" -> now.toLocalDate().minusDays(30).atStartOfDay();
            case "90d" -> now.toLocalDate().minusDays(90).atStartOfDay();
            case "180d" -> now.toLocalDate().minusDays(180).atStartOfDay();
            default -> now.toLocalDate().minusDays(180).atStartOfDay();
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
                BigDecimal aov = list.isEmpty()
                    ? BigDecimal.ZERO
                    : rev.divide(BigDecimal.valueOf(list.size()), 0, RoundingMode.HALF_UP);
                String label = String.format("Thg %02d/%02d", ym.getMonthValue(), ym.getYear() % 100);
                return new MonthlyRevenuePointDto(ym.format(MONTH_KEY_FMT), label, rev, list.size(), cross, aov);
            })
            .toList();
    }

    private record GrowthComparison(double pct, String label) {}

    private GrowthComparison computeGrowthComparison(List<MonthlyRevenuePointDto> trend, String selectedMonth) {
        if (trend.size() < 2) {
            return new GrowthComparison(0.0, "Kỳ hiện tại");
        }
        int curIdx = trend.size() - 1;
        if (selectedMonth != null && !selectedMonth.isBlank()) {
            for (int i = 0; i < trend.size(); i++) {
                if (selectedMonth.equals(trend.get(i).monthKey())) {
                    curIdx = i;
                    break;
                }
            }
            if (curIdx == 0) {
                return new GrowthComparison(0.0, "Tháng đầu kỳ (" + trend.get(0).label() + ")");
            }
        }
        MonthlyRevenuePointDto curr = trend.get(curIdx);
        MonthlyRevenuePointDto prev = trend.get(curIdx - 1);
        String label = curr.label() + " so với " + prev.label();
        if (prev.revenue().compareTo(BigDecimal.ZERO) <= 0) {
            return new GrowthComparison(curr.revenue().compareTo(BigDecimal.ZERO) > 0 ? 100.0 : 0.0, label);
        }
        double pct = roundOneDecimal(
            curr.revenue().subtract(prev.revenue())
                .multiply(BigDecimal.valueOf(100))
                .divide(prev.revenue(), 4, RoundingMode.HALF_UP)
                .doubleValue()
        );
        return new GrowthComparison(pct, label);
    }

    private List<UtmAttributionItemDto> buildUtmAttribution(List<Order> orders, List<TrackingEvent> events) {
        Map<String, List<Order>> validByUtm = orders.stream()
            .filter(o -> VALID_REVENUE_STATUSES.contains(o.getStatus()))
            .collect(Collectors.groupingBy(o -> normalizeUtm(o.getUtmSource())));
        Map<String, Long> viewsByUtm = events.stream()
            .filter(e -> !Boolean.TRUE.equals(e.getIsSuspicious()))
            .collect(Collectors.groupingBy(e -> normalizeUtm(e.getUtmSource()), Collectors.counting()));

        List<String> keys = new ArrayList<>(List.of("facebook", "google_seo", "tiktok", "affiliate", "email", "direct"));
        for (String k : validByUtm.keySet()) {
            if (!keys.contains(k)) keys.add(k);
        }

        return keys.stream()
            .map(src -> {
                List<Order> list = validByUtm.getOrDefault(src, List.of());
                BigDecimal rev = list.stream().map(Order::getTotalAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
                int visits = (int) Math.max(list.size(), viewsByUtm.getOrDefault(src, 0L));
                double cr = visits > 0 ? roundOneDecimal((list.size() * 100.0) / visits) : 0.0;
                return new UtmAttributionItemDto(
                    src,
                    UTM_LABELS.getOrDefault(src, src),
                    visits,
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
        Map<UUID, Order> validFilterOrders,
        LocalDateTime cutoff,
        LocalDate endDate,
        String selectedMonth
    ) {
        List<BranchTimeSlot> allSlots = slotRepository.findAll();
        Map<String, List<BranchTimeSlot>> slotsByBranchTime = allSlots.stream()
            .filter(slot -> isInHeatmapPeriod(slot.getSlotDate(), cutoff, endDate, selectedMonth))
            .collect(Collectors.groupingBy(s -> s.getBranchId() + "_" + s.getStartTime().format(HH_MM)));

        Map<String, List<Booking>> bookingsByBranchTime = allBookings.stream()
            .filter(b -> !"CANCELLED".equals(b.getStatus()))
            .filter(b -> validFilterOrders.containsKey(b.getOrderId()))
            .filter(b -> isInHeatmapPeriod(b.getBookingDate(), cutoff, endDate, selectedMonth))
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
                    capacity,
                    rev
                ));
            }
        }
        return cells;
    }

    private boolean isInHeatmapPeriod(LocalDate date, LocalDateTime cutoff, LocalDate endDate, String selectedMonth) {
        return !date.isAfter(endDate) && (cutoff == null || !date.isBefore(cutoff.toLocalDate()))
            && (selectedMonth == null || selectedMonth.isBlank() || date.format(MONTH_KEY_FMT).equals(selectedMonth));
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
        double share = total > 0 ? roundOneDecimal((count * 100.0) / total) : 0.0;
        BigDecimal sum = list.stream().map(Order::getTotalAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal aov = count > 0 ? sum.divide(BigDecimal.valueOf(count), 0, RoundingMode.HALF_UP) : BigDecimal.ZERO;
        return new CrossSellBreakdownItemDto(seg, label, count, sum, share, aov);
    }

    private List<ClvSegmentItemDto> buildClvSegments(List<Order> validOrders, BigDecimal totalRevenue) {
        Map<UUID, List<Order>> byUser = validOrders.stream().collect(Collectors.groupingBy(Order::getUserId));
        Map<String, List<List<Order>>> tiers = new LinkedHashMap<>();
        tiers.put("Mới (1 đơn)", new ArrayList<>());
        tiers.put("Quay lại (2–3 đơn)", new ArrayList<>());
        tiers.put("Thân thiết (4–6 đơn)", new ArrayList<>());
        tiers.put("VIP (7+ đơn)", new ArrayList<>());

        for (List<Order> userOrders : byUser.values()) {
            int sz = userOrders.size();
            if (sz <= 1) tiers.get("Mới (1 đơn)").add(userOrders);
            else if (sz <= 3) tiers.get("Quay lại (2–3 đơn)").add(userOrders);
            else if (sz <= 6) tiers.get("Thân thiết (4–6 đơn)").add(userOrders);
            else tiers.get("VIP (7+ đơn)").add(userOrders);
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
                double share = totalRevenue.compareTo(BigDecimal.ZERO) > 0
                    ? roundOneDecimal(segRev.multiply(BigDecimal.valueOf(100)).divide(totalRevenue, 4, RoundingMode.HALF_UP).doubleValue())
                    : 0.0;
                return new ClvSegmentItemDto(e.getKey(), count, avg, segRev, share);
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
                double share = denom.compareTo(BigDecimal.ZERO) > 0
                    ? roundOneDecimal(e.getValue().multiply(BigDecimal.valueOf(100)).divide(denom, 4, RoundingMode.HALF_UP).doubleValue())
                    : 0.0;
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
                double share = denom.compareTo(BigDecimal.ZERO) > 0
                    ? roundOneDecimal(e.getValue().multiply(BigDecimal.valueOf(100)).divide(denom, 4, RoundingMode.HALF_UP).doubleValue())
                    : 0.0;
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
        List<Order> rangeOrders,
        List<TrackingEvent> scopedEvents,
        List<TrackingEvent> rangeEvents,
        LocalDateTime cutoff,
        String selectedMonth,
        Map<UUID, Branch> branchMap,
        LocalDateTime now,
        boolean includeAlertDetails
    ) {
        int total = filteredOrders.size();
        long failedCount = filteredOrders.stream().filter(o -> "FAILED".equals(o.getStatus())).count();
        long cancelledCount = filteredOrders.stream().filter(o -> "CANCELLED".equals(o.getStatus())).count();

        double failPct = total > 0 ? roundOneDecimal((failedCount * 100.0) / total) : 0.0;
        double cancelPct = total > 0 ? roundOneDecimal((cancelledCount * 100.0) / total) : 0.0;

        boolean hasMonthFilter = selectedMonth != null && !selectedMonth.isBlank();
        int blockedClicks = (int) scopedEvents.stream().filter(e -> Boolean.TRUE.equals(e.getIsSuspicious())).count();
        List<SecurityAuditLog> rangeAnomalies = auditLogRepository.findByIsAnomalousTrueOrderByCreatedAtDesc().stream()
            .filter(l -> cutoff == null || !l.getCreatedAt().isBefore(cutoff))
            .toList();
        List<SecurityAuditLog> scopedAnomalies = rangeAnomalies.stream()
            .filter(l -> !hasMonthFilter || l.getCreatedAt().format(MONTH_KEY_FMT).equals(selectedMonth))
            .toList();
        int authAnomalies = (int) scopedAnomalies.stream()
            .filter(l -> isAuthAnomaly(l.getAction()))
            .count();

        YearMonth current = YearMonth.from(now);
        Map<YearMonth, List<Order>> ordersByMonth = rangeOrders.stream()
            .collect(Collectors.groupingBy(o -> YearMonth.from(o.getCreatedAt())));
        Map<YearMonth, List<TrackingEvent>> spamByMonth = rangeEvents.stream()
            .filter(e -> Boolean.TRUE.equals(e.getIsSuspicious()))
            .collect(Collectors.groupingBy(e -> YearMonth.from(e.getOccurredAt())));
        Map<YearMonth, Long> authAlertsByMonth = rangeAnomalies.stream()
            .filter(l -> isAuthAnomaly(l.getAction()))
            .collect(Collectors.groupingBy(l -> YearMonth.from(l.getCreatedAt()), Collectors.counting()));

        List<SafetyMonthlyPointDto> trend = new ArrayList<>();
        for (int i = 5; i >= 0; i--) {
            YearMonth ym = current.minusMonths(i);
            List<Order> mo = ordersByMonth.getOrDefault(ym, List.of());
            int failed = (int) mo.stream().filter(o -> "FAILED".equals(o.getStatus())).count();
            int cancelled = (int) mo.stream().filter(o -> "CANCELLED".equals(o.getStatus())).count();
            int spam = spamByMonth.getOrDefault(ym, List.of()).size();
            int authAlerts = authAlertsByMonth.getOrDefault(ym, 0L).intValue();
            String label = String.format("Thg %02d/%02d", ym.getMonthValue(), ym.getYear() % 100);
            trend.add(new SafetyMonthlyPointDto(ym.format(MONTH_KEY_FMT), label, failed, cancelled, spam, authAlerts));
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
            includeAlertDetails ? alerts.stream().limit(8).toList() : List.of()
        );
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
