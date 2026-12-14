package com.petcare.o2o.module.order;

import com.petcare.o2o.common.exception.BadRequestException;
import com.petcare.o2o.common.exception.ConflictException;
import com.petcare.o2o.common.security.UserPrincipal;
import com.petcare.o2o.common.util.IpUtils;
import com.petcare.o2o.config.AppProperties;
import com.petcare.o2o.module.auth.User;
import com.petcare.o2o.module.auth.UserRepository;
import com.petcare.o2o.module.booking.Booking;
import com.petcare.o2o.module.booking.BookingRepository;
import com.petcare.o2o.module.booking.QrTokenService;
import com.petcare.o2o.module.branch.Branch;
import com.petcare.o2o.module.branch.BranchService;
import com.petcare.o2o.module.branch.BranchTimeSlot;
import com.petcare.o2o.module.branch.BranchTimeSlotRepository;
import com.petcare.o2o.module.branch.SlotGeneratorService;
import com.petcare.o2o.module.catalog.CatalogService;
import com.petcare.o2o.module.catalog.ComboPackage;
import com.petcare.o2o.module.catalog.PetService;
import com.petcare.o2o.module.catalog.Product;
import com.petcare.o2o.module.catalog.ProductRepository;
import com.petcare.o2o.module.order.OrderDtos.BookingLineRequest;
import com.petcare.o2o.module.order.OrderDtos.CheckoutRequest;
import com.petcare.o2o.module.order.OrderDtos.CheckoutResponse;
import com.petcare.o2o.module.order.OrderDtos.ProductLineRequest;
import com.petcare.o2o.module.order.OrderDtos.VoucherValidateRequest;
import com.petcare.o2o.module.order.OrderDtos.VoucherValidationResult;
import com.petcare.o2o.module.payment.PaymentTransaction;
import com.petcare.o2o.module.payment.PaymentTransactionRepository;
import com.petcare.o2o.module.payment.VnpayService;
import com.petcare.o2o.module.pet.Pet;
import com.petcare.o2o.module.pet.PetProfileService;
import jakarta.servlet.http.HttpServletRequest;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CheckoutService {

    private static final BigDecimal CROSS_SELL_RATE = new BigDecimal("0.10");
    private static final BigDecimal AFFILIATE_RATE = new BigDecimal("0.05");
    private static final BigDecimal STANDARD_SHIPPING_FEE = new BigDecimal("25000");
    private static final BigDecimal FREE_SHIPPING_THRESHOLD = new BigDecimal("499000");
    private static final SecureRandom RANDOM = new SecureRandom();

    private final UserRepository userRepository;
    private final VoucherRepository voucherRepository;
    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final BookingRepository bookingRepository;
    private final PaymentTransactionRepository paymentTransactionRepository;
    private final CatalogService catalogService;
    private final BranchService branchService;
    private final SlotGeneratorService slotGeneratorService;
    private final BranchTimeSlotRepository slotRepository;
    private final ProductRepository productRepository;
    private final PetProfileService petProfileService;
    private final QrTokenService qrTokenService;
    private final VnpayService vnpayService;
    private final AppProperties appProperties;

    public CheckoutService(
        UserRepository userRepository,
        VoucherRepository voucherRepository,
        OrderRepository orderRepository,
        OrderItemRepository orderItemRepository,
        BookingRepository bookingRepository,
        PaymentTransactionRepository paymentTransactionRepository,
        CatalogService catalogService,
        BranchService branchService,
        SlotGeneratorService slotGeneratorService,
        BranchTimeSlotRepository slotRepository,
        ProductRepository productRepository,
        PetProfileService petProfileService,
        QrTokenService qrTokenService,
        VnpayService vnpayService,
        AppProperties appProperties
    ) {
        this.userRepository = userRepository;
        this.voucherRepository = voucherRepository;
        this.orderRepository = orderRepository;
        this.orderItemRepository = orderItemRepository;
        this.bookingRepository = bookingRepository;
        this.paymentTransactionRepository = paymentTransactionRepository;
        this.catalogService = catalogService;
        this.branchService = branchService;
        this.slotGeneratorService = slotGeneratorService;
        this.slotRepository = slotRepository;
        this.productRepository = productRepository;
        this.petProfileService = petProfileService;
        this.qrTokenService = qrTokenService;
        this.vnpayService = vnpayService;
        this.appProperties = appProperties;
    }

    @Transactional(readOnly = true)
    public VoucherValidationResult validateVoucher(VoucherValidateRequest req) {
        String normalized = req.code().trim().toUpperCase(Locale.ROOT);
        Voucher voucher = voucherRepository.findByCodeIgnoreCase(normalized).orElse(null);
        if (voucher == null) {
            return new VoucherValidationResult(false, normalized, BigDecimal.ZERO, "", "Mã giảm giá không tồn tại hoặc đã hết hạn.");
        }
        if (!Boolean.TRUE.equals(voucher.getActive()) || (voucher.getExpiresAt() != null && LocalDateTime.now().isAfter(voucher.getExpiresAt()))) {
            return new VoucherValidationResult(false, voucher.getCode(), BigDecimal.ZERO, voucher.getDescription(), "Mã giảm giá đã hết hạn.");
        }
        if (voucher.getUsageLimit() != null && voucher.getUsedCount() >= voucher.getUsageLimit()) {
            return new VoucherValidationResult(false, voucher.getCode(), BigDecimal.ZERO, voucher.getDescription(), "Mã giảm giá đã hết lượt sử dụng.");
        }
        if (req.subtotal().compareTo(voucher.getMinOrderValue()) < 0) {
            return new VoucherValidationResult(
                false,
                voucher.getCode(),
                BigDecimal.ZERO,
                voucher.getDescription(),
                "Đơn tối thiểu " + voucher.getMinOrderValue().longValue() + "₫ để áp dụng mã " + voucher.getCode() + "."
            );
        }
        BigDecimal discount = voucher.calcDiscount(req.subtotal());
        return new VoucherValidationResult(true, voucher.getCode(), discount, voucher.getDescription(), "Áp dụng thành công mã " + voucher.getCode() + "!");
    }

    @Transactional
    public CheckoutResponse checkout(UserPrincipal principal, CheckoutRequest req, HttpServletRequest httpReq) {
        List<ProductLineRequest> prodReqs = req.productItems() != null ? req.productItems() : List.of();
        List<BookingLineRequest> bookReqs = req.bookingItems() != null ? req.bookingItems() : List.of();

        if (prodReqs.isEmpty() && bookReqs.isEmpty()) {
            throw new BadRequestException("Giỏ hàng đang trống, không thể tạo đơn hàng.");
        }

        boolean hasProduct = !prodReqs.isEmpty();
        boolean hasBooking = !bookReqs.isEmpty();

        if (!"PICKUP_AT_BRANCH".equals(req.deliveryMethod()) && !"HOME_DELIVERY".equals(req.deliveryMethod())) {
            throw new BadRequestException("Phương thức giao nhận không hợp lệ.");
        }
        if (hasProduct && "HOME_DELIVERY".equals(req.deliveryMethod())
            && (req.shippingAddress() == null || req.shippingAddress().isBlank())) {
            throw new BadRequestException("Vui lòng nhập địa chỉ giao hàng tận nơi.");
        }

        UUID orderId = UUID.randomUUID();
        String orderCode = generateOrderCode();

        // 1. Reserve Booking slots immediately & build Booking rows
        BigDecimal bookingSubtotal = BigDecimal.ZERO;
        List<Booking> bookingsToSave = new ArrayList<>();

        for (BookingLineRequest bReq : bookReqs) {
            Branch branch = branchService.resolveBranch(bReq.branchId());
            PetService srv = catalogService.resolveService(bReq.serviceId());
            if (!branch.offersService(srv.getId())) {
                throw new BadRequestException("Chi nhánh " + branch.getName() + " hiện chưa cung cấp dịch vụ " + srv.getName());
            }

            LocalTime startTime = LocalTime.parse(bReq.startTime());
            LocalTime endTime = LocalTime.parse(bReq.endTime());
            if (bReq.bookingDate().isBefore(LocalDate.now())
                || (bReq.bookingDate().isEqual(LocalDate.now()) && !startTime.isAfter(LocalTime.now()))) {
                throw new BadRequestException("Không thể đặt khung giờ trong quá khứ.");
            }

            BranchTimeSlot slot = slotGeneratorService.ensureSpecificSlot(branch.getId(), bReq.bookingDate(), startTime, endTime);
            int reserved = slotRepository.reserveSlotAtomically(slot.getId());
            if (reserved == 0) {
                throw new ConflictException("Khung giờ " + bReq.startTime() + " ngày " + bReq.bookingDate() + " đã hết chỗ. Vui lòng chọn giờ khác.");
            }

            Pet pet = petProfileService.upsertPetForBooking(
                principal.getId(),
                bReq.petInfo().petName(),
                bReq.petInfo().petType(),
                bReq.petInfo().weightKg(),
                bReq.petInfo().lastVaccineDate(),
                bReq.petInfo().notes()
            );

            UUID bookingId = UUID.randomUUID();
            String sig = qrTokenService.computeBookingSignature(bookingId, orderCode, branch.getCode(), bReq.bookingDate(), startTime);
            String qrToken = qrTokenService.buildQrToken(orderCode, branch.getCode(), bReq.bookingDate(), startTime, sig);

            Booking booking = new Booking();
            booking.setId(bookingId);
            booking.setOrderId(orderId);
            booking.setBranchId(branch.getId());
            booking.setSlotId(slot.getId());
            booking.setServiceId(srv.getId());
            booking.setPetId(pet.getId());
            booking.setBookingDate(bReq.bookingDate());
            booking.setStartTime(startTime);
            booking.setEndTime(endTime);
            booking.setPetNameSnapshot(pet.getName());
            booking.setServicePriceSnapshot(srv.getPrice());
            booking.setNotes(bReq.petInfo().notes());
            booking.setStatus("PENDING_PAYMENT");
            booking.setQrToken(qrToken);
            booking.setQrSignature(sig);
            bookingsToSave.add(booking);

            bookingSubtotal = bookingSubtotal.add(srv.getPrice());
        }

        // 2. Deduct Product stock immediately & build OrderItem rows
        BigDecimal productSubtotal = BigDecimal.ZERO;
        List<OrderItem> itemsToSave = new ArrayList<>();

        for (ProductLineRequest pReq : prodReqs) {
            Product product = catalogService.resolveProduct(pReq.productId());
            int deducted = productRepository.deductStockAtomically(product.getId(), pReq.quantity());
            if (deducted == 0) {
                throw new ConflictException("Sản phẩm \"" + product.getName() + "\" không đủ tồn kho hoặc đã hết suất Flash Sale.");
            }

            UUID comboId = null;
            if (pReq.comboId() != null && !pReq.comboId().isBlank()) {
                ComboPackage combo = catalogService.resolveCombo(pReq.comboId());
                comboId = combo.getId();
            }

            OrderItem item = new OrderItem();
            item.setOrderId(orderId);
            item.setProductId(product.getId());
            item.setComboId(comboId);
            item.setProductNameSnapshot(product.getName());
            item.setUnitPriceSnapshot(product.getPrice());
            item.setQuantity(pReq.quantity());
            item.setIsCrossSell(Boolean.TRUE.equals(pReq.isCrossSell()) || hasBooking);
            itemsToSave.add(item);

            productSubtotal = productSubtotal.add(product.getPrice().multiply(BigDecimal.valueOf(pReq.quantity())));
        }

        // 3. Calculate Cross-sell, Shipping, Voucher & Totals
        boolean isCrossSellOrder = hasProduct && hasBooking;
        BigDecimal crossSellDiscount = isCrossSellOrder
            ? productSubtotal.multiply(CROSS_SELL_RATE).setScale(0, RoundingMode.HALF_UP)
            : BigDecimal.ZERO;

        BigDecimal subtotal = productSubtotal.add(bookingSubtotal);

        BigDecimal shippingFee = (!hasProduct || "PICKUP_AT_BRANCH".equals(req.deliveryMethod())
            || productSubtotal.compareTo(FREE_SHIPPING_THRESHOLD) >= 0)
            ? BigDecimal.ZERO
            : STANDARD_SHIPPING_FEE;

        UUID voucherId = null;
        String appliedVoucherCode = null;
        BigDecimal voucherDiscount = BigDecimal.ZERO;

        if (req.voucherCode() != null && !req.voucherCode().isBlank()) {
            Voucher voucher = voucherRepository.findByCodeIgnoreCase(req.voucherCode().trim())
                .orElseThrow(() -> new BadRequestException("Mã giảm giá không tồn tại."));
            if (!voucher.isApplicable(subtotal)) {
                throw new BadRequestException("Đơn hàng chưa đạt điều kiện áp dụng mã " + voucher.getCode() + ".");
            }
            int vUpdated = voucherRepository.incrementUsedCountAtomically(voucher.getId());
            if (vUpdated == 0) {
                throw new ConflictException("Mã giảm giá " + voucher.getCode() + " đã hết lượt sử dụng.");
            }
            BigDecimal rawDiscount = voucher.calcDiscount(subtotal);
            BigDecimal remainingAfterCrossSell = subtotal.subtract(crossSellDiscount).max(BigDecimal.ZERO);
            voucherDiscount = rawDiscount.min(remainingAfterCrossSell);
            voucherId = voucher.getId();
            appliedVoucherCode = voucher.getCode();
        }

        // 4. Attribution & Affiliate Commission (block self-referral!)
        String utmSource = req.attribution() != null && req.attribution().utmSource() != null && !req.attribution().utmSource().isBlank()
            ? req.attribution().utmSource().trim()
            : "direct";
        String utmMedium = req.attribution() != null ? req.attribution().utmMedium() : null;
        String utmCampaign = req.attribution() != null ? req.attribution().utmCampaign() : null;
        String sessionId = req.attribution() != null ? req.attribution().sessionId() : null;
        String rawRefCode = req.attribution() != null && req.attribution().refCode() != null && !req.attribution().refCode().isBlank()
            ? req.attribution().refCode().trim().toUpperCase(Locale.ROOT)
            : null;

        UUID referrerUserId = null;
        String finalRefCode = null;
        if (rawRefCode != null) {
            User referrer = userRepository.findByReferralCodeIgnoreCase(rawRefCode).orElse(null);
            if (referrer != null && !referrer.getId().equals(principal.getId())) {
                referrerUserId = referrer.getId();
                finalRefCode = referrer.getReferralCode();
            }
        }

        LocalDateTime now = LocalDateTime.now();
        LocalDateTime expiresAt = now.plusMinutes(appProperties.booking().holdMinutes());

        Order order = new Order();
        order.setId(orderId);
        order.setUserId(principal.getId());
        order.setOrderCode(orderCode);
        order.setOrderType(isCrossSellOrder ? "MIXED_CROSS_SELL" : (hasBooking ? "BOOKING_ONLY" : "PRODUCT_ONLY"));
        order.setDeliveryMethod(req.deliveryMethod());
        order.setStatus("PENDING_PAYMENT");
        order.setCustomerName(req.customerName().trim());
        order.setCustomerEmail(req.customerEmail().trim());
        order.setCustomerPhone(req.customerPhone().trim());
        order.setShippingAddress(req.shippingAddress());
        order.setSubtotal(subtotal);
        order.setCrossSellDiscount(crossSellDiscount);
        order.setVoucherDiscount(voucherDiscount);
        order.setShippingFee(shippingFee);
        order.recalculateTotals();
        order.setVoucherId(voucherId);
        order.setVoucherCode(appliedVoucherCode);
        order.setUtmSource(utmSource);
        order.setUtmMedium(utmMedium);
        order.setUtmCampaign(utmCampaign);
        order.setRefCode(finalRefCode);
        order.setReferrerUserId(referrerUserId);
        order.setSessionId(sessionId);
        order.setCommissionAmount(
            referrerUserId != null
                ? order.getTotalAmount().multiply(AFFILIATE_RATE).setScale(0, RoundingMode.HALF_UP)
                : BigDecimal.ZERO
        );
        order.setExpiresAt(expiresAt);
        order.setCreatedAt(now);

        orderRepository.save(order);
        orderItemRepository.saveAll(itemsToSave);
        bookingRepository.saveAll(bookingsToSave);

        String txnRef = orderCode;
        PaymentTransaction txn = new PaymentTransaction();
        txn.setOrderId(orderId);
        txn.setTxnRef(txnRef);
        txn.setAmount(order.getTotalAmount());
        txn.setStatus("PENDING");
        txn.setChecksumVerified(false);
        paymentTransactionRepository.save(txn);

        String payUrl = vnpayService.createPaymentUrl(
            txnRef,
            orderCode,
            order.getTotalAmount(),
            IpUtils.extractClientIp(httpReq),
            appProperties.booking().holdMinutes()
        );

        return new CheckoutResponse(orderId.toString(), orderCode, order.getTotalAmount(), payUrl, expiresAt);
    }

    private String generateOrderCode() {
        String code;
        do {
            long num = 100000 + RANDOM.nextInt(900000);
            code = "PC" + num;
        } while (orderRepository.findByOrderCode(code).isPresent());
        return code;
    }
}
