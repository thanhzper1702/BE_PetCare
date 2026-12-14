package com.petcare.o2o.module.order;

import com.petcare.o2o.common.util.HmacUtil;
import com.petcare.o2o.config.AppProperties;
import com.petcare.o2o.module.booking.Booking;
import com.petcare.o2o.module.booking.BookingRepository;
import com.petcare.o2o.module.branch.BranchTimeSlotRepository;
import com.petcare.o2o.module.catalog.PetService;
import com.petcare.o2o.module.catalog.PetServiceRepository;
import com.petcare.o2o.module.catalog.ProductRepository;
import com.petcare.o2o.module.notification.EmailService;
import com.petcare.o2o.module.payment.PaymentTransaction;
import com.petcare.o2o.module.payment.PaymentTransactionRepository;
import com.petcare.o2o.module.pet.CareReminder;
import com.petcare.o2o.module.pet.CareReminderRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OrderLifecycleService {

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
    private final EmailService emailService;

    public OrderLifecycleService(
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
        EmailService emailService
    ) {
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
        this.emailService = emailService;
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
        if (order == null) return false;

        String invoiceSig = HmacUtil.hmacSha256Hex(
            appProperties.security().invoiceHmacSecret(),
            order.getId() + "|" + order.getOrderCode() + "|" + order.getTotalAmount() + "|" + LocalDateTime.now()
        );

        int updated = orderRepository.markOrderPaidIfPending(orderId, invoiceSig);
        if (updated == 0) {
            return false;
        }

        PaymentTransaction txn = paymentTransactionRepository.findByTxnRef(txnRef).orElse(null);
        if (txn != null) {
            txn.setStatus("SUCCESS");
            txn.setVnpTransactionNo(vnpTxnNo);
            txn.setVnpResponseCode(vnpResponseCode);
            txn.setChecksumVerified(true);
            txn.setRawCallbackQuery(truncate(rawQuery, 2000));
            txn.setPaidAt(LocalDateTime.now());
            paymentTransactionRepository.save(txn);
        }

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

        emailService.sendOrderConfirmedEmail(orderId);
        return true;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean expireOrderIfPending(UUID orderId) {
        int updated = orderRepository.markOrderCancelledIfPending(orderId, "EXPIRED_5M_UNPAID");
        if (updated == 0) {
            return false;
        }
        releaseOrderResources(orderId, "EXPIRED", null, null);
        return true;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean failOrderAndReleaseResources(UUID orderId, String txnRef, String vnpResponseCode, String rawQuery) {
        int updated = orderRepository.markOrderFailedIfPending(orderId, "VNPAY_FAILED_" + vnpResponseCode);
        if (updated == 0) {
            return false;
        }
        releaseOrderResources(orderId, "FAILED", vnpResponseCode, rawQuery);
        return true;
    }

    private void releaseOrderResources(UUID orderId, String txnStatus, String vnpCode, String rawQuery) {
        Order order = orderRepository.findById(orderId).orElse(null);
        if (order == null) return;

        List<Booking> bookings = bookingRepository.findByOrderId(orderId);
        for (Booking bk : bookings) {
            bk.setStatus("CANCELLED");
            bookingRepository.save(bk);
            slotRepository.releaseSlotAtomically(bk.getSlotId());
        }

        List<OrderItem> items = orderItemRepository.findByOrderId(orderId);
        for (OrderItem item : items) {
            productRepository.restoreStockAtomically(item.getProductId(), item.getQuantity());
        }

        if (order.getVoucherId() != null) {
            voucherRepository.decrementUsedCountAtomically(order.getVoucherId());
        }

        paymentTransactionRepository.findTopByOrderIdOrderByCreatedAtDesc(orderId).ifPresent(txn -> {
            txn.setStatus(txnStatus);
            txn.setVnpResponseCode(vnpCode);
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
