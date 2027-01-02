package com.petcare.o2o.module.order;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;
import org.hibernate.annotations.Formula;

@Entity
@Table(name = "orders")
public class Order {

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "order_code", nullable = false, unique = true, length = 30)
    private String orderCode;

    @Column(name = "order_type", nullable = false, length = 30)
    private String orderType;

    @Column(name = "delivery_method", nullable = false, length = 30)
    private String deliveryMethod;

    @Column(name = "payment_method", nullable = false, length = 30)
    private String paymentMethod = "VNPAY";

    @Column(name = "pickup_branch_id")
    private UUID pickupBranchId;

    @Column(nullable = false, length = 30)
    private String status;

    @Column(name = "fulfillment_status", length = 30)
    private String fulfillmentStatus;

    @Column(name = "refund_status", length = 30)
    private String refundStatus;

    public String getFulfillmentStatus() {
        if ("CANCELLED".equals(status) || "FAILED".equals(status)) return "CANCELLED";
        if (fulfillmentStatus != null) return fulfillmentStatus;
        return "COMPLETED".equals(status) ? "DELIVERED" : "PENDING";
    }

    public void setFulfillmentStatus(String value) { fulfillmentStatus = value; }
    public String getRefundStatus() { return refundStatus; }
    public void setRefundStatus(String value) { refundStatus = value; }

    // Older checkouts used PAY_AT_STORE for both cash methods. Preserve the original signed return URL.
    public String effectivePaymentMethod() {
        if ("PAY_AT_STORE".equals(paymentMethod) && "HOME_DELIVERY".equals(deliveryMethod)
                && "PRODUCT_ONLY".equals(orderType)) return "COD";
        return paymentMethod;
    }

    public String paymentStatus() {
        if (refundStatus != null) return "REFUNDED".equals(refundStatus) ? "REFUNDED" : "REFUND_PENDING";
        if (recognizesRevenue()) return "PAID";
        if ("FAILED".equals(status)) return "FAILED";
        if ("CANCELLED".equals(status)) return "CANCELLED";
        return "UNPAID";
    }

    public boolean productReceived() {
        return "DELIVERED".equals(getFulfillmentStatus()) && recognizesRevenue();
    }

    public boolean canCancelBeforeDispatch() {
        return !java.util.Set.of("SHIPPING", "DELIVERY_FAILED", "DELIVERED").contains(getFulfillmentStatus());
    }

    // Load the payment flag for PAID too, so a PAID -> PROCESSING transition
    // returns the correct revenue flag before Hibernate reloads the entity.
    @Formula("""
        case when status in ('PAID', 'PROCESSING') then exists (
            select 1 from payment_transactions pt where pt.order_id = id and pt.status = 'SUCCESS'
        ) else false end
        """)
    private boolean successfulPayment;

    public void recordCashPayment() {
        successfulPayment = true;
        status = "PROCESSING";
    }

    public boolean recognizesRevenue() {
        return "PAID".equals(status) || "COMPLETED".equals(status)
            || ("PROCESSING".equals(status) && successfulPayment);
    }

    @Column(name = "customer_name", nullable = false, length = 150)
    private String customerName;

    @Column(name = "customer_email", nullable = false, length = 180)
    private String customerEmail;

    @Column(name = "customer_phone", nullable = false, length = 30)
    private String customerPhone;

    @Column(name = "shipping_address", length = 400)
    private String shippingAddress;

    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal subtotal;

    @Column(name = "cross_sell_discount", nullable = false, precision = 14, scale = 2)
    private BigDecimal crossSellDiscount = BigDecimal.ZERO;

    @Column(name = "voucher_discount", nullable = false, precision = 14, scale = 2)
    private BigDecimal voucherDiscount = BigDecimal.ZERO;

    @Column(name = "discount_amount", nullable = false, precision = 14, scale = 2)
    private BigDecimal discountAmount = BigDecimal.ZERO;

    @Column(name = "shipping_fee", nullable = false, precision = 14, scale = 2)
    private BigDecimal shippingFee = BigDecimal.ZERO;

    @Column(name = "total_amount", nullable = false, precision = 14, scale = 2)
    private BigDecimal totalAmount;

    @Column(name = "voucher_id")
    private UUID voucherId;

    @Column(name = "voucher_code", length = 40)
    private String voucherCode;

    @Column(name = "utm_source", nullable = false, length = 60)
    private String utmSource = "direct";

    @Column(name = "utm_medium", length = 60)
    private String utmMedium;

    @Column(name = "utm_campaign", length = 120)
    private String utmCampaign;

    @Column(name = "ref_code", length = 40)
    private String refCode;

    @Column(name = "referrer_user_id")
    private UUID referrerUserId;

    @Column(name = "session_id", length = 100)
    private String sessionId;

    @Column(name = "ga_client_id", length = 64)
    private String gaClientId;
    @Column(name = "ga_session_id", length = 18)
    private String gaSessionId;

    public void setAnalyticsIds(String client, String session) {
        gaClientId = client != null && client.matches("[0-9]{1,30}[.][0-9]{1,30}") ? client : null;
        gaSessionId = session != null && session.matches("[1-9][0-9]{0,17}") ? session : null;
    }
    public String getGaClientId() { return gaClientId; }
    public String getGaSessionId() { return gaSessionId; }

    @Column(name = "commission_amount", nullable = false, precision = 14, scale = 2)
    private BigDecimal commissionAmount = BigDecimal.ZERO;

    @Column(name = "invoice_signature", length = 128)
    private String invoiceSignature;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    @Column(name = "abandoned_email_sent_at")
    private LocalDateTime abandonedEmailSentAt;

    @Column(name = "abandoned_email_failures", nullable = false)
    private int abandonedEmailFailures;

    public void recordAbandonedEmailFailure() {
        abandonedEmailFailures++;
    }

    @Column(name = "cancel_reason", length = 250)
    private String cancelReason;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @PrePersist
    void prePersist() {
        if (id == null) id = UUID.randomUUID();
        if (createdAt == null) createdAt = LocalDateTime.now();
        if (utmSource == null || utmSource.isBlank()) utmSource = "direct";
        if (paymentMethod == null || paymentMethod.isBlank()) paymentMethod = "VNPAY";
        if (crossSellDiscount == null) crossSellDiscount = BigDecimal.ZERO;
        if (voucherDiscount == null) voucherDiscount = BigDecimal.ZERO;
        if (discountAmount == null) discountAmount = BigDecimal.ZERO;
        if (shippingFee == null) shippingFee = BigDecimal.ZERO;
        if (commissionAmount == null) commissionAmount = BigDecimal.ZERO;
    }

    public void recalculateTotals() {
        BigDecimal cs = crossSellDiscount != null ? crossSellDiscount : BigDecimal.ZERO;
        BigDecimal vd = voucherDiscount != null ? voucherDiscount : BigDecimal.ZERO;
        BigDecimal sf = shippingFee != null ? shippingFee : BigDecimal.ZERO;
        this.discountAmount = cs.add(vd);
        this.totalAmount = subtotal.subtract(discountAmount).add(sf).max(BigDecimal.ZERO);
    }

    public boolean isExpired() {
        return "PENDING_PAYMENT".equals(status) && expiresAt != null && !LocalDateTime.now().isBefore(expiresAt);
    }

    public void cancel(String reason) {
        this.status = "CANCELLED";
        this.cancelReason = reason;
    }

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public UUID getUserId() {
        return userId;
    }

    public void setUserId(UUID userId) {
        this.userId = userId;
    }

    public String getOrderCode() {
        return orderCode;
    }

    public void setOrderCode(String orderCode) {
        this.orderCode = orderCode;
    }

    public String getOrderType() {
        return orderType;
    }

    public void setOrderType(String orderType) {
        this.orderType = orderType;
    }

    public String getDeliveryMethod() {
        return deliveryMethod;
    }

    public void setDeliveryMethod(String deliveryMethod) {
        this.deliveryMethod = deliveryMethod;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getCustomerName() {
        return customerName;
    }

    public void setCustomerName(String customerName) {
        this.customerName = customerName;
    }

    public String getCustomerEmail() {
        return customerEmail;
    }

    public void setCustomerEmail(String customerEmail) {
        this.customerEmail = customerEmail;
    }

    public String getCustomerPhone() {
        return customerPhone;
    }

    public void setCustomerPhone(String customerPhone) {
        this.customerPhone = customerPhone;
    }

    public String getShippingAddress() {
        return shippingAddress;
    }

    public void setShippingAddress(String shippingAddress) {
        this.shippingAddress = shippingAddress;
    }

    public BigDecimal getSubtotal() {
        return subtotal;
    }

    public void setSubtotal(BigDecimal subtotal) {
        this.subtotal = subtotal;
    }

    public BigDecimal getCrossSellDiscount() {
        return crossSellDiscount;
    }

    public void setCrossSellDiscount(BigDecimal crossSellDiscount) {
        this.crossSellDiscount = crossSellDiscount;
    }

    public BigDecimal getVoucherDiscount() {
        return voucherDiscount;
    }

    public void setVoucherDiscount(BigDecimal voucherDiscount) {
        this.voucherDiscount = voucherDiscount;
    }

    public BigDecimal getDiscountAmount() {
        return discountAmount;
    }

    public void setDiscountAmount(BigDecimal discountAmount) {
        this.discountAmount = discountAmount;
    }

    public BigDecimal getShippingFee() {
        return shippingFee;
    }

    public void setShippingFee(BigDecimal shippingFee) {
        this.shippingFee = shippingFee;
    }

    public BigDecimal getTotalAmount() {
        return totalAmount;
    }

    public void setTotalAmount(BigDecimal totalAmount) {
        this.totalAmount = totalAmount;
    }

    public UUID getVoucherId() {
        return voucherId;
    }

    public void setVoucherId(UUID voucherId) {
        this.voucherId = voucherId;
    }

    public String getVoucherCode() {
        return voucherCode;
    }

    public void setVoucherCode(String voucherCode) {
        this.voucherCode = voucherCode;
    }

    public String getUtmSource() {
        return utmSource;
    }

    public void setUtmSource(String utmSource) {
        this.utmSource = utmSource;
    }

    public String getUtmMedium() {
        return utmMedium;
    }

    public void setUtmMedium(String utmMedium) {
        this.utmMedium = utmMedium;
    }

    public String getUtmCampaign() {
        return utmCampaign;
    }

    public void setUtmCampaign(String utmCampaign) {
        this.utmCampaign = utmCampaign;
    }

    public String getRefCode() {
        return refCode;
    }

    public void setRefCode(String refCode) {
        this.refCode = refCode;
    }

    public UUID getReferrerUserId() {
        return referrerUserId;
    }

    public void setReferrerUserId(UUID referrerUserId) {
        this.referrerUserId = referrerUserId;
    }

    public String getSessionId() {
        return sessionId;
    }

    public void setSessionId(String sessionId) {
        this.sessionId = sessionId;
    }

    public BigDecimal getCommissionAmount() {
        return commissionAmount;
    }

    public void setCommissionAmount(BigDecimal commissionAmount) {
        this.commissionAmount = commissionAmount;
    }

    public String getInvoiceSignature() {
        return invoiceSignature;
    }

    public void setInvoiceSignature(String invoiceSignature) {
        this.invoiceSignature = invoiceSignature;
    }

    public LocalDateTime getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(LocalDateTime expiresAt) {
        this.expiresAt = expiresAt;
    }

    public LocalDateTime getAbandonedEmailSentAt() {
        return abandonedEmailSentAt;
    }

    public void setAbandonedEmailSentAt(LocalDateTime abandonedEmailSentAt) {
        this.abandonedEmailSentAt = abandonedEmailSentAt;
    }

    public String getCancelReason() {
        return cancelReason;
    }

    public void setCancelReason(String cancelReason) {
        this.cancelReason = cancelReason;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public String getPaymentMethod() {
        return paymentMethod;
    }

    public void setPaymentMethod(String paymentMethod) {
        this.paymentMethod = paymentMethod;
    }

    public UUID getPickupBranchId() {
        return pickupBranchId;
    }

    public void setPickupBranchId(UUID pickupBranchId) {
        this.pickupBranchId = pickupBranchId;
    }
}
