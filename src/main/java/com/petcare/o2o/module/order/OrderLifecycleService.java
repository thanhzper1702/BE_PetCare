package com.petcare.o2o.module.order;

import com.petcare.o2o.common.exception.ConflictException;
import com.petcare.o2o.common.exception.ForbiddenException;
import com.petcare.o2o.common.exception.ResourceNotFoundException;
import com.petcare.o2o.common.security.UserPrincipal;
import com.petcare.o2o.common.util.HmacUtil;
import com.petcare.o2o.config.AppProperties;
import com.petcare.o2o.module.booking.Booking;
import com.petcare.o2o.module.booking.BookingRepository;
import com.petcare.o2o.module.branch.BranchTimeSlotRepository;
import com.petcare.o2o.module.catalog.PetService;
import com.petcare.o2o.module.catalog.PetServiceRepository;
import com.petcare.o2o.module.catalog.ProductRepository;
import com.petcare.o2o.module.notification.NotificationService;
import com.petcare.o2o.module.notification.OrderConfirmedEvent;
import com.petcare.o2o.module.order.OrderDtos.OrderRecordDto;
import com.petcare.o2o.module.payment.PaymentTransaction;
import com.petcare.o2o.module.payment.PaymentTransactionRepository;
import com.petcare.o2o.module.pet.CareReminder;
import com.petcare.o2o.module.pet.CareReminderRepository;
import com.petcare.o2o.module.catalog.FlashSaleService;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OrderLifecycleService {

    private final OrderHistory history;
    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final BookingRepository bookingRepository;
    private final BranchTimeSlotRepository slotRepository;
    private final ProductRepository productRepository;
    private final VoucherRepository voucherRepository;
    private final PaymentTransactionRepository paymentTransactionRepository;
    private final PetServiceRepository petServiceRepository;
    private final CareReminderRepository careReminderRepository;
    private final AppProperties appProperties;
    private final ApplicationEventPublisher eventPublisher;
    private final NotificationService notificationService;
    private final OrderMapperService orderMapperService;

    private final FlashSaleService sales;

    public OrderLifecycleService(
        FlashSaleService sales,
        OrderHistory history,
        OrderRepository orderRepository,
        OrderItemRepository orderItemRepository,
        BookingRepository bookingRepository,
        BranchTimeSlotRepository slotRepository,
        ProductRepository productRepository,
        VoucherRepository voucherRepository,
        PaymentTransactionRepository paymentTransactionRepository,
        PetServiceRepository petServiceRepository,
        CareReminderRepository careReminderRepository,
        AppProperties appProperties,
        ApplicationEventPublisher eventPublisher,
        NotificationService notificationService,
        OrderMapperService orderMapperService
    ) {
        this.sales = sales;
        this.history = history;
        this.orderRepository = orderRepository;
        this.orderItemRepository = orderItemRepository;
        this.bookingRepository = bookingRepository;
        this.slotRepository = slotRepository;
        this.productRepository = productRepository;
        this.voucherRepository = voucherRepository;
        this.paymentTransactionRepository = paymentTransactionRepository;
        this.petServiceRepository = petServiceRepository;
        this.careReminderRepository = careReminderRepository;
        this.appProperties = appProperties;
        this.eventPublisher = eventPublisher;
        this.notificationService = notificationService;
        this.orderMapperService = orderMapperService;
    }

    @Transactional
    public boolean confirmOrderPaid(
        UUID orderId,
        String txnRef,
        String vnpTxnNo,
        String vnpResponseCode,
        String rawQuery
    ) {
        Order order = orderRepository.findById(orderId).orElse(null);
        if (order == null || !"VNPAY".equals(order.getPaymentMethod())) return false;
        PaymentTransaction txn = paymentTransactionRepository.findByTxnRef(txnRef).orElse(null);
        if (txn == null || !orderId.equals(txn.getOrderId()) || !"PENDING".equals(txn.getStatus())
                || order.getTotalAmount().compareTo(txn.getAmount()) != 0) return false;

        String invoiceSig = HmacUtil.hmacSha256Hex(
            appProperties.security().invoiceHmacSecret(),
            order.getId() + "|" + order.getOrderCode() + "|" + order.getTotalAmount() + "|" + LocalDateTime.now()
        );

        int updated = orderRepository.markOrderPaidIfPending(orderId, invoiceSig);
        if (updated == 0) {
            return false;
        }

        txn.setStatus("SUCCESS");
        txn.setVnpTransactionNo(vnpTxnNo);
        txn.setVnpResponseCode(vnpResponseCode);
        txn.setChecksumVerified(true);
        txn.setRawCallbackQuery(truncate(rawQuery, 2000));
        txn.setPaidAt(LocalDateTime.now());
        paymentTransactionRepository.save(txn);

        List<Booking> bookings = bookingRepository.findByOrderId(orderId);
        for (Booking bk : bookings) {
            bk.setStatus("CONFIRMED");
            bookingRepository.save(bk);

            PetService srv = petServiceRepository.findById(bk.getServiceId()).orElse(null);
            if (srv != null && srv.getReminderCycleDays() != null && !careReminderRepository.existsByBookingId(bk.getId())) {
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

        notificationService.createNotification(
            order.getUserId(),
            bookings.isEmpty() ? "ORDER" : "BOOKING",
            "success",
            "Thanh toán thành công đơn #" + order.getOrderCode(),
            bookings.isEmpty()
                ? "PetCare đã nhận thanh toán qua VNPay. Đơn đang chờ xác nhận."
                : "Lịch hẹn Spa/Thú y và vé QR check-in cho đơn #" + order.getOrderCode() + " đã sẵn sàng.",
            bookings.isEmpty() ? "/tai-khoan/don-hang" : "/tai-khoan/lich-hen",
            order.getOrderCode(),
            bookings.isEmpty() ? null : bookings.get(0).getId(),
            "order_paid_" + order.getId()
        );

        history.add(orderId, null, "VNPay xác nhận thanh toán");
        eventPublisher.publishEvent(new OrderPaidEvent(order));
        eventPublisher.publishEvent(new OrderConfirmedEvent(orderId));
        return true;
    }

    @Transactional
    public OrderRecordDto cancelOrderByCustomer(UUID orderId, UserPrincipal principal) {
        Order order = orderRepository.lockById(orderId)
            .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đơn hàng."));
        if (!order.getUserId().equals(principal.getId())) {
            throw new ForbiddenException("Bạn không có quyền hủy đơn hàng này.");
        }
        if (!order.canCancelBeforeDispatch()) throw new ConflictException("Đơn đã chuyển cho bên giao hàng.");
        if (order.recognizesRevenue()) {
            throw new ConflictException("Đơn đã thu tiền. Vui lòng liên hệ cửa hàng để xử lý hoàn tiền.");
        }
        if (!"PENDING_PAYMENT".equals(order.getStatus())
                && !("PROCESSING".equals(order.getStatus()) && !"VNPAY".equals(order.getPaymentMethod()))) {
            throw new ConflictException("Đơn hàng ở trạng thái " + order.getStatus() + " không thể tự hủy.");
        }

        List<Booking> bookings = bookingRepository.findByOrderId(orderId);
        boolean lockedBooking = bookings.stream()
            .anyMatch(bk -> "CHECKED_IN".equals(bk.getStatus())
                || "IN_SERVICE".equals(bk.getStatus())
                || "READY_FOR_PICKUP".equals(bk.getStatus())
                || "COMPLETED".equals(bk.getStatus()));
        if (lockedBooking) {
            throw new ConflictException("Lịch hẹn đã check-in hoặc đang thực hiện, không thể hủy.");
        }

        int updated = orderRepository.transitionOrderStatusIfIn(
            orderId,
            List.of("PENDING_PAYMENT", "PROCESSING"),
            "CANCELLED",
            "CUSTOMER_CANCELLED"
        );
        if (updated == 0) {
            throw new ConflictException("Đơn hàng vừa được cập nhật trạng thái khác, không thể hủy.");
        }

        history.add(orderId, principal, "Khách hủy đơn");
        Order refreshed = orderRepository.findById(orderId).orElse(order);
        releaseOrderResources(orderId, "CANCELLED", null, null);

        notificationService.createNotification(
            refreshed.getUserId(),
            "ORDER",
            "warning",
            "Đã hủy đơn #" + refreshed.getOrderCode(),
            "Đơn hàng đã được hủy theo yêu cầu và hoàn trả khung giờ / tồn kho.",
            "/tai-khoan/don-hang",
            refreshed.getOrderCode(),
            null,
            "order_cancel_" + refreshed.getId()
        );

        return orderMapperService.toOrderRecordDto(refreshed);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean expireOrderIfPending(UUID orderId) {
        int updated = orderRepository.markOrderCancelledIfPending(orderId, "EXPIRED_5M_UNPAID");
        if (updated == 0) {
            return false;
        }
        Order order = orderRepository.findById(orderId).orElse(null);
        history.add(orderId, null, "Hết thời gian chờ thanh toán");
        releaseOrderResources(orderId, "EXPIRED", null, null);
        if (order != null) {
            notificationService.createNotification(
                order.getUserId(),
                "ORDER",
                "warning",
                "Đơn #" + order.getOrderCode() + " đã tự hủy do quá hạn 5 phút",
                "Đơn chờ thanh toán VNPay quá 5 phút đã tự động hủy và nhả chỗ để khách hàng khác đặt lịch.",
                "/tai-khoan/don-hang",
                order.getOrderCode(),
                null,
                "order_expired_" + order.getId()
            );
        }
        return true;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean failOrderAndReleaseResources(UUID orderId, String txnRef, String vnpResponseCode, String rawQuery) {
        int updated = orderRepository.markOrderFailedIfPending(orderId, "VNPAY_FAILED_" + vnpResponseCode);
        if (updated == 0) {
            return false;
        }
        history.add(orderId, null, "Thanh toán thất bại");
        releaseOrderResources(orderId, "FAILED", vnpResponseCode, rawQuery);
        return true;
    }

    @Transactional
    public void releaseResourcesOnAdminCancel(UUID orderId) {
        releaseOrderResources(orderId, "CANCELLED", null, null);
    }

    private void releaseOrderResources(UUID orderId, String txnStatus, String vnpCode, String rawQuery) {
        Order order = orderRepository.findById(orderId).orElse(null);
        if (order == null) return;

        List<Booking> bookings = bookingRepository.findByOrderId(orderId);
        for (Booking bk : bookings) {
            if (!"CANCELLED".equals(bk.getStatus())) {
                if (!"NO_SHOW".equals(bk.getStatus())) slotRepository.releaseSlotAtomically(bk.getSlotId());
                bk.setStatus("CANCELLED");
                bookingRepository.save(bk);
            }
            careReminderRepository.deleteByBookingId(bk.getId());
        }

        List<OrderItem> items = orderItemRepository.findByOrderId(orderId);
        for (OrderItem item : items) {
            productRepository.restoreStockAtomically(item.getProductId(), item.getQuantity());
            sales.release(item.getFlashSaleId(), item.getQuantity());
        }

        if (order.getVoucherId() != null) {
            voucherRepository.decrementUsedCountAtomically(order.getVoucherId());
        }

        paymentTransactionRepository.findTopByOrderIdOrderByCreatedAtDesc(orderId).ifPresent(txn -> {
            if ("SUCCESS".equals(txn.getStatus())) {
                if ("PENDING".equals(order.getRefundStatus())) return;
                throw new ConflictException("Đơn đã thu tiền cần được đối soát trước khi hủy.");
            }
            txn.setStatus(txnStatus);
            if (vnpCode != null) {
                txn.setVnpResponseCode(vnpCode);
            }
            if (rawQuery != null) {
                txn.setRawCallbackQuery(truncate(rawQuery, 2000));
            }
            paymentTransactionRepository.save(txn);
        });
    }

    private String truncate(String val, int max) {
        if (val == null) return null;
        return val.length() <= max ? val : val.substring(0, max);
    }
}
