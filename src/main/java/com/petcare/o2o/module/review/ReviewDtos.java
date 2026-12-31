package com.petcare.o2o.module.review;

import com.petcare.o2o.module.media.MediaDtos.MediaAttachmentInput;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;

public final class ReviewDtos {

    private ReviewDtos() {}

    public record CreateReviewRequest(
        @NotBlank(message = "targetType không được để trống (PRODUCT hoặc SERVICE)")
        String targetType,
        @NotBlank(message = "targetId không được để trống")
        String targetId,
        String orderId,
        @Min(value = 1, message = "Đánh giá tối thiểu 1 sao")
        @Max(value = 5, message = "Đánh giá tối đa 5 sao")
        int rating,
        @NotBlank(message = "Vui lòng nhập nội dung đánh giá")
        @Size(min = 5, max = 1000, message = "Nội dung đánh giá từ 5 đến 1000 ký tự")
        String comment,
        List<MediaAttachmentInput> media
    ) {}

    public record UpdateReviewRequest(
        @Min(value = 1, message = "Đánh giá tối thiểu 1 sao")
        @Max(value = 5, message = "Đánh giá tối đa 5 sao")
        int rating,
        @NotBlank(message = "Vui lòng nhập nội dung đánh giá")
        @Size(min = 5, max = 1000, message = "Nội dung đánh giá từ 5 đến 1000 ký tự")
        String comment,
        List<MediaAttachmentInput> media
    ) {}
}
