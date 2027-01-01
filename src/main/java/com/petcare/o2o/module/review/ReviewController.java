package com.petcare.o2o.module.review;

import com.petcare.o2o.common.security.UserPrincipal;
import com.petcare.o2o.module.catalog.CatalogDtos.ReviewItemDto;
import com.petcare.o2o.module.review.ReviewDtos.CreateReviewRequest;
import com.petcare.o2o.module.review.ReviewDtos.UpdateReviewRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/reviews")
@Tag(name = "Reviews", description = "Verified product and service reviews")
public class ReviewController {

    private final ReviewService reviewService;

    public ReviewController(ReviewService reviewService) {
        this.reviewService = reviewService;
    }

    @GetMapping
    @Operation(summary = "List reviews for a product or service")
    public List<ReviewItemDto> listReviews(
        @RequestParam String targetType,
        @RequestParam String targetId
    ) {
        return reviewService.getReviews(targetType, targetId);
    }

    @GetMapping("/me")
    @PreAuthorize("isAuthenticated()")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "List all reviews authored by the current authenticated user")
    public List<ReviewItemDto> listMyReviews(@AuthenticationPrincipal UserPrincipal principal) {
        return reviewService.getMyReviews(principal.getId());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('CUSTOMER', 'ADMIN')")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "Submit a verified-purchase review for a product or service")
    public ReviewItemDto createReview(
        @Valid @RequestBody CreateReviewRequest request,
        @AuthenticationPrincipal UserPrincipal principal
    ) {
        return reviewService.createReview(principal.getId(), request);
    }

    @PutMapping("/{id}")
    @PreAuthorize("isAuthenticated()")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "Edit own review and recalculate product/service rating")
    public ReviewItemDto updateReview(
        @PathVariable UUID id,
        @Valid @RequestBody UpdateReviewRequest request,
        @AuthenticationPrincipal UserPrincipal principal
    ) {
        return reviewService.updateReview(principal.getId(), id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("isAuthenticated()")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "Delete own review (or admin moderation) and recalculate product/service rating")
    public void deleteReview(
        @PathVariable UUID id,
        @AuthenticationPrincipal UserPrincipal principal
    ) {
        boolean isAdmin = "ADMIN".equalsIgnoreCase(principal.getRole());
        reviewService.deleteReview(principal.getId(), isAdmin, id);
    }
}
