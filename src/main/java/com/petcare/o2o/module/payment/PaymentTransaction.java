package com.petcare.o2o.module.payment;

import com.petcare.o2o.common.util.HmacUtil;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "payment_transactions")
public class PaymentTransaction {

    @Id
    private UUID id;

    @Column(name = "order_id", nullable = false)
    private UUID orderId;

    @Column(name = "txn_ref", nullable = false, unique = true, length = 60)
    private String txnRef;

    @Column(name = "vnp_transaction_no", length = 80)
    private String vnpTransactionNo;

    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false, length = 30)
    private String status;

    @Column(name = "vnp_response_code", length = 20)
    private String vnpResponseCode;

    @Column(name = "checksum_verified", nullable = false)
    private Boolean checksumVerified = false;

    @Column(name = "raw_callback_query", length = 2000)
    private String rawCallbackQuery;

    @Column(name = "paid_at")
    private LocalDateTime paidAt;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @PrePersist
    void prePersist() {
        if (id == null) {
            id = UUID.randomUUID();
        }
        if (createdAt == null) {
            createdAt = LocalDateTime.now();
        }
        if (checksumVerified == null) {
            checksumVerified = false;
        }
    }

    public boolean verifyChecksum(String hashSecret, String canonicalQuery, String receivedSecureHash) {
        String computed = HmacUtil.hmacSha512Hex(hashSecret, canonicalQuery);
        boolean ok = HmacUtil.constantTimeEquals(computed, receivedSecureHash);
        this.checksumVerified = ok;
        return ok;
    }

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public UUID getOrderId() {
        return orderId;
    }

    public void setOrderId(UUID orderId) {
        this.orderId = orderId;
    }

    public String getTxnRef() {
        return txnRef;
    }

    public void setTxnRef(String txnRef) {
        this.txnRef = txnRef;
    }

    public String getVnpTransactionNo() {
        return vnpTransactionNo;
    }

    public void setVnpTransactionNo(String vnpTransactionNo) {
        this.vnpTransactionNo = vnpTransactionNo;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public void setAmount(BigDecimal amount) {
        this.amount = amount;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getVnpResponseCode() {
        return vnpResponseCode;
    }

    public void setVnpResponseCode(String vnpResponseCode) {
        this.vnpResponseCode = vnpResponseCode;
    }

    public Boolean getChecksumVerified() {
        return checksumVerified;
    }

    public void setChecksumVerified(Boolean checksumVerified) {
        this.checksumVerified = checksumVerified;
    }

    public String getRawCallbackQuery() {
        return rawCallbackQuery;
    }

    public void setRawCallbackQuery(String rawCallbackQuery) {
        this.rawCallbackQuery = rawCallbackQuery;
    }

    public LocalDateTime getPaidAt() {
        return paidAt;
    }

    public void setPaidAt(LocalDateTime paidAt) {
        this.paidAt = paidAt;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
}
