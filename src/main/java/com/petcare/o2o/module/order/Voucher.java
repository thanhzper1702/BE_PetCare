package com.petcare.o2o.module.order;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "vouchers")
public class Voucher {

    @Id
    private UUID id;

    @Column(nullable = false, unique = true, length = 40)
    private String code;

    @Column(name = "discount_type", nullable = false, length = 20)
    private String discountType;

    @Column(name = "discount_value", nullable = false, precision = 14, scale = 2)
    private BigDecimal discountValue;

    @Column(name = "max_discount", precision = 14, scale = 2)
    private BigDecimal maxDiscount;

    @Column(name = "min_order_value", nullable = false, precision = 14, scale = 2)
    private BigDecimal minOrderValue;

    @Column(nullable = false, length = 300)
    private String description;

    @Column(name = "usage_limit")
    private Integer usageLimit;

    @Column(name = "used_count", nullable = false)
    private Integer usedCount = 0;

    @Column(nullable = false)
    private Boolean active = true;

    @Column(name = "expires_at")
    private LocalDateTime expiresAt;

    @Column(name = "new_customer_only", nullable = false)
    private boolean newCustomerOnly;
    @Column(name = "per_customer")
    private Integer perCustomer;
    @Column(nullable = false)
    private boolean stackable = true;

    public boolean isNewCustomerOnly() { return newCustomerOnly; }
    public Integer getPerCustomer() { return perCustomer; }
    public boolean isStackable() { return stackable; }
    public void setNewCustomerOnly(boolean value) { newCustomerOnly = value; }
    public void setPerCustomer(Integer value) { perCustomer = value; }
    public void setStackable(boolean value) { stackable = value; }

    @PrePersist
    void prePersist() {
        if (id == null) id = UUID.randomUUID();
        if (usedCount == null) usedCount = 0;
        if (active == null) active = true;
    }

    public boolean isApplicable(BigDecimal subtotal) {
        if (!Boolean.TRUE.equals(active)) return false;
        if (expiresAt != null && LocalDateTime.now().isAfter(expiresAt)) return false;
        if (usageLimit != null && usedCount >= usageLimit) return false;
        return subtotal != null && subtotal.compareTo(minOrderValue) >= 0;
    }

    public BigDecimal calcDiscount(BigDecimal subtotal) {
        if (!isApplicable(subtotal)) {
            return BigDecimal.ZERO;
        }
        if ("FLAT".equalsIgnoreCase(discountType)) {
            return discountValue.min(subtotal);
        }
        BigDecimal pct = subtotal.multiply(discountValue)
            .divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP);
        if (maxDiscount != null) {
            pct = pct.min(maxDiscount);
        }
        return pct.min(subtotal);
    }

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }

    public String getDiscountType() {
        return discountType;
    }

    public void setDiscountType(String discountType) {
        this.discountType = discountType;
    }

    public BigDecimal getDiscountValue() {
        return discountValue;
    }

    public void setDiscountValue(BigDecimal discountValue) {
        this.discountValue = discountValue;
    }

    public BigDecimal getMaxDiscount() {
        return maxDiscount;
    }

    public void setMaxDiscount(BigDecimal maxDiscount) {
        this.maxDiscount = maxDiscount;
    }

    public BigDecimal getMinOrderValue() {
        return minOrderValue;
    }

    public void setMinOrderValue(BigDecimal minOrderValue) {
        this.minOrderValue = minOrderValue;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public Integer getUsageLimit() {
        return usageLimit;
    }

    public void setUsageLimit(Integer usageLimit) {
        this.usageLimit = usageLimit;
    }

    public Integer getUsedCount() {
        return usedCount;
    }

    public void setUsedCount(Integer usedCount) {
        this.usedCount = usedCount;
    }

    public Boolean getActive() {
        return active;
    }

    public void setActive(Boolean active) {
        this.active = active;
    }

    public LocalDateTime getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(LocalDateTime expiresAt) {
        this.expiresAt = expiresAt;
    }
}
