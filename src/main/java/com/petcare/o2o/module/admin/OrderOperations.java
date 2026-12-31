package com.petcare.o2o.module.admin;

import com.petcare.o2o.common.exception.BadRequestException;
import com.petcare.o2o.common.exception.ConflictException;
import com.petcare.o2o.common.exception.ForbiddenException;
import com.petcare.o2o.common.exception.ResourceNotFoundException;
import com.petcare.o2o.common.security.UserPrincipal;
import com.petcare.o2o.common.util.HmacUtil;
import com.petcare.o2o.config.AppProperties;
import com.petcare.o2o.module.admin.AdminDtos.AdminOrderRecordDto;
import com.petcare.o2o.module.auth.SecurityAuditService;
import com.petcare.o2o.module.booking.Booking;
import com.petcare.o2o.module.booking.BookingChanges;
import com.petcare.o2o.module.order.OrderHistory;
import com.petcare.o2o.module.booking.BookingRepository;
import com.petcare.o2o.module.notification.NotificationService;
import com.petcare.o2o.module.order.Order;
import com.petcare.o2o.module.order.OrderItemRepository;
import com.petcare.o2o.module.order.OrderLifecycleService;
import com.petcare.o2o.module.order.OrderPaidEvent;
import com.petcare.o2o.module.order.OrderRepository;
import com.petcare.o2o.module.payment.PaymentTransaction;
import com.petcare.o2o.module.payment.PaymentTransactionRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OrderOperations {
    private final OrderHistory history;
    private final BookingChanges changes;
    private final OrderRepository orders;
    private final BookingRepository bookings;
    private final OrderItemRepository items;
    private final PaymentTransactionRepository payments;
    private final OrderLifecycleService lifecycle;
    private final AdminManagementService admin;
    private final ApplicationEventPublisher events;
    private final AppProperties config;
    private final NotificationService notifications;
    private final SecurityAuditService audit;

    public OrderOperations(OrderRepository orders, BookingRepository bookings, OrderItemRepository items,
            PaymentTransactionRepository payments, OrderLifecycleService lifecycle, AdminManagementService admin,
            ApplicationEventPublisher events, AppProperties config, NotificationService notifications,
            SecurityAuditService audit, OrderHistory history, BookingChanges changes) {
        this.changes = changes;
        this.history = history;
        this.orders = orders;
        this.bookings = bookings;
        this.items = items;
        this.payments = payments;
        this.lifecycle = lifecycle;
        this.admin = admin;
        this.events = events;
        this.config = config;
        this.notifications = notifications;
        this.audit = audit;
    }

    private static void require(boolean allowed, String message) {
        if (!allowed) throw new ConflictException(message);
    }

    private static boolean atBranch(Order order, List<Booking> visits, UUID branch) {
        if (branch == null || visits.stream().anyMatch(b -> !branch.equals(b.getBranchId()))) return false;
        return order.getPickupBranchId() != null ? branch.equals(order.getPickupBranchId()) : !visits.isEmpty();
    }

    public static boolean atBranch(AdminOrderRecordDto order, UUID branch) {
        return branch != null && branch.toString().equals(order.branchId())
            && order.bookings().stream().allMatch(b -> branch.toString().equals(b.branchId()));
    }

    @Transactional(readOnly = true)
    public List<OrderHistory.Entry> history(UUID orderId, UserPrincipal actor) {
        Order order = orders.findById(orderId).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đơn."));
        if (!"ADMIN".equals(actor.getRole()) && !atBranch(order, bookings.findByOrderId(orderId), actor.getBranchId())) {
            throw new ForbiddenException("Đơn thuộc chi nhánh khác.");
        }
        return history.list(orderId);
    }

    public record Command(String action, UUID bookingId, UUID slotId, String reason) {}

    @Transactional
    public AdminOrderRecordDto change(UUID orderId, Command command, UserPrincipal actor) {
        UUID bookingId = command.bookingId();
        String raw = command.action();
        String reason = command.reason() == null ? "" : command.reason().trim();
        if (reason.length() > 200) throw new BadRequestException("Nội dung tối đa 200 ký tự.");
        if (raw == null || raw.isBlank()) throw new BadRequestException("Thiếu thao tác.");
        String action = raw.trim().toUpperCase(Locale.ROOT);
        if (orderId == null) orderId = bookings.orderIdForBooking(bookingId)
            .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy lịch hẹn."));
        Order order = orders.lockById(orderId)
            .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đơn hàng."));
        List<Booking> visits = bookings.findByOrderId(orderId);
        boolean hasProducts = !items.findByOrderId(orderId).isEmpty();
        boolean shipping = hasProducts && "HOME_DELIVERY".equals(order.getDeliveryMethod());
        if (!"ADMIN".equals(actor.getRole())) {
            if (!"STAFF".equals(actor.getRole()) || !atBranch(order, visits, actor.getBranchId())
                    || (bookingId == null && (shipping || !Set.of("PAID", "PROCESSING", "READY", "DELIVERED").contains(action)))) {
                throw new ForbiddenException("Bạn chỉ được xử lý tại quầy của chi nhánh mình.");
            }
        }
        String message;
        if (bookingId == null && "REFUNDED".equals(action)) {
            message = confirmRefund(order, reason);
        } else if (bookingId == null && Set.of("CANCELLED", "CANCEL_REFUND", "RETURN_RECEIVED").contains(action)) {
            message = cancel(order, visits, hasProducts, action, reason);
        } else {
            require(isOpen(order) && (order.recognizesRevenue() || !"VNPAY".equals(order.getPaymentMethod())),
                "Đơn chưa đủ điều kiện xử lý hoặc đã đóng.");
            message = advance(order, visits, hasProducts, shipping, command, action, reason);
            if (finished(order, visits, hasProducts)) {
                order.setStatus("COMPLETED");
                if (!"COMPLETED".equals(action) || bookingId != null) message += ". Đơn đã hoàn tất";
            } else {
                order.setStatus("PROCESSING");
            }
        }
        String detail = reason.isBlank() ? message : message + " · " + reason;
        history.add(orderId, actor, detail);
        audit.recordInCurrentTx(actor.getId(), switch (action) {
            case "PAID" -> "STORE_PAYMENT";
            case "DELIVER_AND_COLLECT" -> "COD_PAYMENT";
            default -> bookingId == null ? "ORDER_STATUS" : "BOOKING_STATUS";
        }, "system", "order-console", "SUCCESS", false, order.getOrderCode() + " " + detail);
        notifications.createNotification(order.getUserId(), bookingId == null ? "ORDER" : "BOOKING",
            "info", message, "Đơn #" + order.getOrderCode() + " · " + message,
            bookingId == null ? "/tai-khoan/don-hang" : "/tai-khoan/lich-hen",
            order.getOrderCode(), bookingId, null);
        return admin.orderDetail(order);
    }

    private boolean isOpen(Order order) {
        return Set.of("PROCESSING", "PAID").contains(order.getStatus());
    }

    private String advance(Order order, List<Booking> visits, boolean hasProducts, boolean shipping,
            Command command, String action, String reason) {
        if (command.bookingId() != null) {
            Booking visit = visits.stream().filter(b -> command.bookingId().equals(b.getId())).findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Lịch hẹn không thuộc đơn này."));
            return switch (action) {
                case "RESCHEDULE" -> changes.reschedule(order, visit, command.slotId());
                case "NO_SHOW" -> changes.markAbsent(visit);
                default -> changeVisit(order, visit, action);
            };
        }
        if ("PAID".equals(action)) {
            require("PAY_AT_STORE".equals(order.effectivePaymentMethod()), "Đơn này không thu tại quầy.");
            boolean arrived = visits.stream().anyMatch(b ->
                Set.of("CHECKED_IN", "IN_SERVICE", "READY_FOR_PICKUP", "COMPLETED").contains(b.getStatus()));
            require(arrived || (hasProducts && "READY".equals(order.getFulfillmentStatus())),
                "Chỉ thu tại quầy khi đã tiếp nhận thú cưng hoặc hàng đã sẵn sàng.");
            collect(order);
            return "Đã thu đủ tiền tại quầy";
        }
        if ("COMPLETED".equals(action)) {
            require(finished(order, visits, hasProducts), "Cần thanh toán và bàn giao đầy đủ trước khi đóng đơn.");
            return "Đã hoàn tất đơn";
        }
        require(hasProducts, "Đơn chỉ có dịch vụ.");
        if ("DELIVERY_FAILED".equals(action) && reason.isBlank()) {
            throw new BadRequestException("Cần ghi lý do giao thất bại.");
        }
        return changeProducts(order, action, shipping);
    }

    private PaymentTransaction verifiedReceipt(Order order) {
        return payments.findTopByOrderIdOrderByCreatedAtDesc(order.getId())
            .filter(txn -> "SUCCESS".equals(txn.getStatus()) && order.getTotalAmount().compareTo(txn.getAmount()) == 0)
            .orElseThrow(() -> new ConflictException("Thiếu giao dịch thành công khớp số tiền. Vui lòng đối soát trước."));
    }

    private String confirmRefund(Order order, String reference) {
        require("CANCELLED".equals(order.getStatus()) && "PENDING".equals(order.getRefundStatus()),
            "Đơn không chờ hoàn tiền.");
        if (reference.isBlank()) throw new BadRequestException("Vui lòng nhập mã giao dịch hoặc số phiếu hoàn.");
        verifiedReceipt(order).setStatus("REFUNDED");
        order.setRefundStatus("REFUNDED");
        return "Đã xác nhận hoàn đủ tiền";
    }

    private String cancel(Order order, List<Booking> visits, boolean hasProducts, String action, String reason) {
        boolean returned = "RETURN_RECEIVED".equals(action);
        boolean paid = order.recognizesRevenue();
        if (returned) {
            require(hasProducts && Set.of("DELIVERY_FAILED", "DELIVERED").contains(order.getFulfillmentStatus())
                && (isOpen(order) || "COMPLETED".equals(order.getStatus())), "Đơn không đủ điều kiện hoàn hàng.");
        } else {
            require((isOpen(order) || "PENDING_PAYMENT".equals(order.getStatus())) && order.canCancelBeforeDispatch()
                && paid == "CANCEL_REFUND".equals(action), "Cần kiểm tra giao hàng và đối soát khoản đã thu.");
        }
        require(cancellable(visits), "Đơn có dịch vụ đã tiếp nhận, không thể hủy toàn bộ.");
        if (reason.isBlank()) throw new BadRequestException("Cần nhập lý do hủy hoặc hoàn hàng.");
        if (paid) {
            verifiedReceipt(order);
            order.setRefundStatus("PENDING");
        }
        order.setCancelReason(reason);
        order.setStatus("CANCELLED");
        lifecycle.releaseResourcesOnAdminCancel(order.getId());
        String message = returned ? "Đã nhận lại hàng và hủy đơn" : "Đã hủy đơn";
        return paid ? message + " · Chờ hoàn tiền" : message;
    }

    private boolean cancellable(List<Booking> visits) {
        return visits.stream().allMatch(b -> Set.of("PENDING_PAYMENT", "CONFIRMED", "NO_SHOW", "CANCELLED").contains(b.getStatus()));
    }

    private boolean finished(Order order, List<Booking> visits, boolean hasProducts) {
        return order.recognizesRevenue() && (!hasProducts || order.productReceived())
            && (hasProducts || visits.stream().anyMatch(b -> "COMPLETED".equals(b.getStatus())))
            && visits.stream().allMatch(b -> Set.of("COMPLETED", "CANCELLED").contains(b.getStatus()));
    }

    private String changeVisit(Order order, Booking visit, String action) {
        String expected = switch (visit.getStatus()) {
            case "CHECKED_IN" -> "IN_SERVICE";
            case "IN_SERVICE" -> "READY_FOR_PICKUP";
            case "READY_FOR_PICKUP" -> "COMPLETED";
            default -> "";
        };
        require(expected.equals(action), "Vui lòng kiểm tra trạng thái lịch và check-in QR trước khi phục vụ.");
        if ("COMPLETED".equals(action)) require(order.recognizesRevenue(), "Cần thu đủ tiền trước khi bàn giao.");
        visit.setStatus(action);
        return "Bé " + visit.getPetNameSnapshot() + switch (action) {
            case "IN_SERVICE" -> " đang được phục vụ";
            case "READY_FOR_PICKUP" -> " đã làm xong dịch vụ. Mời bạn đến đón bé";
            default -> " đã được bàn giao";
        };
    }

    private String changeProducts(Order order, String action, boolean shipping) {
        String state = order.getFulfillmentStatus();
        switch (action) {
            case "PROCESSING" -> {
                require("PENDING".equals(state), "Đơn đã được xác nhận.");
                order.setFulfillmentStatus("PREPARING");
                return "Đang chuẩn bị hàng";
            }
            case "SHIPPING", "READY" -> {
                require((shipping ? "SHIPPING" : "READY").equals(action) && "PREPARING".equals(state),
                    "Hãy xác nhận đơn và kiểm tra hình thức nhận hàng.");
                order.setFulfillmentStatus(action);
                return shipping ? "Đơn đang được giao" : "Hàng đã sẵn sàng, mời bạn đến nhận tại chi nhánh";
            }
            case "DELIVERY_FAILED" -> {
                require(shipping && "SHIPPING".equals(state), "Đơn chưa được giao đi.");
                order.setFulfillmentStatus(action);
                return "Giao hàng thất bại";
            }
            case "RETRY" -> {
                require(shipping && "DELIVERY_FAILED".equals(state), "Đơn chưa ghi nhận giao thất bại.");
                order.setFulfillmentStatus("SHIPPING");
                return "Đang giao lại";
            }
            case "DELIVER_AND_COLLECT", "DELIVERED" -> {
                require((shipping ? "SHIPPING" : "READY").equals(state), "Hàng chưa sẵn sàng bàn giao.");
                if ("DELIVER_AND_COLLECT".equals(action)) {
                    require(shipping && "COD".equals(order.effectivePaymentMethod()), "Chỉ thu COD khi giao tận nơi.");
                    collect(order);
                }
                require(order.recognizesRevenue(), "Cần xác nhận đã thu đủ tiền trước khi giao.");
                order.setFulfillmentStatus("DELIVERED");
                if ("DELIVER_AND_COLLECT".equals(action)) return "Đã giao hàng và thu đủ tiền COD";
                return shipping ? "Đã giao hàng" : "Đã nhận hàng tại chi nhánh";
            }
            default -> throw new BadRequestException("Thao tác không hợp lệ.");
        }
    }

    private void collect(Order order) {
        require(!order.recognizesRevenue(), "Đơn đã thu tiền.");
        PaymentTransaction payment = payments.findTopByOrderIdOrderByCreatedAtDesc(order.getId())
            .orElseThrow(() -> new ConflictException("Thiếu giao dịch cần đối soát."));
        require("PENDING".equals(payment.getStatus()) && payment.getAmount().compareTo(order.getTotalAmount()) == 0,
            "Trạng thái hoặc số tiền giao dịch không khớp.");
        payment.setStatus("SUCCESS");
        payment.setPaidAt(LocalDateTime.now());
        payment.setChecksumVerified(false);
        order.recordCashPayment();
        order.setInvoiceSignature(HmacUtil.hmacSha256Hex(config.security().invoiceHmacSecret(),
            order.getId() + "|" + order.getOrderCode() + "|" + order.getTotalAmount() + "|" + payment.getPaidAt()));
        events.publishEvent(new OrderPaidEvent(order));
    }
}
