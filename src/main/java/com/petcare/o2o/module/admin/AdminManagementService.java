package com.petcare.o2o.module.admin;

import com.petcare.o2o.common.exception.BadRequestException;
import com.petcare.o2o.common.exception.ConflictException;
import com.petcare.o2o.common.exception.ResourceNotFoundException;
import com.petcare.o2o.module.admin.AdminDtos.AdminOrderRecordDto;
import com.petcare.o2o.module.admin.AdminDtos.AdminTrackingEventDto;
import com.petcare.o2o.module.admin.AdminDtos.PatchProductRequest;
import com.petcare.o2o.module.admin.AdminDtos.ProductUpsertRequest;
import com.petcare.o2o.module.admin.AdminDtos.ServiceUpsertRequest;
import com.petcare.o2o.module.admin.AdminDtos.VoucherUpsertRequest;
import com.petcare.o2o.module.auth.SecurityAuditService;
import com.petcare.o2o.module.booking.BookingRepository;
import com.petcare.o2o.module.branch.Branch;
import com.petcare.o2o.module.branch.BranchRepository;
import com.petcare.o2o.module.catalog.CatalogDtos.PetServiceDto;
import com.petcare.o2o.module.catalog.CatalogDtos.ProductDto;
import com.petcare.o2o.module.catalog.ComboPackageRepository;
import com.petcare.o2o.module.catalog.FlashSaleService;
import com.petcare.o2o.module.catalog.PetService;
import com.petcare.o2o.module.catalog.PetServiceRepository;
import com.petcare.o2o.module.catalog.Product;
import com.petcare.o2o.module.catalog.ProductRepository;
import com.petcare.o2o.module.media.R2StorageService;
import com.petcare.o2o.module.order.Order;
import com.petcare.o2o.module.order.OrderDtos.OrderRecordDto;
import com.petcare.o2o.module.order.OrderDtos.VoucherRuleDto;
import com.petcare.o2o.module.order.OrderItemRepository;
import com.petcare.o2o.module.order.OrderMapperService;
import com.petcare.o2o.module.order.OrderRepository;
import com.petcare.o2o.module.order.Voucher;
import com.petcare.o2o.module.order.VoucherRepository;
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
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminManagementService {

    private final OrderRepository orderRepository;
    private final OrderMapperService orderMapperService;
    private final BookingRepository bookingRepository;
    private final BranchRepository branchRepository;
    private final ProductRepository productRepository;
    private final PetServiceRepository petServiceRepository;
    private final ComboPackageRepository comboPackageRepository;
    private final OrderItemRepository orderItemRepository;
    private final CareReminderRepository careReminderRepository;
    private final VoucherRepository voucherRepository;
    private final TrackingEventRepository trackingEventRepository;
    private final ReviewRepository reviewRepository;
    private final R2StorageService r2StorageService;
    private final SecurityAuditService securityAuditService;

    private final FlashSaleService sales;

    public AdminManagementService(
        FlashSaleService sales,
        OrderRepository orderRepository,
        OrderMapperService orderMapperService,
        BookingRepository bookingRepository,
        BranchRepository branchRepository,
        ProductRepository productRepository,
        PetServiceRepository petServiceRepository,
        ComboPackageRepository comboPackageRepository,
        OrderItemRepository orderItemRepository,
        CareReminderRepository careReminderRepository,
        VoucherRepository voucherRepository,
        TrackingEventRepository trackingEventRepository,
        ReviewRepository reviewRepository,
        R2StorageService r2StorageService,
        SecurityAuditService securityAuditService
    ) {
        this.sales = sales;
        this.orderRepository = orderRepository;
        this.orderMapperService = orderMapperService;
        this.bookingRepository = bookingRepository;
        this.branchRepository = branchRepository;
        this.productRepository = productRepository;
        this.petServiceRepository = petServiceRepository;
        this.comboPackageRepository = comboPackageRepository;
        this.orderItemRepository = orderItemRepository;
        this.careReminderRepository = careReminderRepository;
        this.voucherRepository = voucherRepository;
        this.trackingEventRepository = trackingEventRepository;
        this.reviewRepository = reviewRepository;
        this.r2StorageService = r2StorageService;
        this.securityAuditService = securityAuditService;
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
            .filter(o -> status == null || status.isBlank() || "ALL".equalsIgnoreCase(status)
                || ("PAID".equalsIgnoreCase(status) ? o.revenueRecognized()
                    : o.status().equalsIgnoreCase(status) || ("PROCESSING".equalsIgnoreCase(status) && "PAID".equals(o.status()))))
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
                !o.productItems().isEmpty(), o.bookings().stream().anyMatch(b -> AnalyticsOrderFilters.includesBooking(o.status(), b.status()))))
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

    public AdminOrderRecordDto orderDetail(Order order) {
        Map<UUID, String> branchNames = branchRepository.findAll().stream()
            .collect(Collectors.toMap(Branch::getId, Branch::getName));
        return toAdminOrderDto(orderMapperService.toOrderRecordDto(order), order, branchNames);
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
        String resolvedImage = r2StorageService.validateAndVerifyImageReference(
            req.imageObjectKey(),
            req.imageUrl(),
            "products",
            "/images/prod-kibble-dog.webp"
        );
        applyProductFields(p, req, resolvedImage);
        Product saved = productRepository.saveAndFlush(p);
        return productResult(saved, Boolean.TRUE.equals(req.isFlashSale()), req.flashSaleLimit());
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
        sales.checkRegularPrice(p.getId(), p.getPrice());
        Product saved = productRepository.saveAndFlush(p);
        if (R2StorageService.isR2ObjectKey(previousImage) && !previousImage.equals(saved.getImageUrl())) {
            r2StorageService.deleteObjectAfterCommitQuietly(previousImage);
        }
        return productResult(saved, false, null);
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
        return productResult(productRepository.saveAndFlush(p), Boolean.TRUE.equals(req.toggleFlashSale()), null);
    }

    // Backward compatibility for older product editors that send a quick-sale toggle.
    private ProductDto productResult(Product p, boolean toggle, Integer quota) {
        var current = sales.active().get(p.getId());
        if (toggle && current != null) {
            sales.save(current.id(), new FlashSaleService.Input(p.getId(), current.name(), current.salePrice(),
                current.startsAt(), current.endsAt(), false, current.quota()));
            current = null;
        } else if (toggle) {
            if (p.getOriginalPrice() == null || p.getOriginalPrice().compareTo(p.getPrice()) <= 0) {
                throw new BadRequestException("Hãy tạo chiến dịch có giá ưu đãi trong mục Khuyến mãi.");
            }
            BigDecimal discounted = p.getPrice();
            p.setPrice(p.getOriginalPrice());
            p.setOriginalPrice(null);
            productRepository.flush();
            OffsetDateTime now = OffsetDateTime.now();
            int limit = quota != null && quota > 0 ? quota : Math.max(1, p.getStockQty());
            current = sales.save(null, new FlashSaleService.Input(p.getId(), "Flash Sale · " + p.getCode(),
                discounted, now, now.plusHours(6), true, limit));
        }
        return ProductDto.from(p, List.of(), current);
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
        r2StorageService.deleteObjectAfterCommitQuietly(previousImage);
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
            r2StorageService.deleteObjectAfterCommitQuietly(previousImage);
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
        r2StorageService.deleteObjectAfterCommitQuietly(previousImage);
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
        Voucher v = voucherRepository.lockByCode(code.trim())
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
        Voucher v = voucherRepository.lockByCode(code.trim())
            .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy mã voucher " + code + "."));
        v.setActive(active != null ? active : !Boolean.TRUE.equals(v.getActive()));
        return VoucherRuleDto.from(voucherRepository.save(v));
    }

    @Transactional
    public void deleteVoucher(String code) {
        Voucher v = voucherRepository.lockByCode(code.trim())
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
            dto.paymentStatus(),
            dto.fulfillmentStatus(),
            dto.refundStatus(),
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
        if (!("PERCENT".equals(type) || "FLAT".equals(type)) || value.signum() <= 0 || value.stripTrailingZeros().scale() > 0
            || ("PERCENT".equals(type) && value.compareTo(BigDecimal.valueOf(100)) > 0)
            || (req.maxDiscount() != null && req.maxDiscount().signum() <= 0)
            || (req.minSubtotal() != null && req.minSubtotal().signum() < 0)) {
            throw new BadRequestException("Mức giảm hoặc giá trị tối thiểu không hợp lệ.");
        }
        if ((req.perCustomer() != null && req.perCustomer() <= 0)
            || (req.usageLimit() != null && (req.usageLimit() <= 0 || req.usageLimit() < v.getUsedCount()))) {
            throw new BadRequestException("Giới hạn phải dương và tổng lượt phải đủ cho số đã dùng.");
        }
        boolean firstOrder = "NEWPET30K".equalsIgnoreCase(v.getCode())
            || (req.newCustomerOnly() == null ? v.isNewCustomerOnly() : req.newCustomerOnly());
        v.setNewCustomerOnly(firstOrder);
        v.setPerCustomer(firstOrder ? Integer.valueOf(1) : req.perCustomer());
        if (req.stackable() != null) v.setStackable(req.stackable());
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

    @Transactional(readOnly = true)
    public List<AdminTrackingEventDto> listTrackingEvents(String eventName, String utmSource, int limit) {
        int safeLimit = Math.min(200, Math.max(1, limit));
        String eventFilter = eventName != null && !eventName.isBlank() && !"ALL".equalsIgnoreCase(eventName.trim())
            ? eventName.trim()
            : null;
        String utmFilter = utmSource != null && !utmSource.isBlank() && !"ALL".equalsIgnoreCase(utmSource.trim())
            ? utmSource.trim()
            : null;

        return trackingEventRepository.findFilteredRecent(
            eventFilter,
            utmFilter,
            org.springframework.data.domain.PageRequest.of(0, safeLimit)
        ).stream()
            .map(this::toTrackingEventDto)
            .toList();
    }

    @Transactional
    public void clearTrackingEvents(UUID actorId, String ip, String userAgent) {
        long count = trackingEventRepository.count();
        trackingEventRepository.deleteAllInBatch();
        securityAuditService.recordInCurrentTx(
            actorId,
            "ADMIN_CLEAR_TRACKING_EVENTS",
            ip,
            userAgent,
            "SUCCESS",
            true,
            "Admin đã xóa toàn bộ nhật ký sự kiện tracking (" + count + " bản ghi)"
        );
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
}
