package com.petcare.o2o.module.catalog;

import com.petcare.o2o.common.dto.PaginatedResponse;
import com.petcare.o2o.common.exception.ResourceNotFoundException;
import com.petcare.o2o.common.util.VietnameseTextUtil;
import com.petcare.o2o.module.auth.User;
import com.petcare.o2o.module.auth.UserRepository;
import com.petcare.o2o.module.catalog.CatalogDtos.ComboPackageDto;
import com.petcare.o2o.module.catalog.CatalogDtos.PetServiceDto;
import com.petcare.o2o.module.catalog.CatalogDtos.ProductDto;
import com.petcare.o2o.module.catalog.CatalogDtos.ReviewItemDto;
import com.petcare.o2o.module.media.MediaAttachmentCodec;
import com.petcare.o2o.module.order.Order;
import com.petcare.o2o.module.order.OrderItem;
import com.petcare.o2o.module.review.Review;
import com.petcare.o2o.module.review.ReviewRepository;
import jakarta.persistence.criteria.Predicate;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class CatalogService {

    private final ProductRepository productRepository;
    private final PetServiceRepository petServiceRepository;
    private final ComboPackageRepository comboPackageRepository;
    private final ReviewRepository reviewRepository;
    private final UserRepository userRepository;
    private final MediaAttachmentCodec mediaAttachmentCodec;

    private final FlashSaleService sales;

    public CatalogService(
        FlashSaleService sales,
        ProductRepository productRepository,
        PetServiceRepository petServiceRepository,
        ComboPackageRepository comboPackageRepository,
        ReviewRepository reviewRepository,
        UserRepository userRepository,
        MediaAttachmentCodec mediaAttachmentCodec
    ) {
        this.sales = sales;
        this.productRepository = productRepository;
        this.petServiceRepository = petServiceRepository;
        this.comboPackageRepository = comboPackageRepository;
        this.reviewRepository = reviewRepository;
        this.userRepository = userRepository;
        this.mediaAttachmentCodec = mediaAttachmentCodec;
    }

    public PaginatedResponse<ProductDto> getProducts(
        String search,
        String category,
        String petType,
        BigDecimal minPrice,
        BigDecimal maxPrice,
        Boolean isFlashSale,
        String sortBy,
        int page,
        int pageSize
    ) {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(200, Math.max(1, pageSize));

        String normalizedSearch = VietnameseTextUtil.normalizeForSearch(search);

        var offers = sales.active();
        boolean byPrice = "price_asc".equals(sortBy) || "price_desc".equals(sortBy);
        Specification<Product> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (category != null && !category.isBlank() && !"ALL".equalsIgnoreCase(category)) {
                predicates.add(cb.equal(root.get("category"), category.trim().toUpperCase(Locale.ROOT)));
            }
            if (petType != null && !petType.isBlank() && !"ALL".equalsIgnoreCase(petType)) {
                String pt = petType.trim().toUpperCase(Locale.ROOT);
                predicates.add(root.get("petType").in(pt, "ALL"));
            }
            if (minPrice != null || maxPrice != null || byPrice) {
                jakarta.persistence.criteria.Expression<BigDecimal> price = root.get("price");
                if (!offers.isEmpty()) {
                    var prices = cb.<BigDecimal>selectCase();
                    offers.forEach((id, sale) -> prices.when(cb.equal(root.get("id"), id), sale.salePrice()));
                    price = prices.otherwise(price);
                }
                if (minPrice != null) predicates.add(cb.greaterThanOrEqualTo(price, minPrice));
                if (maxPrice != null) predicates.add(cb.lessThanOrEqualTo(price, maxPrice));
                if (byPrice && query != null && query.getResultType() != Long.class) {
                    query.orderBy("price_asc".equals(sortBy) ? cb.asc(price) : cb.desc(price), cb.asc(root.get("code")));
                }
            }
            if (Boolean.TRUE.equals(isFlashSale)) {
                predicates.add(offers.isEmpty() ? cb.disjunction() : root.get("id").in(offers.keySet()));
            }
            if (query != null && query.getResultType() != Long.class) {
                if ("newest".equals(sortBy)) {
                    var created = root.get("createdAt");
                    query.orderBy(cb.asc(cb.isNull(created)), cb.desc(created), cb.asc(root.get("code")));
                } else if ("best_selling".equals(sortBy)) {
                    var units = query.subquery(Long.class);
                    var item = units.from(OrderItem.class);
                    var order = units.from(Order.class);
                    units.select(cb.sumAsLong(item.get("quantity"))).where(
                        cb.equal(item.get("productId"), root.get("id")),
                        cb.equal(item.get("orderId"), order.get("id")),
                        cb.isNull(order.get("refundStatus")),
                        cb.or(order.get("status").in("PAID", "COMPLETED"),
                            cb.and(cb.equal(order.get("status"), "PROCESSING"),
                                cb.isTrue(order.get("successfulPayment"))))
                    );
                    query.orderBy(cb.desc(cb.coalesce(units, 0L)), cb.asc(root.get("code")));
                }
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        Sort sort = switch (sortBy == null ? "featured" : sortBy) {
            case "price_asc", "price_desc", "newest", "best_selling" -> Sort.unsorted();
            case "rating_desc" -> Sort.by(Sort.Direction.DESC, "ratingAvg", "reviewCount");
            default -> Sort.by(Sort.Direction.ASC, "code");
        };

        if (normalizedSearch.isEmpty()) {
            Page<Product> result = productRepository.findAll(spec, PageRequest.of(safePage - 1, safeSize, sort));
            List<ProductDto> items = result.getContent().stream()
                .map(p -> ProductDto.from(p, null, offers.get(p.getId())))
                .toList();

            return new PaginatedResponse<>(
                items,
                result.getTotalElements(),
                safePage,
                safeSize,
                Math.max(1, result.getTotalPages())
            );
        }

        List<Product> filtered = productRepository.findAll(spec, sort).stream()
            .filter(p -> {
                String searchable = String.join(
                    " ",
                    p.getName() != null ? p.getName() : "",
                    p.getBrand() != null ? p.getBrand() : "",
                    p.getShortDescription() != null ? p.getShortDescription() : "",
                    p.getSku() != null ? p.getSku() : "",
                    p.getSlug() != null ? p.getSlug().replace('-', ' ') : ""
                );
                return VietnameseTextUtil.matchesAccentInsensitive(searchable, normalizedSearch);
            })
            .toList();

        int total = filtered.size();
        int fromIdx = Math.min((safePage - 1) * safeSize, total);
        int toIdx = Math.min(fromIdx + safeSize, total);
        List<ProductDto> pageItems = filtered.subList(fromIdx, toIdx).stream()
            .map(p -> ProductDto.from(p, null, offers.get(p.getId())))
            .toList();
        int totalPages = Math.max(1, (int) Math.ceil((double) total / safeSize));

        return new PaginatedResponse<>(
            pageItems,
            total,
            safePage,
            safeSize,
            totalPages
        );
    }

    public ProductDto getProductBySlug(String slug) {
        Product product = productRepository.findBySlug(slug)
            .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy sản phẩm: " + slug));
        List<ReviewItemDto> reviews = mapReviews(reviewRepository.findByProductIdOrderByCreatedAtDesc(product.getId()));
        return ProductDto.from(product, reviews, sales.active().get(product.getId()));
    }

    public List<PetServiceDto> getServices() {
        return petServiceRepository.findAllByOrderByCodeAsc().stream()
            .map(s -> PetServiceDto.from(s, null))
            .toList();
    }

    public PetServiceDto getServiceBySlug(String slug) {
        PetService service = petServiceRepository.findBySlug(slug)
            .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy dịch vụ: " + slug));
        List<ReviewItemDto> reviews = mapReviews(reviewRepository.findByServiceIdOrderByCreatedAtDesc(service.getId()));
        return PetServiceDto.from(service, reviews);
    }

    public List<ComboPackageDto> getCombos() {
        return comboPackageRepository.findAllByOrderByCodeAsc().stream()
            .filter(ComboPackage::isActive)
            .map(ComboPackageDto::from)
            .toList();
    }

    public Product resolveProduct(String idOrCode) {
        try {
            UUID uuid = UUID.fromString(idOrCode);
            return productRepository.findById(uuid)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy sản phẩm: " + idOrCode));
        } catch (IllegalArgumentException ex) {
            return productRepository.findByCode(idOrCode)
                .or(() -> productRepository.findBySlug(idOrCode))
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy sản phẩm: " + idOrCode));
        }
    }

    public PetService resolveService(String idOrCode) {
        try {
            UUID uuid = UUID.fromString(idOrCode);
            return petServiceRepository.findById(uuid)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy dịch vụ: " + idOrCode));
        } catch (IllegalArgumentException ex) {
            return petServiceRepository.findByCode(idOrCode)
                .or(() -> petServiceRepository.findBySlug(idOrCode))
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy dịch vụ: " + idOrCode));
        }
    }

    public ComboPackage resolveCombo(String idOrCode) {
        try {
            UUID uuid = UUID.fromString(idOrCode);
            return comboPackageRepository.findById(uuid)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy gói Combo: " + idOrCode));
        } catch (IllegalArgumentException ex) {
            return comboPackageRepository.findByCode(idOrCode)
                .or(() -> comboPackageRepository.findBySlug(idOrCode))
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy gói Combo: " + idOrCode));
        }
    }

    private List<ReviewItemDto> mapReviews(List<Review> reviews) {
        if (reviews.isEmpty()) return List.of();
        List<UUID> userIds = reviews.stream().map(Review::getUserId).distinct().toList();
        Map<UUID, String> names = userRepository.findAllById(userIds).stream()
            .collect(Collectors.toMap(User::getId, User::getFullName));
        return reviews.stream()
            .map(r -> new ReviewItemDto(
                r.getId().toString(),
                r.getUserId().toString(),
                r.getOrderId() != null ? r.getOrderId().toString() : null,
                r.getTargetType(),
                r.getProductId() != null
                    ? r.getProductId().toString()
                    : (r.getServiceId() != null ? r.getServiceId().toString() : null),
                names.getOrDefault(r.getUserId(), "Khách hàng PetCare"),
                r.getRating(),
                r.getComment(),
                Boolean.TRUE.equals(r.getVerifiedPurchase()),
                mediaAttachmentCodec.fromJson(r.getMediaJson()),
                r.getCreatedAt()
            ))
            .toList();
    }
}
