package com.petcare.o2o.module.catalog;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.UUID;

@Entity
@Table(name = "combo_packages")
public class ComboPackage {

    @Id
    private UUID id;

    @Column(nullable = false, unique = true, length = 60)
    private String code;

    @Column(nullable = false, unique = true, length = 200)
    private String slug;

    @Column(nullable = false, length = 250)
    private String name;

    @Column(nullable = false, length = 400)
    private String tagline;

    @Column(name = "service_id", nullable = false)
    private UUID serviceId;

    @Column(name = "product_id", nullable = false)
    private UUID productId;

    @Column(name = "combo_price", nullable = false, precision = 14, scale = 2)
    private BigDecimal comboPrice;

    @Column(name = "original_total", nullable = false, precision = 14, scale = 2)
    private BigDecimal originalTotal;

    @Column(name = "badge_text", nullable = false, length = 100)
    private String badgeText;

    @Column(name = "image_url", nullable = false, length = 500)
    private String imageUrl;

    public BigDecimal calcSavings() {
        if (originalTotal == null || comboPrice == null) {
            return BigDecimal.ZERO;
        }
        return originalTotal.subtract(comboPrice).max(BigDecimal.ZERO);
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

    public String getSlug() {
        return slug;
    }

    public void setSlug(String slug) {
        this.slug = slug;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getTagline() {
        return tagline;
    }

    public void setTagline(String tagline) {
        this.tagline = tagline;
    }

    public UUID getServiceId() {
        return serviceId;
    }

    public void setServiceId(UUID serviceId) {
        this.serviceId = serviceId;
    }

    public UUID getProductId() {
        return productId;
    }

    public void setProductId(UUID productId) {
        this.productId = productId;
    }

    public BigDecimal getComboPrice() {
        return comboPrice;
    }

    public void setComboPrice(BigDecimal comboPrice) {
        this.comboPrice = comboPrice;
    }

    public BigDecimal getOriginalTotal() {
        return originalTotal;
    }

    public void setOriginalTotal(BigDecimal originalTotal) {
        this.originalTotal = originalTotal;
    }

    public String getBadgeText() {
        return badgeText;
    }

    public void setBadgeText(String badgeText) {
        this.badgeText = badgeText;
    }

    public String getImageUrl() {
        return imageUrl;
    }

    public void setImageUrl(String imageUrl) {
        this.imageUrl = imageUrl;
    }
}
