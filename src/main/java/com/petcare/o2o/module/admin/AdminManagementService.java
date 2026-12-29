package com.petcare.o2o.module.admin;

import com.petcare.o2o.common.exception.BadRequestException;
import com.petcare.o2o.common.exception.ConflictException;
import com.petcare.o2o.common.exception.ResourceNotFoundException;
import com.petcare.o2o.common.util.HmacUtil;
import com.petcare.o2o.config.AppProperties;
import com.petcare.o2o.module.admin.AdminDtos.AdminOrderRecordDto;
import com.petcare.o2o.module.admin.AdminDtos.AdminTrackingEventDto;
import com.petcare.o2o.module.admin.AdminDtos.PatchProductRequest;
import com.petcare.o2o.module.admin.AdminDtos.ProductUpsertRequest;
import com.petcare.o2o.module.admin.AdminDtos.ServiceUpsertRequest;
import com.petcare.o2o.module.admin.AdminDtos.VoucherUpsertRequest;
import com.petcare.o2o.module.booking.Booking;
import com.petcare.o2o.module.booking.BookingRepository;
import com.petcare.o2o.module.branch.Branch;
import com.petcare.o2o.module.branch.BranchRepository;
import com.petcare.o2o.module.branch.BranchTimeSlotRepository;
import com.petcare.o2o.module.catalog.CatalogDtos.PetServiceDto;
import com.petcare.o2o.module.catalog.CatalogDtos.ProductDto;
import com.petcare.o2o.module.catalog.ComboPackageRepository;
import com.petcare.o2o.module.catalog.PetService;
import com.petcare.o2o.module.catalog.PetServiceRepository;
import com.petcare.o2o.module.catalog.Product;
import com.petcare.o2o.module.catalog.ProductRepository;
import com.petcare.o2o.module.media.R2StorageService;
import com.petcare.o2o.module.notification.NotificationService;
import com.petcare.o2o.module.notification.OrderConfirmedEvent;
import com.petcare.o2o.module.order.Order;
import com.petcare.o2o.module.order.OrderDtos.OrderRecordDto;
import com.petcare.o2o.module.order.OrderDtos.VoucherRuleDto;
import com.petcare.o2o.module.order.OrderItemRepository;
import com.petcare.o2o.module.order.OrderLifecycleService;
import com.petcare.o2o.module.order.OrderMapperService;
import com.petcare.o2o.module.order.OrderRepository;
import com.petcare.o2o.module.order.Voucher;
import com.petcare.o2o.module.order.VoucherRepository;
import com.petcare.o2o.module.payment.PaymentTransactionRepository;
import com.petcare.o2o.module.pet.CareReminder;
import com.petcare.o2o.module.pet.CareReminderRepository;
import com.petcare.o2o.module.review.ReviewRepository;
import com.petcare.o2o.module.tracking.TrackingEvent;
import com.petcare.o2o.module.tracking.TrackingEventRepository;
import java.math.BigDecimal;
import java.text.Normalizer;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminManagementService {

    private static final Set<String> VALID_ORDER_STATUSES = Set.of(
        "PENDING_PAYMENT", "PAID", "PROCESSING", "COMPLETED", "CANCELLED", "FAILED"
    );
    private static final Set<String> VALID_BOOKING_STATUSES = Set.of(
        "PENDING_PAYMENT", "CONFIRMED", "CHECKED_IN", "IN_SERVICE", "COMPLETED", "CANCELLED"
    );
    private static final Map<String, Set<String>> ALLOWED_ORDER_TRANSITIONS = Map.of(
        "PENDING_PAYMENT", Set.of("PAID", "PROCESSING", "CANCELLED", "FAILED"),
        "PAID", Set.of("PROCESSING", "COMPLETED", "CANCELLED"),
        "PROCESSING", Set.of("PAID", "COMPLETED", "CANCELLED"),
        "COMPLETED", Set.of(),
        "CANCELLED", Set.of(),
        "FAILED", Set.of()
    );
    private static final Map<String, Set<String>> ALLOWED_BOOKING_TRANSITIONS = Map.of(
        "PENDING_PAYMENT", Set.of("CONFIRMED", "CANCELLED"),
        "CONFIRMED", Set.of("CHECKED_IN", "CANCELLED"),
        "CHECKED_IN", Set.of("IN_SERVICE", "CANCELLED"),
        "IN_SERVICE", Set.of("COMPLETED"),
        "COMPLETED", Set.of(),
        "CANCELLED", Set.of()
    );

    private final OrderRepository orderRepository;
    private final OrderMapperService orderMapperService;
    private final OrderLifecycleService orderLifecycleService;
    private final BookingRepository bookingRepository;
    private final BranchRepository branchRepository;
    private final BranchTimeSlotRepository slotRepository;
    private final ProductRepository productRepository;
    private final PetServiceRepository petServiceRepository;
    private final ComboPackageRepository comboPackageRepository;
    private final OrderItemRepository orderItemRepository;
    private final CareReminderRepository careReminderRepository;
    private final VoucherRepository voucherRepository;
    private final PaymentTransactionRepository paymentTransactionRepository;
    private final TrackingEventRepository trackingEventRepository;
    private final ReviewRepository reviewRepository;
    private final NotificationService notificationService;
    private final R2StorageService r2StorageService;
    private final ApplicationEventPublisher eventPublisher;
    private final AppProperties appProperties;

    public AdminManagementService(
        OrderRepository orderRepository,
        OrderMapperService orderMapperService,
        OrderLifecycleService orderLifecycleService,
        BookingRepository bookingRepository,
        BranchRepository branchRepository,
        BranchTimeSlotRepository slotRepository,
        ProductRepository productRepository,
        PetServiceRepository petServiceRepository,
        ComboPackageRepository comboPackageRepository,
        OrderItemRepository orderItemRepository,
        CareReminderRepository careReminderRepository,
        VoucherRepository voucherRepository,
        PaymentTransactionRepository paymentTransactionRepository,
        TrackingEventRepository trackingEventRepository,
        ReviewRepository reviewRepository,
        NotificationService notificationService,
        R2StorageService r2StorageService,
        ApplicationEventPublisher eventPublisher,
        AppProperties appProperties
    ) {
        this.orderRepository = orderRepository;
        this.orderMapperService = orderMapperService;
        this.orderLifecycleService = orderLifecycleService;
        this.bookingRepository = bookingRepository;
        this.branchRepository = branchRepository;
        this.slotRepository = slotRepository;
        this.productRepository = productRepository;
        this.petServiceRepository = petServiceRepository;
        this.comboPackageRepository = comboPackageRepository;
        this.orderItemRepository = orderItemRepository;
        this.careReminderRepository = careReminderRepository;
        this.voucherRepository = voucherRepository;
        this.paymentTransactionRepository = paymentTransactionRepository;
        this.trackingEventRepository = trackingEventRepository;
        this.reviewRepository = reviewRepository;
        this.notificationService = notificationService;
        this.r2StorageService = r2StorageService;
        this.eventPublisher = eventPublisher;
        this.appProperties = appProperties;
    }

    @Transactional(readOnly = true)
    public List<AdminOrderRecordDto> listOrders(
        String search,
        String status,
        String paymentMethod,
        String branchId
    ) {
        return listOrders(search, status, paymentMethod, branchId, null, null, null, null, null);
    }

    @Transactional(readOnly = true)
    public List<AdminOrderRecordDto> listOrders(
        String search,
        String status,
        String paymentMethod,
        String branchId,
        String utmSource,
        String fromDate,
        String toDate,
        String segment,
        String category
    ) {
        LocalDate from = parseOptionalLocalDate(fromDate);
        LocalDate to = parseOptionalLocalDate(toDate);
        List<Order> allOrders = from != null && to != null
            ? orderRepository.findByCreatedAtBetweenOrderByCreatedAtDesc(from.atStartOfDay(), to.atTime(java.time.LocalTime.MAX))
            : orderRepository.findAll(Sort.by(Sort.Direction.DESC, "createdAt"));
        Map<UUID, Order> orderById = allOrders.stream().collect(Collectors.toMap(Order::getId, o -> o));
        Map<UUID, String> branchNameById = branchRepository.findAll().stream()
            .collect(Collectors.toMap(Branch::getId, Branch::getName));

        boolean matchCategory = category != null && !category.isBlank() && !"ALL".equalsIgnoreCase(category);
        Set<String> productIds = matchCategory ? productRepository.findByCategoryIgnoreCase(category.trim()).stream()
            .map(p -> p.getId().toString()).collect(Collectors.toSet()) : Set.of();
        Set<String> serviceIds = matchCategory ? petServiceRepository.findByCategoryIgnoreCase(category.trim()).stream()
            .map(s -> s.getId().toString()).collect(Collectors.toSet()) : Set.of();
        List<OrderRecordDto> mapped = orderMapperService.toOrderRecordDtos(allOrders);
        String q = search != null ? search.trim().toLowerCase(Locale.ROOT) : "";

        return mapped.stream()
            .map(dto -> toAdminOrderDto(dto, orderById.get(UUID.fromString(dto.orderId())), branchNameById))
            .filter(o -> status == null || status.isBlank() || "ALL".equalsIgnoreCase(status) || o.status().equalsIgnoreCase(status))
            .filter(o -> paymentMethod == null || paymentMethod.isBlank() || "ALL".equalsIgnoreCase(paymentMethod) || o.paymentMethod().equalsIgnoreCase(paymentMethod))
            .filter(o -> branchId == null || branchId.isBlank() || "ALL".equalsIgnoreCase(branchId)
                || branchId.equals(o.branchId())
                || (AnalyticsOrderFilters.UNASSIGNED_BRANCH.equalsIgnoreCase(branchId) && o.branchId() == null))
            .filter(o -> utmSource == null || utmSource.isBlank() || "ALL".equalsIgnoreCase(utmSource)
                || utmSource.equalsIgnoreCase(AnalyticsOrderFilters.normalizeUtm(o.utmSource())))
            .filter(o -> from == null || !o.createdAt().toLocalDate().isBefore(from))
            .filter(o -> to == null || !o.createdAt().toLocalDate().isAfter(to))
            .filter(o -> !matchCategory || o.productItems().stream().anyMatch(it -> productIds.contains(it.productId()))
                || o.bookings().stream().anyMatch(bk -> AnalyticsOrderFilters.includesBooking(o.status(), bk.status())
                    && serviceIds.contains(bk.serviceId())))
            .filter(o -> AnalyticsOrderFilters.matchesSegment(segment, orderById.get(UUID.fromString(o.orderId())).getOrderType(),
                !o.productItems().isEmpty(), !o.bookings().isEmpty()))
            .filter(o -> q.isEmpty()
                || o.orderCode().toLowerCase(Locale.ROOT).contains(q)
                || o.customerName().toLowerCase(Locale.ROOT).contains(q)
                || o.customerPhone().toLowerCase(Locale.ROOT).contains(q)
                || o.customerEmail().toLowerCase(Locale.ROOT).contains(q))
            .toList();
    }

    private LocalDate parseOptionalLocalDate(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return LocalDate.parse(raw.trim());
        } catch (DateTimeParseException ignored) {
            return null;
        }
    }

    @Transactional
    public AdminOrderRecordDto updateOrderStatus(UUID orderId, String rawStatus) {
        String nextStatus = rawStatus == null ? "" : rawStatus.trim().toUpperCase(Locale.ROOT);
        if (!VALID_ORDER_STATUSES.contains(nextStatus)) {
            throw new BadRequestException("Trạng thái đơn hàng không hợp lệ.");
        }

        Order order = orderRepository.findById(orderId)
            .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đơn hàng."));

        if (!nextStatus.equals(order.getStatus())) {
            String prevStatus = order.getStatus();
            Set<String> allowed = ALLOWED_ORDER_TRANSITIONS.getOrDefault(prevStatus, Set.of());
            if (!allowed.contains(nextStatus)) {
                throw new ConflictException(
                    "Không thể chuyển đơn hàng từ trạng thái \"" + prevStatus + "\" sang \"" + nextStatus + "\"."
                );
            }
            boolean wasActive = !"CANCELLED".equals(prevStatus) && !"FAILED".equals(prevStatus);
            boolean wasPending = "PENDING_PAYMENT".equals(prevStatus);

            if ("CANCELLED".equals(nextStatus) || "FAILED".equals(nextStatus)) {
                int updated = orderRepository.transitionOrderStatusIfIn(
                    orderId,
                    List.of(prevStatus),
                    nextStatus,
                    "ADMIN_" + nextStatus
                );
                if (updated == 0) {
                    throw new ConflictException("Đơn hàng vừa thay đổi trạng thái bởi giao dịch khác, vui lòng tải lại.");
                }
                order = orderRepository.findById(orderId).orElse(order);
                if (wasActive) {
                    orderLifecycleService.releaseResourcesOnAdminCancel(orderId);
                }
            } else {
                order.setStatus(nextStatus);
                if (("PAID".equals(nextStatus) || "COMPLETED".equals(nextStatus)) && order.getInvoiceSignature() == null) {
                    order.setInvoiceSignature(HmacUtil.hmacSha256Hex(
                        appProperties.security().invoiceHmacSecret(),
                        order.getId() + "|" + order.getOrderCode() + "|" + order.getTotalAmount() + "|" + LocalDateTime.now()
                    ));
                }
                orderRepository.save(order);

                if ("PROCESSING".equals(nextStatus)) {
                    for (Booking bk : bookingRepository.findByOrderId(orderId)) {
                        if ("PENDING_PAYMENT".equals(bk.getStatus())) {
                            bk.setStatus("CONFIRMED");
                            bookingRepository.save(bk);
                        }
                    }
                } else if ("PAID".equals(nextStatus) || "COMPLETED".equals(nextStatus)) {
                    paymentTransactionRepository.findTopByOrderIdOrderByCreatedAtDesc(orderId).ifPresent(txn -> {
                        txn.setStatus("SUCCESS");
                        txn.setChecksumVerified(true);
                        if (txn.getPaidAt() == null) {
                            txn.setPaidAt(LocalDateTime.now());
                        }
                        paymentTransactionRepository.save(txn);
                    });
                    List<Booking> bookings = bookingRepository.findByOrderId(orderId);
                    for (Booking bk : bookings) {
                        if ("COMPLETED".equals(nextStatus) && !"CANCELLED".equals(bk.getStatus())) {
                            bk.setStatus("COMPLETED");
                            bookingRepository.save(bk);
                        } else if ("PENDING_PAYMENT".equals(bk.getStatus())) {
                            bk.setStatus("CONFIRMED");
                            bookingRepository.save(bk);
                        }
                        if (!"CANCELLED".equals(bk.getStatus()) && !careReminderRepository.existsByBookingId(bk.getId())) {
                            PetService srv = petServiceRepository.findById(bk.getServiceId()).orElse(null);
                            if (srv != null && srv.getReminderCycleDays() != null) {
                                CareReminder reminder = new CareReminder();
                                reminder.setUserId(order.getUserId());
                                reminder.setBookingId(bk.getId());
                                reminder.setPetId(bk.getPetId());
                                reminder.setRecommendedServiceId(srv.getId());
                                reminder.setReminderType("VACCINATION".equals(srv.getCategory()) ? "Tiêm phòng định kỳ" : "Chăm sóc Spa định kỳ");
                                reminder.setDueDate(bk.getBookingDate().plusDays(srv.getReminderCycleDays()));
                                reminder.setStatus("PENDING");
                                careReminderRepository.save(reminder);
                            }
                        }
                    }
                    if (wasPending) {
                        eventPublisher.publishEvent(new OrderConfirmedEvent(orderId));
                    }
                }
            }

            notificationService.createNotification(
                order.getUserId(),
                "ORDER",
                "CANCELLED".equals(nextStatus) || "FAILED".equals(nextStatus) ? "warning" : "info",
                "Đơn #" + order.getOrderCode() + " cập nhật: " + translateOrderStatus(nextStatus),
                "Quản trị viên PetCare đã cập nhật trạng thái đơn #" + order.getOrderCode() + ".",
                "/tai-khoan/don-hang",
                order.getOrderCode(),
                null,
                null
            );
        }

        Map<UUID, String> branchNames = branchRepository.findAll().stream()
            .collect(Collectors.toMap(Branch::getId, Branch::getName));
        OrderRecordDto dto = orderMapperService.toOrderRecordDto(order);
        return toAdminOrderDto(dto, order, branchNames);
    }

    @Transactional
    public AdminOrderRecordDto updateBookingStatus(UUID bookingId, String rawStatus) {
        String nextStatus = rawStatus == null ? "" : rawStatus.trim().toUpperCase(Locale.ROOT);
        if (!VALID_BOOKING_STATUSES.contains(nextStatus)) {
            throw new BadRequestException("Trạng thái lịch hẹn không hợp lệ.");
        }

        Booking booking = bookingRepository.findById(bookingId)
            .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy lịch hẹn."));
        Order order = orderRepository.findById(booking.getOrderId())
            .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đơn hàng chứa lịch hẹn."));

        if (!nextStatus.equals(booking.getStatus())) {
            Set<String> allowed = ALLOWED_BOOKING_TRANSITIONS.getOrDefault(booking.getStatus(), Set.of());
            if (!allowed.contains(nextStatus)) {
                throw new ConflictException(
                    "Không thể chuyển lịch hẹn từ trạng thái \"" + booking.getStatus() + "\" sang \"" + nextStatus + "\"."
                );
            }
            boolean wasCancelled = "CANCELLED".equals(booking.getStatus());
            booking.setStatus(nextStatus);
            if ("CHECKED_IN".equals(nextStatus) && booking.getCheckedInAt() == null) {
                booking.setCheckedInAt(LocalDateTime.now());
            }
            bookingRepository.save(booking);

            if ("CANCELLED".equals(nextStatus) && !wasCancelled) {
                slotRepository.releaseSlotAtomically(booking.getSlotId());
                careReminderRepository.deleteByBookingId(booking.getId());
            }

            notificationService.createNotification(
                order.getUserId(),
                "BOOKING",
                "CANCELLED".equals(nextStatus) ? "warning" : "success",
                "Lịch hẹn bé " + booking.getPetNameSnapshot() + ": " + translateBookingStatus(nextStatus),
                "Lịch hẹn trong đơn #" + order.getOrderCode() + " đã chuyển sang \"" + translateBookingStatus(nextStatus) + "\".",
                "/tai-khoan/lich-hen",
                order.getOrderCode(),
                booking.getId(),
                null
            );
        }

        Map<UUID, String> branchNames = branchRepository.findAll().stream()
            .collect(Collectors.toMap(Branch::getId, Branch::getName));
        OrderRecordDto dto = orderMapperService.toOrderRecordDto(order);
        return toAdminOrderDto(dto, order, branchNames);
    }

    @Transactional
    public ProductDto createProduct(ProductUpsertRequest req) {
        validateProductReq(req);
        if (productRepository.existsBySkuIgnoreCase(req.sku().trim())) {
            throw new ConflictException("Mã SKU " + req.sku().trim() + " đã tồn tại.");
        }

        Product p = new Product();
        p.setId(UUID.randomUUID());
        p.setCode("prod_" + UUID.randomUUID().toString().substring(0, 8));
        p.setSlug(uniqueProductSlug(req.name(), null));
        p.setRatingAvg(BigDecimal.ZERO.setScale(1));
        p.setReviewCount(0);
        p.setFlashSaleSold(0);
        String resolvedImage = r2StorageService.validateAndVerifyImageReference(
            req.imageObjectKey(),
            req.imageUrl(),
            "products",
            "/images/prod-kibble-dog.webp"
        );
        applyProductFields(p, req, resolvedImage);
        return ProductDto.from(productRepository.save(p), List.of());
    }

    @Transactional
    public ProductDto updateProduct(UUID productId, ProductUpsertRequest req) {
        validateProductReq(req);
        Product p = productRepository.findById(productId)
            .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy sản phẩm."));
        if (!p.getSku().equalsIgnoreCase(req.sku().trim()) && productRepository.existsBySkuIgnoreCase(req.sku().trim())) {
            throw new ConflictException("Mã SKU " + req.sku().trim() + " đã tồn tại.");
        }
        String previousImage = p.getImageUrl();
        String resolvedImage = r2StorageService.validateAndVerifyImageReference(
            req.imageObjectKey(),
            req.imageUrl(),
            "products",
            previousImage != null && !previousImage.isBlank() ? previousImage : "/images/prod-kibble-dog.webp"
        );
        p.setSlug(uniqueProductSlug(req.name(), p.getId()));
        applyProductFields(p, req, resolvedImage);
        Product saved = productRepository.saveAndFlush(p);
        if (R2StorageService.isR2ObjectKey(previousImage) && !previousImage.equals(saved.getImageUrl())) {
            r2StorageService.deleteObjectQuietly(previousImage);
        }
        return ProductDto.from(saved, List.of());
    }

    @Transactional
    public ProductDto patchProduct(UUID productId, PatchProductRequest req) {
        Product p = productRepository.findById(productId)
            .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy sản phẩm."));
        if (req.stockDelta() != null && req.stockDelta() != 0) {
            int nextStock = p.getStockQty() + req.stockDelta();
            if (nextStock < 0) {
                throw new BadRequestException("Tồn kho sau điều chỉnh không thể nhỏ hơn 0.");
            }
            p.setStockQty(nextStock);
        }
        if (Boolean.TRUE.equals(req.toggleFlashSale())) {
            p.setIsFlashSale(!Boolean.TRUE.equals(p.getIsFlashSale()));
            if (Boolean.TRUE.equals(p.getIsFlashSale())) {
                int sold = p.getFlashSaleSold() != null ? p.getFlashSaleSold() : 0;
                if (p.getFlashSaleLimit() == null || p.getFlashSaleLimit() < sold) {
                    p.setFlashSaleLimit(sold + Math.max(10, p.getStockQty()));
                }
            }
        }
        return ProductDto.from(productRepository.save(p), List.of());
    }

    @Transactional
    public void deleteProduct(UUID productId) {
        Product p = productRepository.findById(productId)
            .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy sản phẩm."));
        if (orderItemRepository.existsByProductId(productId)
            || comboPackageRepository.existsByProductId(productId)
            || reviewRepository.existsByProductId(productId)) {
            throw new ConflictException("Không thể xóa sản phẩm đã phát sinh đơn hàng, đánh giá hoặc nằm trong Combo.");
        }
        String previousImage = p.getImageUrl();
        productRepository.delete(p);
        productRepository.flush();
        r2StorageService.deleteObjectQuietly(previousImage);
    }

    @Transactional
    public PetServiceDto createService(ServiceUpsertRequest req) {
        validateServiceReq(req);
        PetService s = new PetService();
        s.setId(UUID.randomUUID());
        s.setCode("srv_" + UUID.randomUUID().toString().substring(0, 8));
        s.setSlug(uniqueServiceSlug(req.name(), null));
        s.setRatingAvg(BigDecimal.ZERO.setScale(1));
        s.setReviewCount(0);
        String resolvedImage = r2StorageService.validateAndVerifyImageReference(
            req.imageObjectKey(),
            req.imageUrl(),
            "services",
            "/images/srv-grooming-korean.webp"
        );
        applyServiceFields(s, req, false, resolvedImage);
        PetService saved = petServiceRepository.save(s);
        syncServiceBranches(saved, req.branchIds());
        return PetServiceDto.from(saved, List.of());
    }

    @Transactional
    public PetServiceDto updateService(UUID serviceId, ServiceUpsertRequest req) {
        validateServiceReq(req);
        PetService s = petServiceRepository.findById(serviceId)
            .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy dịch vụ."));
        String previousImage = s.getImageUrl();
        String resolvedImage = r2StorageService.validateAndVerifyImageReference(
            req.imageObjectKey(),
            req.imageUrl(),
            "services",
            previousImage != null && !previousImage.isBlank() ? previousImage : "/images/srv-grooming-korean.webp"
        );
        s.setSlug(uniqueServiceSlug(req.name(), s.getId()));
        applyServiceFields(s, req, true, resolvedImage);
        PetService saved = petServiceRepository.saveAndFlush(s);
        syncServiceBranches(saved, req.branchIds());
        if (R2StorageService.isR2ObjectKey(previousImage) && !previousImage.equals(saved.getImageUrl())) {
            r2StorageService.deleteObjectQuietly(previousImage);
        }
        return PetServiceDto.from(saved, List.of());
    }

    @Transactional
    public void deleteService(UUID serviceId) {
        PetService s = petServiceRepository.findById(serviceId)
            .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy dịch vụ."));
        if (bookingRepository.existsByServiceId(serviceId)
            || comboPackageRepository.existsByServiceId(serviceId)
            || careReminderRepository.existsByRecommendedServiceId(serviceId)
            || reviewRepository.existsByServiceId(serviceId)) {
            throw new ConflictException("Không thể xóa dịch vụ đã phát sinh lịch hẹn, đánh giá hoặc đang gắn với Combo.");
        }
        String previousImage = s.getImageUrl();
        for (Branch b : branchRepository.findAll()) {
            if (b.getServicesAvailable().removeIf(item -> item.getId().equals(serviceId))) {
                branchRepository.save(b);
            }
        }
        petServiceRepository.delete(s);
        petServiceRepository.flush();
        r2StorageService.deleteObjectQuietly(previousImage);
    }

    @Transactional(readOnly = true)
    public List<VoucherRuleDto> listVouchers() {
        return voucherRepository.findAll().stream()
            .sorted(Comparator.comparing(Voucher::getCode))
            .map(VoucherRuleDto::from)
            .toList();
    }

    @Transactional
    public VoucherRuleDto createVoucher(VoucherUpsertRequest req) {
        String code = normalizeVoucherCode(req.code());
        if (voucherRepository.findByCodeIgnoreCase(code).isPresent()) {
            throw new ConflictException("Mã voucher " + code + " đã tồn tại.");
        }
        Voucher v = new Voucher();
        v.setId(UUID.randomUUID());
        v.setCode(code);
        v.setUsedCount(0);
        applyVoucherFields(v, req);
        return VoucherRuleDto.from(voucherRepository.save(v));
    }

    @Transactional
    public VoucherRuleDto updateVoucher(String code, VoucherUpsertRequest req) {
        Voucher v = voucherRepository.findByCodeIgnoreCase(code.trim())
            .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy mã voucher " + code + "."));
        if (req.code() != null && !req.code().isBlank()) {
            String nextCode = normalizeVoucherCode(req.code());
            if (!nextCode.equalsIgnoreCase(v.getCode()) && voucherRepository.findByCodeIgnoreCase(nextCode).isPresent()) {
                throw new ConflictException("Mã voucher " + nextCode + " đã tồn tại.");
            }
            v.setCode(nextCode);
        }
        applyVoucherFields(v, req);
        return VoucherRuleDto.from(voucherRepository.save(v));
    }

    @Transactional
    public VoucherRuleDto patchVoucher(String code, Boolean active) {
        Voucher v = voucherRepository.findByCodeIgnoreCase(code.trim())
            .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy mã voucher " + code + "."));
        v.setActive(active != null ? active : !Boolean.TRUE.equals(v.getActive()));
        return VoucherRuleDto.from(voucherRepository.save(v));
    }

    @Transactional
    public void deleteVoucher(String code) {
        Voucher v = voucherRepository.findByCodeIgnoreCase(code.trim())
            .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy mã voucher " + code + "."));
        if (orderRepository.existsByVoucherId(v.getId())) {
            throw new ConflictException("Không thể xóa mã giảm giá đã có đơn hàng sử dụng. Hãy tắt trạng thái hoạt động thay thế.");
        }
        voucherRepository.delete(v);
    }

    private AdminOrderRecordDto toAdminOrderDto(OrderRecordDto dto, Order ord, Map<UUID, String> branchNameById) {
        String branchId = AnalyticsOrderFilters.reportingBranchForOrderDto(
            ord == null ? null : ord.getPickupBranchId(), dto.bookings());
        String resolvedBranchId = AnalyticsOrderFilters.UNASSIGNED_BRANCH.equals(branchId) ? null : branchId;
        String resolvedBranchName = resolvedBranchId != null
            ? branchNameById.getOrDefault(UUID.fromString(resolvedBranchId), null)
            : null;
        return new AdminOrderRecordDto(
            dto.orderId(),
            dto.orderCode(),
            dto.createdAt(),
            dto.expiresAt(),
            dto.status(),
            dto.subtotal(),
            dto.discountAmount(),
            dto.shippingFee(),
            dto.totalAmount(),
            dto.deliveryMethod(),
            dto.paymentMethod(),
            dto.shippingAddress(),
            dto.voucherCode(),
            dto.utmSource(),
            dto.refCode(),
            dto.invoicePdfUrl(),
            dto.productItems(),
            dto.bookings(),
            ord != null ? ord.getCustomerName() : "",
            ord != null ? ord.getCustomerEmail() : "",
            ord != null ? ord.getCustomerPhone() : "",
            resolvedBranchId,
            resolvedBranchName,
            ord != null && ord.recognizesRevenue()
        );
    }

    private void validateProductReq(ProductUpsertRequest req) {
        if (req.sku() == null || req.sku().isBlank() || req.name() == null || req.name().isBlank()) {
            throw new BadRequestException("Tên sản phẩm và mã SKU không được để trống.");
        }
        if (req.price() == null || req.price().compareTo(BigDecimal.ZERO) <= 0) {
            throw new BadRequestException("Giá bán sản phẩm phải lớn hơn 0.");
        }
        if (req.stock() == null || req.stock() < 0) {
            throw new BadRequestException("Tồn kho không được âm.");
        }
    }

    private void applyProductFields(Product p, ProductUpsertRequest req, String resolvedImage) {
        p.setSku(req.sku().trim().toUpperCase(Locale.ROOT));
        p.setName(req.name().trim());
        p.setBrand(req.brand() != null && !req.brand().isBlank() ? req.brand().trim() : "PetCare");
        p.setCategory(req.category() != null && !req.category().isBlank() ? req.category().trim().toUpperCase(Locale.ROOT) : "FOOD");
        p.setPetType(req.petType() != null && !req.petType().isBlank() ? req.petType().trim().toUpperCase(Locale.ROOT) : "ALL");
        p.setPrice(req.price());
        p.setOriginalPrice(req.originalPrice());
        p.setStockQty(req.stock());
        p.setImageUrl(resolvedImage);
        p.setShortDescription(req.shortDescription() != null && !req.shortDescription().isBlank()
            ? req.shortDescription().trim()
            : req.name().trim());
        p.setDescription(req.description() != null && !req.description().isBlank()
            ? req.description().trim()
            : req.name().trim());
        boolean flash = Boolean.TRUE.equals(req.isFlashSale());
        p.setIsFlashSale(flash);
        if (flash) {
            int sold = p.getFlashSaleSold() != null ? p.getFlashSaleSold() : 0;
            Integer resolvedLimit;
            if (req.flashSaleLimit() != null && req.flashSaleLimit() > 0) {
                resolvedLimit = Math.max(req.flashSaleLimit(), sold);
            } else if (p.getFlashSaleLimit() != null && p.getFlashSaleLimit() > 0) {
                resolvedLimit = Math.max(p.getFlashSaleLimit(), sold);
            } else {
                resolvedLimit = sold + Math.max(10, req.stock());
            }
            p.setFlashSaleLimit(resolvedLimit);
        } else {
            p.setFlashSaleLimit(null);
        }
    }

    private void validateServiceReq(ServiceUpsertRequest req) {
        if (req.name() == null || req.name().isBlank()) {
            throw new BadRequestException("Tên dịch vụ không được để trống.");
        }
        if (req.price() == null || req.price().compareTo(BigDecimal.ZERO) <= 0) {
            throw new BadRequestException("Giá dịch vụ phải lớn hơn 0.");
        }
    }

    private void applyServiceFields(PetService s, ServiceUpsertRequest req, boolean isUpdate, String resolvedImage) {
        s.setName(req.name().trim());
        s.setCategory(req.category() != null && !req.category().isBlank() ? req.category().trim().toUpperCase(Locale.ROOT) : "SPA");
        s.setPetType(req.petType() != null && !req.petType().isBlank() ? req.petType().trim().toUpperCase(Locale.ROOT) : "ALL");
        s.setDurationMinutes(req.durationMinutes() != null && req.durationMinutes() >= 15 ? req.durationMinutes() : 60);
        s.setPrice(req.price());
        s.setOriginalPrice(req.originalPrice());
        s.setImageUrl(resolvedImage);
        s.setShortDescription(req.shortDescription() != null && !req.shortDescription().isBlank()
            ? req.shortDescription().trim()
            : req.name().trim());
        s.setDescription(req.description() != null && !req.description().isBlank()
            ? req.description().trim()
            : req.name().trim());
        if (req.reminderCycleDays() != null) {
            s.setReminderCycleDays(req.reminderCycleDays() > 0 ? req.reminderCycleDays() : null);
        } else if (!isUpdate) {
            s.setReminderCycleDays(null);
        }
    }

    private void syncServiceBranches(PetService service, List<String> branchIds) {
        if (branchIds == null) return;
        Set<UUID> targetIds = new LinkedHashSet<>();
        for (String raw : branchIds) {
            try {
                targetIds.add(UUID.fromString(raw.trim()));
            } catch (IllegalArgumentException ignored) {
                branchRepository.findByCode(raw.trim()).ifPresent(b -> targetIds.add(b.getId()));
            }
        }
        for (Branch b : branchRepository.findAll()) {
            boolean shouldInclude = targetIds.contains(b.getId());
            boolean currentlyIncluded = b.offersService(service.getId());
            if (shouldInclude && !currentlyIncluded) {
                b.getServicesAvailable().add(service);
                branchRepository.save(b);
            } else if (!shouldInclude && currentlyIncluded) {
                b.getServicesAvailable().removeIf(item -> item.getId().equals(service.getId()));
                branchRepository.save(b);
            }
        }
    }

    private String normalizeVoucherCode(String code) {
        if (code == null || code.isBlank()) {
            throw new BadRequestException("Mã voucher không được để trống.");
        }
        return code.trim().toUpperCase(Locale.ROOT);
    }

    private void applyVoucherFields(Voucher v, VoucherUpsertRequest req) {
        if (req.description() == null || req.description().isBlank()) {
            throw new BadRequestException("Mô tả điều kiện voucher không được để trống.");
        }
        String type;
        BigDecimal value;
        if (req.discountType() != null && req.discountValue() != null) {
            type = req.discountType().trim().toUpperCase(Locale.ROOT);
            value = req.discountValue();
        } else if (req.discountPercent() != null && req.discountPercent() > 0) {
            type = "PERCENT";
            value = BigDecimal.valueOf(req.discountPercent());
        } else if (req.flatDiscount() != null && req.flatDiscount().compareTo(BigDecimal.ZERO) > 0) {
            type = "FLAT";
            value = req.flatDiscount();
        } else {
            throw new BadRequestException("Vui lòng cung cấp mức giảm (% hoặc số tiền cố định).");
        }
        v.setDiscountType("FLAT".equals(type) ? "FLAT" : "PERCENT");
        v.setDiscountValue(value);
        v.setMaxDiscount("PERCENT".equals(v.getDiscountType()) ? req.maxDiscount() : null);
        v.setMinOrderValue(req.minSubtotal() != null ? req.minSubtotal() : BigDecimal.ZERO);
        v.setDescription(req.description().trim());
        v.setActive(req.active() == null || Boolean.TRUE.equals(req.active()));
        v.setUsageLimit(req.usageLimit());
        v.setExpiresAt(parseVoucherExpiresAt(req.expiresAt()));
    }

    private LocalDateTime parseVoucherExpiresAt(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim();
        try {
            if (trimmed.matches("\\d{4}-\\d{2}-\\d{2}")) {
                return LocalDate.parse(trimmed).atTime(23, 59, 59);
            }
            if (trimmed.endsWith("Z") || trimmed.matches(".*[+-]\\d{2}:\\d{2}$")) {
                return OffsetDateTime.parse(trimmed)
                    .atZoneSameInstant(ZoneId.of("Asia/Ho_Chi_Minh"))
                    .toLocalDateTime();
            }
            return LocalDateTime.parse(trimmed);
        } catch (DateTimeParseException ex) {
            throw new BadRequestException("Định dạng ngày hết hạn voucher không hợp lệ (dùng YYYY-MM-DD).");
        }
    }

    private String uniqueProductSlug(String name, UUID selfId) {
        String base = slugify(name);
        String candidate = base;
        int i = 2;
        while (productRepository.existsBySlugIgnoreCase(candidate)) {
            Product existing = productRepository.findBySlug(candidate).orElse(null);
            if (existing != null && existing.getId().equals(selfId)) break;
            candidate = base + "-" + i++;
        }
        return candidate;
    }

    private String uniqueServiceSlug(String name, UUID selfId) {
        String base = slugify(name);
        String candidate = base;
        int i = 2;
        while (petServiceRepository.existsBySlugIgnoreCase(candidate)) {
            PetService existing = petServiceRepository.findBySlug(candidate).orElse(null);
            if (existing != null && existing.getId().equals(selfId)) break;
            candidate = base + "-" + i++;
        }
        return candidate;
    }

    private String slugify(String input) {
        String normalized = Normalizer.normalize(input == null ? "petcare-item" : input, Normalizer.Form.NFD)
            .replaceAll("\\p{InCombiningDiacriticalMarks}+", "")
            .replace('đ', 'd')
            .replace('Đ', 'D')
            .toLowerCase(Locale.ROOT)
            .replaceAll("[^a-z0-9]+", "-")
            .replaceAll("(^-|-$)", "");
        return normalized.isBlank() ? "item-" + UUID.randomUUID().toString().substring(0, 6) : normalized;
    }

    private String translateOrderStatus(String status) {
        return switch (status) {
            case "PENDING_PAYMENT" -> "Chờ thanh toán";
            case "PAID" -> "Đã thanh toán";
            case "PROCESSING" -> "Đang xử lý";
            case "COMPLETED" -> "Hoàn tất";
            case "CANCELLED" -> "Đã hủy";
            case "FAILED" -> "Thanh toán lỗi";
            default -> status;
        };
    }

    @Transactional(readOnly = true)
    public List<AdminTrackingEventDto> listTrackingEvents(String eventName, String utmSource, int limit) {
        int safeLimit = Math.min(200, Math.max(1, limit));
        String eventFilter = eventName != null ? eventName.trim() : "";
        String utmFilter = utmSource != null ? utmSource.trim() : "";

        return trackingEventRepository.findAll(Sort.by(Sort.Direction.DESC, "occurredAt")).stream()
            .filter(e -> eventFilter.isEmpty() || "ALL".equalsIgnoreCase(eventFilter) || eventFilter.equalsIgnoreCase(e.getEventName()))
            .filter(e -> utmFilter.isEmpty() || "ALL".equalsIgnoreCase(utmFilter) || utmFilter.equalsIgnoreCase(e.getUtmSource()))
            .limit(safeLimit)
            .map(this::toTrackingEventDto)
            .toList();
    }

    @Transactional
    public void clearTrackingEvents() {
        trackingEventRepository.deleteAllInBatch();
    }

    private AdminTrackingEventDto toTrackingEventDto(TrackingEvent e) {
        return new AdminTrackingEventDto(
            e.getEventId(),
            e.getEventName(),
            e.getOccurredAt(),
            e.getSessionId(),
            e.getUserId() != null ? e.getUserId().toString() : null,
            e.getPagePath(),
            e.getEntityType(),
            e.getEntityId(),
            e.getOrderId(),
            e.getValue(),
            e.getUtmSource(),
            e.getUtmMedium(),
            e.getUtmCampaign(),
            e.getRefCode(),
            e.getDeviceType(),
            Boolean.TRUE.equals(e.getIsSuspicious())
        );
    }

    private String translateBookingStatus(String status) {
        return switch (status) {
            case "PENDING_PAYMENT" -> "Chờ thanh toán";
            case "CONFIRMED" -> "Đã xác nhận";
            case "CHECKED_IN" -> "Đã check-in";
            case "IN_SERVICE" -> "Đang làm dịch vụ";
            case "COMPLETED" -> "Hoàn thành";
            case "CANCELLED" -> "Đã hủy";
            default -> status;
        };
    }
}
