package com.petcare.o2o.module.catalog;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.util.UUID;

@Entity
@Table(name = "products")
public class Product {

    @Id
    private UUID id;

    @Column(nullable = false, unique = true, length = 50)
    private String code;

    @Column(nullable = false, unique = true, length = 60)
    private String sku;

    @Column(nullable = false, unique = true, length = 200)
    private String slug;

    @Column(nullable = false, length = 250)
    private String name;

    @Column(name = "short_description", nullable = false, length = 500)
    private String shortDescription;

    @Column(nullable = false, length = 2000)
    private String description;

    @Column(nullable = false, length = 40)
    private String category;

    @Column(name = "pet_type", nullable = false, length = 20)
    private String petType;

    @Column(nullable = false, length = 120)
    private String brand;

    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal price;

    @Column(name = "original_price", precision = 14, scale = 2)
    private BigDecimal originalPrice;

    @Column(name = "stock_qty", nullable = false)
    private Integer stockQty;

    @Column(name = "image_url", nullable = false, length = 500)
    private String imageUrl;

    @Column(name = "rating_avg", nullable = false, precision = 3, scale = 1)
    private BigDecimal ratingAvg;

    @Column(name = "review_count", nullable = false)
    private Integer reviewCount;

    @Column(name = "is_flash_sale", nullable = false)
    private Boolean isFlashSale = false;

    @Column(name = "flash_sale_sold", nullable = false)
    private Integer flashSaleSold = 0;

    @Column(name = "flash_sale_limit")
    private Integer flashSaleLimit;

    @Version
    @Column(nullable = false)
    private Long version = 0L;

    public void deductStock(int qty) {
        if (qty <= 0 || this.stockQty < qty) {
            throw new IllegalStateException("Không đủ tồn kho cho sản phẩm: " + this.name);
        }
        this.stockQty -= qty;
        if (Boolean.TRUE.equals(this.isFlashSale)) {
            this.flashSaleSold += qty;
        }
    }

    public void restoreStock(int qty) {
        if (qty <= 0) return;
        this.stockQty += qty;
        if (Boolean.TRUE.equals(this.isFlashSale)) {
            this.flashSaleSold = Math.max(0, this.flashSaleSold - qty);
        }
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

    public String getSku() {
        return sku;
    }

    public void setSku(String sku) {
        this.sku = sku;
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

    public String getShortDescription() {
        return shortDescription;
    }

    public void setShortDescription(String shortDescription) {
        this.shortDescription = shortDescription;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getCategory() {
        return category;
    }

    public void setCategory(String category) {
        this.category = category;
    }

    public String getPetType() {
        return petType;
    }

    public void setPetType(String petType) {
        this.petType = petType;
    }

    public String getBrand() {
        return brand;
    }

    public void setBrand(String brand) {
        this.brand = brand;
    }

    public BigDecimal getPrice() {
        return price;
    }

    public void setPrice(BigDecimal price) {
        this.price = price;
    }

    public BigDecimal getOriginalPrice() {
        return originalPrice;
    }

    public void setOriginalPrice(BigDecimal originalPrice) {
        this.originalPrice = originalPrice;
    }

    public Integer getStockQty() {
        return stockQty;
    }

    public void setStockQty(Integer stockQty) {
        this.stockQty = stockQty;
    }

    public String getImageUrl() {
        return imageUrl;
    }

    public void setImageUrl(String imageUrl) {
        this.imageUrl = imageUrl;
    }

    public BigDecimal getRatingAvg() {
        return ratingAvg;
    }

    public void setRatingAvg(BigDecimal ratingAvg) {
        this.ratingAvg = ratingAvg;
    }

    public Integer getReviewCount() {
        return reviewCount;
    }

    public void setReviewCount(Integer reviewCount) {
        this.reviewCount = reviewCount;
    }

    public Boolean getIsFlashSale() {
        return isFlashSale;
    }

    public void setIsFlashSale(Boolean flashSale) {
        isFlashSale = flashSale;
    }

    public Integer getFlashSaleSold() {
        return flashSaleSold;
    }

    public void setFlashSaleSold(Integer flashSaleSold) {
        this.flashSaleSold = flashSaleSold;
    }

    public Integer getFlashSaleLimit() {
        return flashSaleLimit;
    }

    public void setFlashSaleLimit(Integer flashSaleLimit) {
        this.flashSaleLimit = flashSaleLimit;
    }

    public Long getVersion() {
        return version;
    }

    public void setVersion(Long version) {
        this.version = version;
    }
}
