package com.petcare.o2o.module.order;

import com.petcare.o2o.common.exception.BadRequestException;
import com.petcare.o2o.common.exception.ConflictException;
import com.petcare.o2o.common.security.UserPrincipal;
import com.petcare.o2o.common.util.HmacUtil;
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
import com.petcare.o2o.module.catalog.FlashSaleService;
import com.petcare.o2o.module.catalog.PetService;
import com.petcare.o2o.module.catalog.Product;
import com.petcare.o2o.module.catalog.ProductRepository;
import com.petcare.o2o.module.notification.NotificationService;
import com.petcare.o2o.module.notification.OrderConfirmedEvent;
import com.petcare.o2o.module.order.OrderDtos.BookingLineRequest;
import com.petcare.o2o.module.order.OrderDtos.CheckoutRequest;
import com.petcare.o2o.module.order.OrderDtos.CheckoutResponse;
import com.petcare.o2o.module.order.OrderDtos.ProductLineRequest;
import com.petcare.o2o.module.order.OrderDtos.VoucherValidateRequest;
import com.petcare.o2o.module.order.OrderDtos.VoucherValidationResult;
import com.petcare.o2o.module.payment.PaymentTransaction;
import com.petcare.o2o.module.payment.PaymentTransactionRepository;
import com.petcare.o2o.module.payment.VnpayService;
import com.petcare.o2o.module.pet.CareReminder;
import com.petcare.o2o.module.pet.CareReminderRepository;
import com.petcare.o2o.module.pet.Pet;
import com.petcare.o2o.module.pet.PetProfileService;
import jakarta.servlet.http.HttpServletRequest;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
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
    private final OrderHistory history;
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
    private final CareReminderRepository careReminderRepository;
    private final QrTokenService qrTokenService;
    private final VnpayService vnpayService;
    private final ApplicationEventPublisher eventPublisher;
    private final NotificationService notificationService;
    private final AppProperties appProperties;

    private final FlashSaleService sales;

    public CheckoutService(
        FlashSaleService sales,
        UserRepository userRepository,
        VoucherRepository voucherRepository,
        OrderHistory history,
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
        CareReminderRepository careReminderRepository,
        QrTokenService qrTokenService,
        VnpayService vnpayService,
        ApplicationEventPublisher eventPublisher,
        NotificationService notificationService,
        AppProperties appProperties
    ) {
        this.sales = sales;
        this.userRepository = userRepository;
        this.voucherRepository = voucherRepository;
        this.history = history;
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
        this.careReminderRepository = careReminderRepository;
        this.qrTokenService = qrTokenService;
        this.vnpayService = vnpayService;
        this.eventPublisher = eventPublisher;
        this.notificationService = notificationService;
        this.appProperties = appProperties;
    }

    private String voucherRestriction(Voucher voucher, UUID customer, boolean otherDiscount) {
        if (!voucher.isStackable() && otherDiscount) return "Mã này không dùng chung với Flash Sale, combo hoặc giảm giá mua kèm.";
        if (!voucher.isNewCustomerOnly() && voucher.getPerCustomer() == null) return null;
        if (customer == null) return "Vui lòng đăng nhập để kiểm tra điều kiện của mã.";
        if (voucher.isNewCustomerOnly() && orderRepository.activeOrderCount(customer) > 0) {
            return "Mã chỉ áp dụng cho đơn đầu tiên. Đơn đang chờ thanh toán cũng được tính.";
        }
        if (voucher.getPerCustomer() != null && orderRepository.voucherUses(customer, voucher.getId()) >= voucher.getPerCustomer()) {
            return "Bạn đã dùng hết lượt của mã giảm giá này.";
        }
        return null;
    }

    @Transactional(readOnly = true)
    public VoucherValidationResult validateVoucher(VoucherValidateRequest req, UUID customer) {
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
        String restriction = voucherRestriction(voucher, customer, Boolean.TRUE.equals(req.hasOtherDiscount()));
        if (restriction != null) return new VoucherValidationResult(false, normalized, BigDecimal.ZERO, voucher.getDescription(), restriction);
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
        String paymentMethod = (req.paymentMethod() == null || req.paymentMethod().isBlank())
            ? "VNPAY"
            : req.paymentMethod().trim().toUpperCase(Locale.ROOT);
        boolean shipping = hasProduct && "HOME_DELIVERY".equals(req.deliveryMethod());
        if (!"VNPAY".equals(paymentMethod)) {
            if (shipping && hasBooking) {
                throw new BadRequestException("Đơn có lịch hẹn và giao tận nơi cần thanh toán qua VNPay.");
            }
            if (shipping && "PAY_AT_STORE".equals(paymentMethod)) paymentMethod = "COD";
            if (!(shipping ? "COD" : "PAY_AT_STORE").equals(paymentMethod)) {
                throw new BadRequestException("Phương thức thanh toán không phù hợp với hình thức nhận hàng.");
            }
        }
        if (hasProduct && "HOME_DELIVERY".equals(req.deliveryMethod())
            && (req.shippingAddress() == null || req.shippingAddress().isBlank())) {
            throw new BadRequestException("Vui lòng nhập địa chỉ giao hàng tận nơi.");
        }
        UUID pickupBranchId = null;
        if (req.pickupBranchId() != null && !req.pickupBranchId().isBlank()) {
            pickupBranchId = branchService.resolveBranch(req.pickupBranchId()).getId();
        }
        boolean payOnReceipt = !"VNPAY".equals(paymentMethod);

        // Serialize first-order eligibility and voucher usage, including a checkout without a code.
        userRepository.lockForCheckout(principal.getId())
            .orElseThrow(() -> new BadRequestException("Không tìm thấy khách hàng."));
        UUID orderId = UUID.randomUUID();
        String orderCode = generateOrderCode();

        // 1. Reserve Booking slots immediately & build Booking rows
        BigDecimal bookingSubtotal = BigDecimal.ZERO;
        List<Booking> bookingsToSave = new ArrayList<>();
        List<PetService> bookingServices = new ArrayList<>();
        Map<UUID, Deque<BigDecimal>> bookingsByServiceId = new HashMap<>();

        for (BookingLineRequest bReq : bookReqs) {
            Branch branch = branchService.resolveBranch(bReq.branchId());
            PetService srv = catalogService.resolveService(bReq.serviceId());
            if (!branch.offersService(srv.getId())) {
                throw new BadRequestException("Chi nhánh " + branch.getName() + " hiện chưa cung cấp dịch vụ " + srv.getName());
            }

            LocalTime startTime;
            LocalTime endTime;
            try {
                startTime = LocalTime.parse(bReq.startTime());
                endTime = LocalTime.parse(bReq.endTime());
            } catch (DateTimeParseException ex) {
                throw new BadRequestException("Định dạng khung giờ không hợp lệ (dùng HH:mm).");
            }
            if (!endTime.isAfter(startTime)) {
                throw new BadRequestException("Giờ kết thúc phải sau giờ bắt đầu.");
            }
            LocalDate today = LocalDate.now();
            if (bReq.bookingDate().isBefore(today)
                || (bReq.bookingDate().isEqual(today) && !startTime.isAfter(LocalTime.now()))) {
                throw new BadRequestException("Không thể đặt khung giờ trong quá khứ.");
            }
            if (bReq.bookingDate().isAfter(today.plusDays(SlotGeneratorService.MAX_BOOKING_ADVANCE_DAYS))) {
                throw new BadRequestException("Chỉ hỗ trợ đặt lịch trước tối đa " + SlotGeneratorService.MAX_BOOKING_ADVANCE_DAYS + " ngày.");
            }
            if (!BranchService.fitsBeforeClosing(startTime, srv, branch.getOpenHours())) {
                throw new BadRequestException(
                    "Khung giờ " + bReq.startTime() + " không đủ thời lượng dịch vụ (" + srv.getDurationMinutes()
                        + " phút) trước giờ đóng cửa chi nhánh (" + BranchService.parseClosingTime(branch.getOpenHours()) + ")."
                );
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
            booking.setStatus(payOnReceipt ? "CONFIRMED" : "PENDING_PAYMENT");
            booking.setQrToken(qrToken);
            booking.setQrSignature(sig);
            bookingsToSave.add(booking);
            bookingServices.add(srv);

            bookingSubtotal = bookingSubtotal.add(srv.getPrice());
            bookingsByServiceId
                .computeIfAbsent(srv.getId(), ignored -> new ArrayDeque<>())
                .addLast(srv.getPrice());
        }

        // 2. Deduct Product stock immediately & build OrderItem rows
        BigDecimal productSubtotal = BigDecimal.ZERO;
        BigDecimal comboSavings = BigDecimal.ZERO;
        BigDecimal regularCrossSellProductSubtotal = BigDecimal.ZERO;
        List<OrderItem> itemsToSave = new ArrayList<>();

        Set<UUID> heldSaleProducts = new HashSet<>();
        for (ProductLineRequest pReq : prodReqs) {
            Product product = catalogService.resolveProduct(pReq.productId());
            var offer = sales.reserve(product, pReq.quantity(), heldSaleProducts);
            BigDecimal unitPrice = offer == null ? product.getPrice() : offer.salePrice();
            if (pReq.expectedUnitPrice() != null && unitPrice.compareTo(pReq.expectedUnitPrice()) != 0) {
                throw new ConflictException("Giá " + product.getName() + " đã thay đổi. Vui lòng cập nhật giỏ hàng.");
            }
            int deducted = productRepository.deductStockAtomically(product.getId(), pReq.quantity());
            if (deducted == 0) {
                throw new ConflictException("Sản phẩm \"" + product.getName() + "\" không đủ tồn kho hoặc đã hết suất Flash Sale.");
            }

            ComboPackage matchedCombo = null;
            if (pReq.comboId() != null && !pReq.comboId().isBlank()) {
                ComboPackage combo = catalogService.resolveCombo(pReq.comboId());
                if (!combo.isActive()) {
                    throw new ConflictException("Combo đã ngừng áp dụng. Vui lòng cập nhật giỏ hàng.");
                }
                if (combo.getProductId().equals(product.getId())) {
                    matchedCombo = combo;
                }
            }

            OrderItem item = new OrderItem();
            item.setOrderId(orderId);
            item.setProductId(product.getId());
            item.setComboId(matchedCombo != null ? matchedCombo.getId() : null);
            item.setProductNameSnapshot(product.getName());
            item.setFlashSaleId(offer == null ? null : offer.id());
            item.setUnitPriceSnapshot(unitPrice);
            item.setQuantity(pReq.quantity());
            item.setIsCrossSell(Boolean.TRUE.equals(pReq.isCrossSell()) || hasBooking);
            itemsToSave.add(item);

            BigDecimal lineSubtotal = unitPrice.multiply(BigDecimal.valueOf(pReq.quantity()));
            productSubtotal = productSubtotal.add(lineSubtotal);

            Deque<BigDecimal> serviceQueue = matchedCombo != null
                ? bookingsByServiceId.get(matchedCombo.getServiceId())
                : null;

            if (matchedCombo != null && serviceQueue != null && !serviceQueue.isEmpty()) {
                int remainingQty = pReq.quantity();
                BigDecimal standardUnitCrossSell = unitPrice
                    .multiply(CROSS_SELL_RATE)
                    .setScale(0, RoundingMode.HALF_UP);

                while (remainingQty > 0 && !serviceQueue.isEmpty()) {
                    BigDecimal srvPrice = serviceQueue.pollFirst();
                    BigDecimal grossSavings = srvPrice.add(unitPrice).subtract(matchedCombo.getComboPrice());
                    if (grossSavings.compareTo(standardUnitCrossSell) > 0) {
                        comboSavings = comboSavings.add(grossSavings);
                    } else {
                        regularCrossSellProductSubtotal = regularCrossSellProductSubtotal.add(unitPrice);
                    }
                    remainingQty -= 1;
                }
                if (remainingQty > 0) {
                    regularCrossSellProductSubtotal = regularCrossSellProductSubtotal.add(
                        unitPrice.multiply(BigDecimal.valueOf(remainingQty))
                    );
                }
            } else {
                regularCrossSellProductSubtotal = regularCrossSellProductSubtotal.add(lineSubtotal);
            }
        }

        // 3. Calculate Combo + Cross-sell, Shipping, Voucher & Totals
        boolean isCrossSellOrder = hasProduct && hasBooking;
        BigDecimal regularCrossSellDiscount = isCrossSellOrder
            ? regularCrossSellProductSubtotal.multiply(CROSS_SELL_RATE).setScale(0, RoundingMode.HALF_UP)
            : BigDecimal.ZERO;
        BigDecimal crossSellDiscount = comboSavings.add(regularCrossSellDiscount);

        BigDecimal subtotal = productSubtotal.add(bookingSubtotal);

        BigDecimal shippingFee = (!hasProduct || "PICKUP_AT_BRANCH".equals(req.deliveryMethod())
            || productSubtotal.compareTo(FREE_SHIPPING_THRESHOLD) >= 0)
            ? BigDecimal.ZERO
            : STANDARD_SHIPPING_FEE;

        UUID voucherId = null;
        String appliedVoucherCode = null;
        BigDecimal voucherDiscount = BigDecimal.ZERO;

        if (req.voucherCode() != null && !req.voucherCode().isBlank()) {
            Voucher voucher = voucherRepository.lockByCode(req.voucherCode().trim())
                .orElseThrow(() -> new BadRequestException("Mã giảm giá không tồn tại."));
            if (!voucher.isApplicable(subtotal)) {
                throw new BadRequestException("Đơn hàng chưa đạt điều kiện áp dụng mã " + voucher.getCode() + ".");
            }
            String restriction = voucherRestriction(voucher, principal.getId(), !heldSaleProducts.isEmpty() || crossSellDiscount.signum() > 0);
            if (restriction != null) throw new BadRequestException(restriction);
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
        order.setPaymentMethod(paymentMethod);
        order.setPickupBranchId(pickupBranchId);
        if (hasProduct) order.setFulfillmentStatus("PENDING");
        order.setStatus(payOnReceipt ? "PROCESSING" : "PENDING_PAYMENT");
        order.setCustomerName(req.customerName().trim());
        order.setCustomerEmail(req.customerEmail().trim());
        order.setCustomerPhone(req.customerPhone().trim());
        order.setShippingAddress(req.shippingAddress());
        order.setSubtotal(subtotal);
        order.setCrossSellDiscount(crossSellDiscount);
        order.setVoucherDiscount(voucherDiscount);
        order.setShippingFee(shippingFee);
        order.recalculateTotals();
        if (req.expectedTotal() != null && req.expectedTotal().compareTo(order.getTotalAmount()) != 0) {
            throw new ConflictException("Tổng thanh toán đã thay đổi. Vui lòng xem lại giỏ hàng trước khi đặt.");
        }
        if ("VNPAY".equals(paymentMethod) && order.getTotalAmount().compareTo(BigDecimal.valueOf(5000)) < 0) {
            throw new BadRequestException(
                "VNPay yêu cầu số tiền thanh toán tối thiểu 5.000₫. Vui lòng chọn thanh toán tại chi nhánh hoặc COD."
            );
        }
        order.setVoucherId(voucherId);
        order.setVoucherCode(appliedVoucherCode);
        order.setUtmSource(utmSource);
        order.setUtmMedium(utmMedium);
        order.setUtmCampaign(utmCampaign);
        order.setRefCode(finalRefCode);
        order.setReferrerUserId(referrerUserId);
        order.setSessionId(sessionId);
        if (req.attribution() != null) order.setAnalyticsIds(req.attribution().gaClientId(), req.attribution().gaSessionId());
        order.setCommissionAmount(
            referrerUserId != null
                ? order.getTotalAmount().multiply(AFFILIATE_RATE).setScale(0, RoundingMode.HALF_UP)
                : BigDecimal.ZERO
        );
        order.setExpiresAt(expiresAt);
        order.setCreatedAt(now);
        if (payOnReceipt) {
            order.setInvoiceSignature(HmacUtil.hmacSha256Hex(
                appProperties.security().invoiceHmacSecret(),
                orderId + "|" + orderCode + "|" + order.getTotalAmount() + "|" + now
            ));
        }

        orderRepository.save(order);
        orderItemRepository.saveAll(itemsToSave);
        bookingRepository.saveAll(bookingsToSave);
        // The JDBC history insert needs the order to exist in this transaction.
        orderRepository.flush();
        history.add(orderId, principal, "Tạo đơn hàng");

        String txnRef = orderCode;
        PaymentTransaction txn = new PaymentTransaction();
        txn.setOrderId(orderId);
        txn.setTxnRef(txnRef);
        txn.setAmount(order.getTotalAmount());
        txn.setStatus("PENDING");
        txn.setChecksumVerified(false);
        paymentTransactionRepository.save(txn);

        if (payOnReceipt) {
            for (int i = 0; i < bookingsToSave.size(); i++) {
                Booking bk = bookingsToSave.get(i);
                PetService srv = bookingServices.get(i);
                if (srv.getReminderCycleDays() != null && !careReminderRepository.existsByBookingId(bk.getId())) {
                    CareReminder reminder = new CareReminder();
                    reminder.setUserId(principal.getId());
                    reminder.setBookingId(bk.getId());
                    reminder.setPetId(bk.getPetId());
                    reminder.setRecommendedServiceId(srv.getId());
                    reminder.setReminderType("VACCINATION".equals(srv.getCategory()) ? "Tiêm phòng định kỳ" : "Chăm sóc Spa định kỳ");
                    reminder.setDueDate(bk.getBookingDate().plusDays(srv.getReminderCycleDays()));
                    reminder.setStatus("PENDING");
                    careReminderRepository.save(reminder);
                }
            }
            notificationService.createNotification(
                principal.getId(),
                hasBooking ? "BOOKING" : "ORDER",
                "info",
                "Đã tiếp nhận đơn #" + orderCode + ("COD".equals(paymentMethod) ? " (COD)" : " (Trả tại quầy)"),
                hasBooking
                    ? "Lịch hẹn và mã QR check-in đã được giữ chỗ thành công. Vui lòng thanh toán khi đến chi nhánh."
                    : "Đơn hàng của bạn đang được xử lý và sẽ thu tiền khi giao hoặc nhận tại chi nhánh.",
                hasBooking ? "/tai-khoan/lich-hen" : "/tai-khoan/don-hang",
                orderCode,
                bookingsToSave.isEmpty() ? null : bookingsToSave.get(0).getId(),
                "order_cod_" + orderId
            );
            eventPublisher.publishEvent(new OrderConfirmedEvent(orderId));

            String returnBase = (appProperties.vnpay() != null && appProperties.vnpay().returnUrl() != null && !appProperties.vnpay().returnUrl().isBlank())
                ? appProperties.vnpay().returnUrl().split("\\?")[0].replaceAll("/+$", "")
                : appProperties.feBaseUrl().replaceAll("/+$", "") + "/payment/vnpay-return";
            String returnSig = HmacUtil.hmacSha256Hex(
                appProperties.security().invoiceHmacSecret(),
                paymentMethod + ":" + orderId + ":" + orderCode
            );
            String returnUrl = returnBase + "?vnp_ResponseCode=00&vnp_TxnRef="
                + orderCode + "&orderId=" + orderId + "&method=" + paymentMethod + "&sig=" + returnSig;
            return new CheckoutResponse(orderId.toString(), orderCode, order.getTotalAmount(), returnUrl, expiresAt);
        }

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
