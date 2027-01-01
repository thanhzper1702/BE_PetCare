package com.petcare.o2o.module.payment;

import com.petcare.o2o.common.exception.BadRequestException;
import com.petcare.o2o.common.exception.ForbiddenException;
import com.petcare.o2o.common.exception.ResourceNotFoundException;
import com.petcare.o2o.common.security.UserPrincipal;
import com.petcare.o2o.common.util.HmacUtil;
import com.petcare.o2o.common.util.IpUtils;
import com.petcare.o2o.config.AppProperties;
import com.petcare.o2o.module.auth.SecurityAuditService;
import com.petcare.o2o.module.order.Order;
import com.petcare.o2o.module.order.OrderDtos.OrderRecordDto;
import com.petcare.o2o.module.order.OrderLifecycleService;
import com.petcare.o2o.module.order.OrderMapperService;
import com.petcare.o2o.module.order.OrderRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/payments/vnpay")
@Tag(name = "VNPay Payment", description = "VNPay Sandbox IPN webhook and return verification")
public class VnpayController {

    private final VnpayService vnpayService;
    private final PaymentTransactionRepository paymentTransactionRepository;
    private final OrderRepository orderRepository;
    private final OrderLifecycleService orderLifecycleService;
    private final OrderMapperService orderMapperService;
    private final SecurityAuditService securityAuditService;
    private final AppProperties appProperties;

    public VnpayController(
        VnpayService vnpayService,
        PaymentTransactionRepository paymentTransactionRepository,
        OrderRepository orderRepository,
        OrderLifecycleService orderLifecycleService,
        OrderMapperService orderMapperService,
        SecurityAuditService securityAuditService,
        AppProperties appProperties
    ) {
        this.vnpayService = vnpayService;
        this.paymentTransactionRepository = paymentTransactionRepository;
        this.orderRepository = orderRepository;
        this.orderLifecycleService = orderLifecycleService;
        this.orderMapperService = orderMapperService;
        this.securityAuditService = securityAuditService;
        this.appProperties = appProperties;
    }

    @GetMapping("/ipn")
    @Operation(summary = "VNPay IPN callback endpoint (HMAC-SHA512 verified, idempotent)")
    public Map<String, String> handleIpn(
        @RequestParam Map<String, String> params,
        HttpServletRequest request
    ) {
        String ip = IpUtils.extractClientIp(request);
        String ua = IpUtils.extractUserAgent(request);
        String rawQuery = request.getQueryString() != null
            ? request.getQueryString()
            : vnpayService.buildCanonicalCallbackData(params);

        if (!vnpayService.verifyCallbackSignature(params)) {
            securityAuditService.record(
                null,
                "VNPAY_IPN_CHECKSUM",
                ip,
                ua,
                "FAILED",
                true,
                "Invalid VNPay IPN HMAC checksum for txnRef=" + params.get("vnp_TxnRef")
            );
            return ipnResponse("97", "Invalid Checksum");
        }

        if (!isValidTmnCode(params)) {
            securityAuditService.record(
                null,
                "VNPAY_IPN_TMNCODE",
                ip,
                ua,
                "FAILED",
                true,
                "Invalid VNPay IPN vnp_TmnCode=" + params.get("vnp_TmnCode")
            );
            return ipnResponse("97", "Invalid TmnCode");
        }

        String txnRef = params.get("vnp_TxnRef");
        if (txnRef == null || txnRef.isBlank()) {
            return ipnResponse("01", "Order not Found");
        }

        PaymentTransaction txn = paymentTransactionRepository.findByTxnRef(txnRef).orElse(null);
        if (txn == null) {
            return ipnResponse("01", "Order not Found");
        }

        long expectedAmount = txn.getAmount().multiply(BigDecimal.valueOf(100)).longValue();
        Long receivedAmount = parseLongOrNull(params.get("vnp_Amount"));
        if (receivedAmount == null || receivedAmount.longValue() != expectedAmount) {
            return ipnResponse("04", "Invalid Amount");
        }

        Order order = orderRepository.findById(txn.getOrderId()).orElse(null);
        if (order == null) {
            return ipnResponse("01", "Order not Found");
        }

        String vnpResponseCode = params.getOrDefault("vnp_ResponseCode", "");
        String vnpTxnStatus = params.get("vnp_TransactionStatus");
        String vnpTxnNo = params.get("vnp_TransactionNo");

        if (!"PENDING_PAYMENT".equals(order.getStatus())) {
            if ("CANCELLED".equals(order.getStatus()) && isSuccessCode(vnpResponseCode, vnpTxnStatus)) {
                recordLatePaymentRefundPending(order, txn, vnpTxnNo, vnpResponseCode, rawQuery, ip, ua, "IPN");
            }
            return ipnResponse("02", "Order already confirmed");
        }

        if (isSuccessCode(vnpResponseCode, vnpTxnStatus)) {
            boolean confirmed = orderLifecycleService.confirmOrderPaid(
                order.getId(),
                txnRef,
                vnpTxnNo,
                vnpResponseCode,
                rawQuery
            );
            if (!confirmed) {
                return ipnResponse("02", "Order already confirmed");
            }
        } else {
            orderLifecycleService.failOrderAndReleaseResources(
                order.getId(),
                txnRef,
                vnpResponseCode,
                rawQuery
            );
        }

        return ipnResponse("00", "Confirm Success");
    }

