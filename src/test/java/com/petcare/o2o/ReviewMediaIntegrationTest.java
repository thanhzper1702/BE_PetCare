package com.petcare.o2o;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.petcare.o2o.common.security.UserPrincipal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class ReviewMediaIntegrationTest {

    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate db;
    @Autowired private ObjectMapper json;

    @Test
    void customerCanCreateAndUpdateProductReviewWithImagesAndVideosUpTo10Mb() throws Exception {
        UUID userId = UUID.randomUUID();
        String email = userId + "@example.invalid";
        db.update("""
            INSERT INTO users (id, full_name, email, phone, password_hash, role, referral_code, created_at)
            VALUES (?, 'Khách Review Media', ?, '0901234567', 'test-only', 'CUSTOMER', ?, CURRENT_TIMESTAMP)
            """, userId, email, userId.toString());
        UserPrincipal customer = new UserPrincipal(
            userId, "Khách Review Media", email, "0901234567", "test-only", "CUSTOMER", userId.toString(), null
        );

        UUID productId = db.queryForObject("SELECT id FROM products ORDER BY code LIMIT 1", UUID.class);
        UUID orderId = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now();
        db.update("""
            INSERT INTO orders (id, user_id, order_code, order_type, delivery_method, status, fulfillment_status,
                customer_name, customer_email, customer_phone, subtotal, total_amount, expires_at, created_at)
            VALUES (?, ?, 'PC-REV-MEDIA', 'PRODUCT_ONLY', 'HOME_DELIVERY', 'COMPLETED', 'DELIVERED',
                'Khách Review Media', ?, '0901234567', 350000, 350000, ?, ?)
            """, orderId, userId, email, now.plusMinutes(5), now);
        db.update("""
            INSERT INTO order_items (id, order_id, product_id, product_name_snapshot, unit_price_snapshot, quantity)
            VALUES (?, ?, ?, 'Hạt test review', 350000, 1)
            """, UUID.randomUUID(), orderId, productId);

        // Reject wrong folder (chat/ instead of reviews/)
        mvc.perform(post("/api/reviews").with(user(customer))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of(
                    "targetType", "PRODUCT",
                    "targetId", productId.toString(),
                    "orderId", orderId.toString(),
                    "rating", 5,
                    "comment", "Sản phẩm rất tốt cho bé nhà mình.",
                    "media", List.of(Map.of(
                        "objectKey", "chat/2026/12/aabbccddeeff-wrong.png",
                        "contentType", "image/png",
                        "fileName", "wrong.png",
                        "fileSize", 1024
                    ))
                ))))
            .andExpect(status().isBadRequest());

        // Create review with image + video under reviews/ (<= 10MB)
        var createdRes = mvc.perform(post("/api/reviews").with(user(customer))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of(
                    "targetType", "PRODUCT",
                    "targetId", productId.toString(),
                    "orderId", orderId.toString(),
                    "rating", 5,
                    "comment", "Bé ăn rất ngon miệng, giao hàng nhanh!",
                    "media", List.of(
                        Map.of(
                            "objectKey", "reviews/2026/12/aabbccddeeff-anh-san-pham.webp",
                            "contentType", "image/webp",
                            "fileName", "anh-san-pham.webp",
                            "fileSize", 600000
                        ),
                        Map.of(
                            "objectKey", "reviews/2026/12/112233445566-video-be-an.mp4",
                            "contentType", "video/mp4",
                            "fileName", "video-be-an.mp4",
                            "fileSize", 8 * 1024 * 1024
                        )
                    )
                ))))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.media.length()").value(2))
            .andExpect(jsonPath("$.media[0].mediaType").value("IMAGE"))
            .andExpect(jsonPath("$.media[1].mediaType").value("VIDEO"))
            .andReturn();
        String reviewId = json.readTree(createdRes.getResponse().getContentAsString()).get("id").asText();

        // Returned in public GET /api/reviews and GET /api/reviews/me
        mvc.perform(get("/api/reviews")
                .param("targetType", "PRODUCT")
                .param("targetId", productId.toString()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].media.length()").value(2));

        mvc.perform(get("/api/reviews/me").with(user(customer)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].media[1].mediaType").value("VIDEO"));

        // Update review keeping only the video
        mvc.perform(put("/api/reviews/" + reviewId).with(user(customer))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of(
                    "rating", 4,
                    "comment", "Cập nhật đánh giá kèm 1 video thực tế.",
                    "media", List.of(Map.of(
                        "objectKey", "reviews/2026/12/112233445566-video-be-an.mp4",
                        "contentType", "video/mp4",
                        "fileName", "video-be-an.mp4",
                        "fileSize", 8 * 1024 * 1024
                    ))
                ))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.media.length()").value(1))
            .andExpect(jsonPath("$.media[0].mediaType").value("VIDEO"));

        // Check /api/media/config returns 10MB limit
        mvc.perform(get("/api/media/config").with(user(customer)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.maxFileSizeBytes").value(10 * 1024 * 1024));
    }
}
