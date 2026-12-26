package com.petcare.o2o.module.review;

import com.petcare.o2o.common.exception.BadRequestException;
import com.petcare.o2o.common.exception.ConflictException;
import com.petcare.o2o.common.exception.ForbiddenException;
import com.petcare.o2o.common.exception.ResourceNotFoundException;
import com.petcare.o2o.module.auth.User;
import com.petcare.o2o.module.auth.UserRepository;
import com.petcare.o2o.module.booking.BookingRepository;
import com.petcare.o2o.module.catalog.CatalogDtos.ReviewItemDto;
import com.petcare.o2o.module.catalog.CatalogService;
import com.petcare.o2o.module.catalog.PetService;
import com.petcare.o2o.module.catalog.PetServiceRepository;
import com.petcare.o2o.module.catalog.Product;
import com.petcare.o2o.module.catalog.ProductRepository;
import com.petcare.o2o.module.order.Order;
import com.petcare.o2o.module.order.OrderItemRepository;
import com.petcare.o2o.module.order.OrderRepository;
import com.petcare.o2o.module.review.ReviewDtos.CreateReviewRequest;
import com.petcare.o2o.module.review.ReviewDtos.UpdateReviewRequest;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReviewService {

    private final ReviewRepository reviewRepository;
    private final CatalogService catalogService;
    private final ProductRepository productRepository;
    private final PetServiceRepository petServiceRepository;
    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final BookingRepository bookingRepository;
    private final UserRepository userRepository;

    public ReviewService(
        ReviewRepository reviewRepository,
        CatalogService catalogService,
        ProductRepository productRepository,
        PetServiceRepository petServiceRepository,
        OrderRepository orderRepository,
        OrderItemRepository orderItemRepository,
        BookingRepository bookingRepository,
        UserRepository userRepository
    ) {
        this.reviewRepository = reviewRepository;
        this.catalogService = catalogService;
        this.productRepository = productRepository;
        this.petServiceRepository = petServiceRepository;
        this.orderRepository = orderRepository;
        this.orderItemRepository = orderItemRepository;
        this.bookingRepository = bookingRepository;
        this.userRepository = userRepository;
    }

    @Transactional(readOnly = true)
    public List<ReviewItemDto> getReviews(String targetType, String targetId) {
        String type = normalizeType(targetType);
        List<Review> reviews;
        if ("PRODUCT".equals(type)) {
            Product product = catalogService.resolveProduct(targetId);
            reviews = reviewRepository.findByProductIdOrderByCreatedAtDesc(product.getId());
        } else {
            PetService service = catalogService.resolveService(targetId);
            reviews = reviewRepository.findByServiceIdOrderByCreatedAtDesc(service.getId());
        }
        return toDtos(reviews);
    }

    @Transactional(readOnly = true)
    public List<ReviewItemDto> getMyReviews(UUID userId) {
        return toDtos(reviewRepository.findByUserIdOrderByCreatedAtDesc(userId));
    }

    @Transactional
    public ReviewItemDto createReview(UUID userId, CreateReviewRequest request) {
        User author = userRepository.findById(userId)
            .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy người dùng"));

        String type = normalizeType(request.targetType());
        String trimmedComment = request.comment() != null ? request.comment().trim() : "";
        if (trimmedComment.length() < 5) {
            throw new BadRequestException("Vui lòng nhập nội dung đánh giá tối thiểu 5 ký tự.");
        }

        if ("PRODUCT".equals(type)) {
            Product product = catalogService.resolveProduct(request.targetId());
            UUID verifiedOrderId = resolveEligibleOrderIdForProduct(userId, product.getId(), request.orderId());

            Review review = new Review();
            review.setUserId(userId);
            review.setOrderId(verifiedOrderId);
            review.setTargetType(type);
            review.setProductId(product.getId());
            review.setRating(request.rating());
            review.setComment(trimmedComment);
            review.setVerifiedPurchase(true);
            Review saved = reviewRepository.saveAndFlush(review);

            recalculateProductRating(product.getId());
            return toDto(saved, author.getFullName());
        } else {
            PetService service = catalogService.resolveService(request.targetId());
            UUID verifiedOrderId = resolveEligibleOrderIdForService(userId, service.getId(), request.orderId());

            Review review = new Review();
            review.setUserId(userId);
            review.setOrderId(verifiedOrderId);
            review.setTargetType(type);
            review.setServiceId(service.getId());
            review.setRating(request.rating());
            review.setComment(trimmedComment);
            review.setVerifiedPurchase(true);
            Review saved = reviewRepository.saveAndFlush(review);

            recalculateServiceRating(service.getId());
            return toDto(saved, author.getFullName());
        }
    }

    @Transactional
    public ReviewItemDto updateReview(UUID userId, UUID reviewId, UpdateReviewRequest request) {
        Review review = reviewRepository.findById(reviewId)
            .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đánh giá cần cập nhật."));

        if (!review.getUserId().equals(userId)) {
            throw new ForbiddenException("Bạn chỉ có thể chỉnh sửa đánh giá của chính mình.");
        }

        String trimmedComment = request.comment() != null ? request.comment().trim() : "";
        if (trimmedComment.length() < 5) {
            throw new BadRequestException("Vui lòng nhập nội dung đánh giá tối thiểu 5 ký tự.");
        }

        review.setRating(request.rating());
        review.setComment(trimmedComment);
        Review saved = reviewRepository.saveAndFlush(review);

        if ("PRODUCT".equals(review.getTargetType()) && review.getProductId() != null) {
            recalculateProductRating(review.getProductId());
        } else if ("SERVICE".equals(review.getTargetType()) && review.getServiceId() != null) {
            recalculateServiceRating(review.getServiceId());
        }

        User author = userRepository.findById(userId).orElse(null);
        return toDto(saved, author != null ? author.getFullName() : "Khách hàng PetCare");
    }

    @Transactional
    public void deleteReview(UUID userId, boolean isAdmin, UUID reviewId) {
        Review review = reviewRepository.findById(reviewId)
            .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đánh giá cần xóa."));

        if (!isAdmin && !review.getUserId().equals(userId)) {
            throw new ForbiddenException("Bạn không có quyền xóa đánh giá này.");
        }

        String targetType = review.getTargetType();
        UUID productId = review.getProductId();
        UUID serviceId = review.getServiceId();

        reviewRepository.delete(review);
        reviewRepository.flush();

        if ("PRODUCT".equals(targetType) && productId != null) {
            recalculateProductRating(productId);
        } else if ("SERVICE".equals(targetType) && serviceId != null) {
            recalculateServiceRating(serviceId);
        }
    }

    private UUID resolveEligibleOrderIdForProduct(UUID userId, UUID productId, String requestedOrderId) {
        if (requestedOrderId != null && !requestedOrderId.isBlank()) {
            UUID orderId = parseOrderId(requestedOrderId);
            Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ForbiddenException("Đơn hàng không tồn tại hoặc không thuộc tài khoản của bạn."));
            if (!order.getUserId().equals(userId)) {
                throw new ForbiddenException("Đơn hàng không thuộc tài khoản của bạn.");
            }
            if (!isEligibleOrderStatus(order.getStatus())) {
                throw new ForbiddenException("Chỉ có thể đánh giá sản phẩm sau khi đơn hàng đã thanh toán hoặc hoàn tất.");
            }
            boolean hasProduct = orderItemRepository.findByOrderId(orderId).stream()
                .anyMatch(it -> productId.equals(it.getProductId()));
            if (!hasProduct) {
                throw new ForbiddenException("Đơn hàng này không chứa sản phẩm bạn muốn đánh giá.");
            }
            if (reviewRepository.existsByUserIdAndOrderIdAndProductId(userId, orderId, productId)) {
                throw new ConflictException("Bạn đã đánh giá sản phẩm này trong đơn hàng. Vui lòng chọn Xem / Sửa đánh giá.");
            }
            return orderId;
        }

        List<UUID> eligibleOrderIds = orderRepository.findByUserIdOrderByCreatedAtDesc(userId).stream()
            .filter(o -> isEligibleOrderStatus(o.getStatus()))
            .map(Order::getId)
            .toList();
        if (eligibleOrderIds.isEmpty()) {
            throw new ForbiddenException("Chỉ khách hàng đã mua và thanh toán/hoàn tất đơn hàng chứa sản phẩm này mới có thể đánh giá.");
        }

        Set<UUID> ordersWithProduct = orderItemRepository.findByOrderIdIn(eligibleOrderIds).stream()
            .filter(it -> productId.equals(it.getProductId()))
            .map(it -> it.getOrderId())
            .collect(Collectors.toCollection(LinkedHashSet::new));
        if (ordersWithProduct.isEmpty()) {
            throw new ForbiddenException("Chỉ khách hàng đã mua và thanh toán/hoàn tất đơn hàng chứa sản phẩm này mới có thể đánh giá.");
        }

        for (UUID ordId : eligibleOrderIds) {
            if (ordersWithProduct.contains(ordId)
                && !reviewRepository.existsByUserIdAndOrderIdAndProductId(userId, ordId, productId)) {
                return ordId;
            }
        }
        throw new ConflictException("Bạn đã đánh giá sản phẩm này cho tất cả đơn hàng đã mua. Hãy vào Đơn hàng của tôi để xem hoặc sửa đánh giá.");
    }

    private UUID resolveEligibleOrderIdForService(UUID userId, UUID serviceId, String requestedOrderId) {
        if (requestedOrderId != null && !requestedOrderId.isBlank()) {
            UUID orderId = parseOrderId(requestedOrderId);
            Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ForbiddenException("Đơn hàng không tồn tại hoặc không thuộc tài khoản của bạn."));
            if (!order.getUserId().equals(userId)) {
                throw new ForbiddenException("Đơn hàng không thuộc tài khoản của bạn.");
            }
            if (!isEligibleOrderStatus(order.getStatus())) {
                throw new ForbiddenException("Chỉ có thể đánh giá dịch vụ sau khi đơn hàng đã thanh toán hoặc hoàn tất.");
            }
            boolean hasService = bookingRepository.findByOrderId(orderId).stream()
                .anyMatch(bk -> serviceId.equals(bk.getServiceId()) && !"CANCELLED".equalsIgnoreCase(bk.getStatus()));
            if (!hasService) {
                throw new ForbiddenException("Đơn hàng này không chứa lịch hẹn dịch vụ hợp lệ để đánh giá.");
            }
            if (reviewRepository.existsByUserIdAndOrderIdAndServiceId(userId, orderId, serviceId)) {
                throw new ConflictException("Bạn đã đánh giá dịch vụ này trong đơn hàng. Vui lòng chọn Xem / Sửa đánh giá.");
            }
            return orderId;
        }

        List<UUID> eligibleOrderIds = orderRepository.findByUserIdOrderByCreatedAtDesc(userId).stream()
            .filter(o -> isEligibleOrderStatus(o.getStatus()))
            .map(Order::getId)
            .toList();
        if (eligibleOrderIds.isEmpty()) {
            throw new ForbiddenException("Chỉ khách hàng đã đặt và thanh toán/hoàn tất dịch vụ này mới có thể đánh giá.");
        }

        Set<UUID> ordersWithService = bookingRepository.findByOrderIdIn(eligibleOrderIds).stream()
            .filter(bk -> serviceId.equals(bk.getServiceId()) && !"CANCELLED".equalsIgnoreCase(bk.getStatus()))
            .map(bk -> bk.getOrderId())
            .collect(Collectors.toCollection(LinkedHashSet::new));
        if (ordersWithService.isEmpty()) {
            throw new ForbiddenException("Chỉ khách hàng đã đặt và thanh toán/hoàn tất dịch vụ này mới có thể đánh giá.");
        }

        for (UUID ordId : eligibleOrderIds) {
            if (ordersWithService.contains(ordId)
                && !reviewRepository.existsByUserIdAndOrderIdAndServiceId(userId, ordId, serviceId)) {
                return ordId;
            }
        }
        throw new ConflictException("Bạn đã đánh giá dịch vụ này cho tất cả đơn hàng đã sử dụng. Hãy vào Đơn hàng của tôi để xem hoặc sửa đánh giá.");
    }

    private void recalculateProductRating(UUID productId) {
        productRepository.findById(productId).ifPresent(product -> {
            long count = reviewRepository.countByProductId(productId);
            Double avg = count > 0 ? reviewRepository.avgRatingByProductId(productId) : null;
            product.setReviewCount((int) count);
            product.setRatingAvg(toRoundedRating(count, avg));
            productRepository.save(product);
        });
    }

    private void recalculateServiceRating(UUID serviceId) {
        petServiceRepository.findById(serviceId).ifPresent(service -> {
            long count = reviewRepository.countByServiceId(serviceId);
            Double avg = count > 0 ? reviewRepository.avgRatingByServiceId(serviceId) : null;
            service.setReviewCount((int) count);
            service.setRatingAvg(toRoundedRating(count, avg));
            petServiceRepository.save(service);
        });
    }

    private BigDecimal toRoundedRating(long count, Double avg) {
        if (count <= 0 || avg == null || !Double.isFinite(avg)) {
            return BigDecimal.ZERO.setScale(1, RoundingMode.HALF_UP);
        }
        return BigDecimal.valueOf(avg).setScale(1, RoundingMode.HALF_UP);
    }

    private boolean isEligibleOrderStatus(String status) {
        return "PAID".equals(status) || "COMPLETED".equals(status);
    }

    private UUID parseOrderId(String raw) {
        try {
            return UUID.fromString(raw.trim());
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("Mã đơn hàng (orderId) không hợp lệ.");
        }
    }

    private String normalizeType(String raw) {
        if (raw == null) {
            throw new BadRequestException("targetType phải là PRODUCT hoặc SERVICE");
        }
        String norm = raw.trim().toUpperCase(Locale.ROOT);
        if (!"PRODUCT".equals(norm) && !"SERVICE".equals(norm)) {
            throw new BadRequestException("targetType phải là PRODUCT hoặc SERVICE");
        }
        return norm;
    }

    private List<ReviewItemDto> toDtos(List<Review> reviews) {
        if (reviews.isEmpty()) return List.of();
        List<UUID> userIds = reviews.stream().map(Review::getUserId).distinct().toList();
        Map<UUID, String> names = userRepository.findAllById(userIds).stream()
            .collect(Collectors.toMap(User::getId, User::getFullName));
        return reviews.stream()
            .map(r -> toDto(r, names.getOrDefault(r.getUserId(), "Khách hàng PetCare")))
            .toList();
    }

    private ReviewItemDto toDto(Review r, String authorName) {
        String targetId = r.getProductId() != null
            ? r.getProductId().toString()
            : (r.getServiceId() != null ? r.getServiceId().toString() : null);
        return new ReviewItemDto(
            r.getId().toString(),
            r.getUserId().toString(),
            r.getOrderId() != null ? r.getOrderId().toString() : null,
            r.getTargetType(),
            targetId,
            authorName,
            r.getRating(),
            r.getComment(),
            Boolean.TRUE.equals(r.getVerifiedPurchase()),
            r.getCreatedAt()
        );
    }
}