    @GetMapping("/return")
    @Operation(summary = "VNPay Return verification endpoint for frontend callback page")
    public ResponseEntity<VnpayReturnResponse> handleReturn(
        @RequestParam Map<String, String> params,
        @AuthenticationPrincipal UserPrincipal principal,
        HttpServletRequest request
    ) {
        String method = params.get("method");
        if ("PAY_AT_STORE".equals(method) || "COD".equals(method)) {
            String txnRef = params.get("vnp_TxnRef");
            if (txnRef == null || txnRef.isBlank()) {
                throw new BadRequestException("Thiếu mã đơn hàng vnp_TxnRef");
            }
            Order order = orderRepository.findByOrderCode(txnRef.trim()).orElse(null);
            if (order == null || (!method.equals(order.getPaymentMethod()) && !method.equals(order.effectivePaymentMethod()))) {
                throw new ForbiddenException("Không có quyền xem thông tin đơn hàng này hoặc chữ ký xác nhận không hợp lệ.");
            }
            String providedSig = params.get("sig");
            String expectedSig = HmacUtil.hmacSha256Hex(
                appProperties.security().invoiceHmacSecret(),
                method + ":" + order.getId() + ":" + order.getOrderCode()
            );
            boolean validSig = providedSig != null && !providedSig.isBlank()
                && HmacUtil.constantTimeEquals(expectedSig, providedSig.trim());
            boolean ownerOrAdmin = principal != null
                && (order.getUserId().equals(principal.getId()) || "ADMIN".equalsIgnoreCase(principal.getRole()));
            if (!validSig && !ownerOrAdmin) {
                securityAuditService.record(
                    principal != null ? principal.getId() : null,
                    "ACCESS_DENIED",
                    IpUtils.extractClientIp(request),
                    IpUtils.extractUserAgent(request),
                    "DENIED",
                    true,
                    "Unauthorized cash order return access attempt for order " + txnRef
                );
                throw new ForbiddenException("Không có quyền xem thông tin đơn hàng này hoặc chữ ký xác nhận không hợp lệ.");
            }
            OrderRecordDto orderDto = orderMapperService.toOrderRecordDto(order);
            boolean activeOrder = !"CANCELLED".equals(order.getStatus()) && !"FAILED".equals(order.getStatus());
            return ResponseEntity.ok(new VnpayReturnResponse(
                activeOrder,
                order.getOrderCode(),
                order.getStatus(),
                "00",
                false,
                activeOrder
                    ? "Đã tiếp nhận đơn #" + order.getOrderCode() + "! Bạn sẽ thanh toán khi đến chi nhánh hoặc nhận hàng."
                    : "Đơn hàng #" + order.getOrderCode() + " đã bị hủy.",
                orderDto
            ));
        }

        String ip = IpUtils.extractClientIp(request);
        String ua = IpUtils.extractUserAgent(request);
        String rawQuery = request.getQueryString() != null
            ? request.getQueryString()
            : vnpayService.buildCanonicalCallbackData(params);

        if (!vnpayService.verifyCallbackSignature(params)) {
            securityAuditService.record(
                null,
                "VNPAY_RETURN_CHECKSUM",
                ip,
                ua,
                "FAILED",
                true,
                "Invalid VNPay return signature for txnRef=" + params.get("vnp_TxnRef")
            );
            throw new BadRequestException("Chữ ký phản hồi VNPay không hợp lệ (Invalid Checksum)");
        }

        if (!isValidTmnCode(params)) {
            securityAuditService.record(
                null,
                "VNPAY_RETURN_TMNCODE",
                ip,
                ua,
                "FAILED",
                true,
                "Invalid VNPay return vnp_TmnCode=" + params.get("vnp_TmnCode")
            );
            throw new BadRequestException("Mã định danh đơn vị chấp nhận thanh toán (vnp_TmnCode) không hợp lệ.");
        }

        String txnRef = params.get("vnp_TxnRef");
        if (txnRef == null || txnRef.isBlank()) {
            throw new BadRequestException("Thiếu mã giao dịch vnp_TxnRef");
        }

        PaymentTransaction txn = paymentTransactionRepository.findByTxnRef(txnRef)
            .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy giao dịch thanh toán"));

        long expectedAmount = txn.getAmount().multiply(BigDecimal.valueOf(100)).longValue();
        Long receivedAmount = parseLongOrNull(params.get("vnp_Amount"));
        if (receivedAmount == null || receivedAmount.longValue() != expectedAmount) {
            throw new BadRequestException("Số tiền thanh toán VNPay không khớp với đơn hàng");
        }

        Order order = orderRepository.findById(txn.getOrderId())
            .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đơn hàng"));

        String vnpResponseCode = params.getOrDefault("vnp_ResponseCode", "");
        String vnpTxnStatus = params.get("vnp_TransactionStatus");
        String vnpTxnNo = params.get("vnp_TransactionNo");

        if ("PENDING_PAYMENT".equals(order.getStatus())) {
            if (isSuccessCode(vnpResponseCode, vnpTxnStatus)) {
                orderLifecycleService.confirmOrderPaid(
                    order.getId(),
                    txnRef,
                    vnpTxnNo,
                    vnpResponseCode,
                    rawQuery
                );
            } else {
                orderLifecycleService.failOrderAndReleaseResources(
                    order.getId(),
                    txnRef,
                    vnpResponseCode,
                    rawQuery
                );
            }
            order = orderRepository.findById(order.getId()).orElse(order);
        }

        OrderRecordDto orderDto = orderMapperService.toOrderRecordDto(order);

        if (order.recognizesRevenue() && "VNPAY".equals(order.getPaymentMethod())) {
            return ResponseEntity.ok(new VnpayReturnResponse(
                true,
                order.getOrderCode(),
                order.getStatus(),
                vnpResponseCode,
                false,
                "Thanh toán VNPay thành công. Bạn có thể xem đơn và mã QR lịch hẹn trong tài khoản.",
                orderDto
            ));
        }

        if ("CANCELLED".equals(order.getStatus()) && isSuccessCode(vnpResponseCode, vnpTxnStatus)) {
            recordLatePaymentRefundPending(order, txn, vnpTxnNo, vnpResponseCode, rawQuery, ip, ua, "RETURN");
            Order refreshed = orderRepository.findById(order.getId()).orElse(order);
            return ResponseEntity.status(HttpStatus.CONFLICT).body(new VnpayReturnResponse(
                false,
                refreshed.getOrderCode(),
                refreshed.getStatus(),
                vnpResponseCode,
                true,
                "Đơn hàng đã hết hạn giữ chỗ 5 phút và tự động hủy trước khi thanh toán hoàn tất. Yêu cầu hoàn tiền đã được ghi nhận.",
                orderMapperService.toOrderRecordDto(refreshed)
            ));
        }

        return ResponseEntity.ok(new VnpayReturnResponse(
            false,
            order.getOrderCode(),
            order.getStatus(),
            vnpResponseCode,
            false,
            "Giao dịch thanh toán không thành công hoặc đã bị hủy",
            orderDto
        ));
    }

