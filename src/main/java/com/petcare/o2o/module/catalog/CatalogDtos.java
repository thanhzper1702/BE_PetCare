package com.petcare.o2o.module.catalog;

import com.petcare.o2o.module.media.MediaDtos.MediaAttachmentDto;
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
        List<MediaAttachmentDto> media,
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
        BigDecimal regularPrice,
        BigDecimal listPrice,
        java.util.UUID flashSaleId,
        java.time.OffsetDateTime flashSaleEndsAt,
        java.time.OffsetDateTime createdAt,
        List<ReviewItemDto> reviews
    ) {
        public static ProductDto from(Product p, List<ReviewItemDto> reviews, FlashSaleService.Campaign sale) {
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
                sale == null ? p.getPrice() : sale.salePrice(),
                sale == null ? p.getOriginalPrice() : p.getPrice(),
                p.getStockQty(),
                p.getImageUrl(),
                R2StorageService.extractObjectKey(p.getImageUrl()),
                p.getRatingAvg(),
                p.getReviewCount(),
                sale != null,
                sale == null ? 0 : sale.sold(),
                sale == null ? null : sale.quota(),
                p.getPrice(), p.getOriginalPrice(),
                sale == null ? null : sale.id(),
                sale == null ? null : sale.endsAt(),
                p.getCreatedAt(),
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
        boolean active,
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
                c.isActive(),
                c.getImageUrl()
            );
        }
    }
}
