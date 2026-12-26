package com.petcare.o2o.module.catalog;

import com.petcare.o2o.module.media.R2StorageService;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public final class CatalogDtos {

    private CatalogDtos() {}

    public record ReviewItemDto(
        String id,
        String userId,
        String orderId,
        String targetType,
        String targetId,
        String authorName,
        int rating,
        String comment,
        boolean verifiedPurchase,
        LocalDateTime createdAt
    ) {}

    public record ProductDto(
        String id,
        String code,
        String slug,
        String sku,
        String name,
        String shortDescription,
        String description,
        String category,
        String petType,
        String brand,
        BigDecimal price,
        BigDecimal originalPrice,
        int stock,
        String imageUrl,
        String imageObjectKey,
        BigDecimal ratingAvg,
        int reviewCount,
        boolean isFlashSale,
        Integer flashSaleSold,
        Integer flashSaleLimit,
        List<ReviewItemDto> reviews
    ) {
        public static ProductDto from(Product p, List<ReviewItemDto> reviews) {
            return new ProductDto(
                p.getId().toString(),
                p.getCode(),
                p.getSlug(),
                p.getSku(),
                p.getName(),
                p.getShortDescription(),
                p.getDescription(),
                p.getCategory(),
                p.getPetType(),
                p.getBrand(),
                p.getPrice(),
                p.getOriginalPrice(),
                p.getStockQty(),
                p.getImageUrl(),
                R2StorageService.extractObjectKey(p.getImageUrl()),
                p.getRatingAvg(),
                p.getReviewCount(),
                Boolean.TRUE.equals(p.getIsFlashSale()),
                p.getFlashSaleSold(),
                p.getFlashSaleLimit(),
                reviews
            );
        }
    }

    public record PetServiceDto(
        String id,
        String code,
        String slug,
        String name,
        String shortDescription,
        String description,
        String category,
        String petType,
        int durationMinutes,
        BigDecimal price,
        BigDecimal originalPrice,
        String imageUrl,
        String imageObjectKey,
        BigDecimal ratingAvg,
        int reviewCount,
        Integer reminderCycleDays,
        List<String> recommendedProductIds,
        List<ReviewItemDto> reviews
    ) {
        public static PetServiceDto from(PetService s, List<ReviewItemDto> reviews) {
            List<String> recIds = s.getRecommendedProducts().stream()
                .map(p -> p.getId().toString())
                .toList();
            return new PetServiceDto(
                s.getId().toString(),
                s.getCode(),
                s.getSlug(),
                s.getName(),
                s.getShortDescription(),
                s.getDescription(),
                s.getCategory(),
                s.getPetType(),
                s.getDurationMinutes(),
                s.getPrice(),
                s.getOriginalPrice(),
                s.getImageUrl(),
                R2StorageService.extractObjectKey(s.getImageUrl()),
                s.getRatingAvg(),
                s.getReviewCount(),
                s.getReminderCycleDays(),
                recIds,
                reviews
            );
        }
    }

    public record ComboPackageDto(
        String id,
        String code,
        String slug,
        String name,
        String tagline,
        String serviceId,
        String productId,
        BigDecimal comboPrice,
        BigDecimal originalTotal,
        BigDecimal savings,
        String badgeText,
        String imageUrl
    ) {
        public static ComboPackageDto from(ComboPackage c) {
            return new ComboPackageDto(
                c.getId().toString(),
                c.getCode(),
                c.getSlug(),
                c.getName(),
                c.getTagline(),
                c.getServiceId().toString(),
                c.getProductId().toString(),
                c.getComboPrice(),
                c.getOriginalTotal(),
                c.calcSavings(),
                c.getBadgeText(),
                c.getImageUrl()
            );
        }
    }
}