    private boolean isValidTmnCode(Map<String, String> params) {
        String configured = appProperties.vnpay() != null ? appProperties.vnpay().tmnCode() : null;
        if (configured == null || configured.isBlank()) {
            return true;
        }
        String received = params.get("vnp_TmnCode");
        return received != null && configured.trim().equals(received.trim());
    }

    private void recordLatePaymentRefundPending(
        Order order,
        PaymentTransaction txn,
        String vnpTxnNo,
        String vnpResponseCode,
        String rawQuery,
        String ip,
        String ua,
        String source
    ) {
        if (vnpTxnNo != null && !vnpTxnNo.isBlank()) {
            txn.setVnpTransactionNo(vnpTxnNo);
        }
        txn.setVnpResponseCode(vnpResponseCode);
        txn.setRawCallbackQuery(rawQuery);
        txn.setChecksumVerified(true);
        paymentTransactionRepository.save(txn);

        if (order.getRefundStatus() == null || order.getRefundStatus().isBlank()) {
            order.setRefundStatus("PENDING");
            orderRepository.save(order);
        }

        securityAuditService.record(
            order.getUserId(),
            "VNPAY_LATE_CONFLICT",
            ip,
            ua,
            "CONFLICT",
            true,
            "Late VNPay " + source + " after 5m expiry for order " + order.getOrderCode()
                + " (vnp_TransactionNo=" + vnpTxnNo + ", refundStatus=PENDING)"
        );
    }

    private boolean isSuccessCode(String vnpResponseCode, String vnpTxnStatus) {
        return "00".equals(vnpResponseCode) && (vnpTxnStatus == null || vnpTxnStatus.isBlank() || "00".equals(vnpTxnStatus));
    }

    private Long parseLongOrNull(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return Long.parseLong(raw.trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private Map<String, String> ipnResponse(String code, String message) {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("RspCode", code);
        body.put("Message", message);
        return body;
    }

    public record VnpayReturnResponse(
        boolean success,
        String orderCode,
        String orderStatus,
        String vnpResponseCode,
        boolean lateConflict,
        String message,
        OrderRecordDto order
    ) {}
}
