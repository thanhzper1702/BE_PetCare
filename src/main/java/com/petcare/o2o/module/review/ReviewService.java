package com.petcare.o2o.module.review;

import com.petcare.o2o.common.exception.BadRequestException;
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
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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

    @Transactional
    public ReviewItemDto createReview(UUID userId, CreateReviewRequest request) {
        User author = userRepository.findById(userId)
            .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy người dùng"));

        String type = normalizeType(request.targetType());
        List<Order> paidOrders = orderRepository.findByUserIdOrderByCreatedAtDesc(userId).stream()
            .filter(o -> "PAID".equals(o.getStatus()) || "COMPLETED".equals(o.getStatus()))
            .toList();
        List<UUID> paidOrderIds = paidOrders.stream().map(Order::getId).toList();

        Review review = new Review();
        review.setUserId(userId);
        review.setTargetType(type);
        review.setRating(request.rating());
        review.setComment(request.comment().trim());

        if ("PRODUCT".equals(type)) {
            Product product = catalogService.resolveProduct(request.targetId());
            review.setProductId(product.getId());

            UUID verifiedOrderId = paidOrderIds.isEmpty() ? null :
                orderItemRepository.findByOrderIdIn(paidOrderIds).stream()
                    .filter(it -> product.getId().equals(it.getProductId()))
                    .map(it -> it.getOrderId())
                    .findFirst()
                    .orElse(null);

            review.setOrderId(verifiedOrderId);
            review.setVerifiedPurchase(verifiedOrderId != null);
            Review saved = reviewRepository.save(review);

            int oldCount = product.getReviewCount() != null ? product.getReviewCount() : 0;
            product.setRatingAvg(computeWeightedAvg(product.getRatingAvg(), oldCount, request.rating()));
            product.setReviewCount(oldCount + 1);
            productRepository.save(product);

            return toDto(saved, author.getFullName());
        } else {
            PetService service = catalogService.resolveService(request.targetId());
            review.setServiceId(service.getId());

            UUID verifiedOrderId = paidOrderIds.isEmpty() ? null :
                bookingRepository.findByOrderIdIn(paidOrderIds).stream()
                    .filter(bk -> service.getId().equals(bk.getServiceId()))
                    .map(bk -> bk.getOrderId())
                    .findFirst()
                    .orElse(null);

            review.setOrderId(verifiedOrderId);
            review.setVerifiedPurchase(verifiedOrderId != null);
            Review saved = reviewRepository.save(review);

            int oldCount = service.getReviewCount() != null ? service.getReviewCount() : 0;
            service.setRatingAvg(computeWeightedAvg(service.getRatingAvg(), oldCount, request.rating()));
            service.setReviewCount(oldCount + 1);
            petServiceRepository.save(service);

            return toDto(saved, author.getFullName());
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

    private BigDecimal computeWeightedAvg(BigDecimal currentAvg, int currentCount, int newRating) {
        BigDecimal safeAvg = currentAvg != null ? currentAvg : BigDecimal.ZERO;
        return safeAvg.multiply(BigDecimal.valueOf(currentCount))
            .add(BigDecimal.valueOf(newRating))
            .divide(BigDecimal.valueOf(currentCount + 1L), 1, RoundingMode.HALF_UP);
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
        return new ReviewItemDto(
            r.getId().toString(),
            authorName,
            r.getRating(),
            r.getComment(),
            Boolean.TRUE.equals(r.getVerifiedPurchase()),
            r.getCreatedAt()
        );
    }
}
