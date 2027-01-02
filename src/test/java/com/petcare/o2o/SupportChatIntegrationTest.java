package com.petcare.o2o;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.petcare.o2o.common.security.UserPrincipal;
import com.petcare.o2o.module.supportchat.SupportChatService;
import java.util.Map;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.springframework.test.context.transaction.TestTransaction;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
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
class SupportChatIntegrationTest {
    private static final String CUSTOMER = "/api/support-chat/customer";
    private static final String INBOX = "/api/support-chat/inbox";

    @Autowired private SupportChatService chat;
    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate db;
    @Autowired private ObjectMapper json;
    private UserPrincipal customer;
    private UserPrincipal staff;
    private UserPrincipal otherStaff;
    private UserPrincipal admin;

    @BeforeEach
    void setUp() {
        var branches = db.queryForList("SELECT id FROM branches ORDER BY code", UUID.class);
        customer = makeUser("Khách thử", "CUSTOMER", null);
        staff = makeUser("Minh Anh", "STAFF", branches.get(0));
        otherStaff = makeUser("Nhân viên cơ sở khác", "STAFF", branches.get(1));
        admin = makeUser("Bảo", "ADMIN", null);
    }

    @Test
    void frontendContractsExposeOrderPickerMediaAndPurchaseRate() throws Exception {
        mvc.perform(get("/v3/api-docs").with(user(admin)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.paths['/api/support-chat/customer/recent-orders'].get").exists())
            .andExpect(jsonPath("$.paths['/api/media/config'].get").exists())
            .andExpect(jsonPath("$.paths['/api/media/presign'].post").exists())
            .andExpect(jsonPath("$.components.schemas.SendMessage.properties.attachedOrderId").exists())
            .andExpect(jsonPath("$.components.schemas.Message.properties.attachedOrder").exists())
            .andExpect(jsonPath("$.components.schemas.Message.properties.attachments").exists())
            .andExpect(jsonPath("$.components.schemas.CreateReviewRequest.properties.media").exists())
            .andExpect(jsonPath("$.components.schemas.UpdateReviewRequest.properties.media").exists())
            .andExpect(jsonPath("$.components.schemas.ReviewItemDto.properties.media").exists())
            .andExpect(jsonPath("$.components.schemas.ConversionFunnelDto.properties.purchaseRatePct").exists());
    }

    @Test
    void staffAcrossBranchesAndAdminReplyWithSenderIdentityAndIndependentReadMarkers() throws Exception {
        mvc.perform(get(CUSTOMER).with(user(customer)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.conversation").doesNotExist());

        mvc.perform(post(CUSTOMER + "/messages").with(user(customer))
                .contentType(MediaType.APPLICATION_JSON).content(message(UUID.randomUUID(), "Bên mình còn lịch không?")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.number").value(1))
            .andExpect(jsonPath("$.senderRole").value("CUSTOMER"));
        String conversation = conversationId();
        String thread = INBOX + "/" + conversation;

        mvc.perform(get(INBOX).with(user(otherStaff)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.conversations[0].id").value(conversation))
            .andExpect(jsonPath("$.conversations[0].unread").value(true));
        mvc.perform(put(thread + "/read").with(user(otherStaff)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"through\":1}"))
            .andExpect(status().isNoContent());
        mvc.perform(get(thread).with(user(otherStaff)))
            .andExpect(jsonPath("$.unread").value(false));
        mvc.perform(get(thread).with(user(staff)))
            .andExpect(jsonPath("$.unread").value(true));

        assign(thread, staff, "CLAIM", 0).andExpect(status().isOk())
            .andExpect(jsonPath("$.assignedToMe").value(true));
        mvc.perform(post(thread + "/messages").with(user(staff))
                .contentType(MediaType.APPLICATION_JSON).content(message(UUID.randomUUID(), "Mình sẽ kiểm tra giúp bạn.")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.senderName").value("Minh Anh"))
            .andExpect(jsonPath("$.senderRole").value("STAFF"));
        assign(thread, admin, "TAKEOVER", 1).andExpect(status().isOk());
        mvc.perform(post(thread + "/messages").with(user(admin))
                .contentType(MediaType.APPLICATION_JSON).content(message(UUID.randomUUID(), "PetCare còn lịch 15 giờ nhé.")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.senderName").value("Bảo"))
            .andExpect(jsonPath("$.senderRole").value("ADMIN"));

        mvc.perform(get(CUSTOMER).with(user(customer)))
            .andExpect(header().string("Cache-Control", "no-store"))
            .andExpect(jsonPath("$.conversation.lastResponderName").value("Bảo"))
            .andExpect(jsonPath("$.conversation.lastResponderRole").value("ADMIN"))
            .andExpect(jsonPath("$.conversation.unread").value(true));
        mvc.perform(get(CUSTOMER + "/messages").with(user(customer)).param("after", "1"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.messages.length()").value(2))
            .andExpect(jsonPath("$.messages[0].senderName").value("Minh Anh"))
            .andExpect(jsonPath("$.messages[1].senderRole").value("ADMIN"))
            .andExpect(jsonPath("$.messages[1].mine").value(false));
        mvc.perform(get(thread + "/messages").with(user(staff)))
            .andExpect(jsonPath("$.messages[1].mine").value(true))
            .andExpect(jsonPath("$.messages[2].senderName").value("Bảo"));

        mvc.perform(put(CUSTOMER + "/read").with(user(customer)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"through\":3}"))
            .andExpect(status().isNoContent());
        mvc.perform(put(CUSTOMER + "/read").with(user(customer)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"through\":1}"))
            .andExpect(status().isNoContent());
        mvc.perform(get(CUSTOMER).with(user(customer)))
            .andExpect(jsonPath("$.conversation.unread").value(false));
    }

    @Test
    void unauthenticatedAndUnrelatedAccountsCannotReadOrWriteOtherChats() throws Exception {
        String body = message(UUID.randomUUID(), "Tin riêng của khách");
        mvc.perform(get(CUSTOMER + "/messages")).andExpect(status().isUnauthorized());
        mvc.perform(post(CUSTOMER + "/messages").contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isUnauthorized());
        mvc.perform(post(CUSTOMER + "/messages").with(user(customer)).contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isOk());

        String thread = INBOX + "/" + conversationId();
        // Denied requests write audit logs in a separate transaction, so use a committed test customer.
        UUID otherId = db.queryForObject("SELECT id FROM users WHERE email = ?", UUID.class, "minhanh@petcare.vn");
        UserPrincipal stranger = new UserPrincipal(otherId, "Khách khác", "minhanh@petcare.vn",
            "0000000000", "test-only", "CUSTOMER", "test-stranger", null);
        mvc.perform(get(CUSTOMER + "/messages").with(user(stranger)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.messages").isEmpty());
        mvc.perform(get(thread + "/messages").with(user(stranger))).andExpect(status().isForbidden());
        mvc.perform(post(thread + "/messages").with(user(stranger)).contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isForbidden());
        mvc.perform(get(INBOX).with(user("test-viewer").roles("ANALYTICS_VIEWER")))
            .andExpect(status().isForbidden());

        db.update("UPDATE users SET active = false WHERE id = ?", staff.getId());
        mvc.perform(get(thread).with(user(staff))).andExpect(status().isForbidden());
        db.update("UPDATE users SET role = 'CUSTOMER' WHERE id = ?", otherStaff.getId());
        mvc.perform(post(thread + "/messages").with(user(otherStaff)).contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isForbidden());
    }

    @Test
    void retriesDoNotDuplicateMessagesAndOlderPagesUseAscendingNumbers() throws Exception {
        UUID requestId = UUID.randomUUID();
        for (int i = 0; i < 2; i++) {
            mvc.perform(post(CUSTOMER + "/messages").with(user(customer)).contentType(MediaType.APPLICATION_JSON)
                    .content(message(requestId, "Xin chào")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.number").value(1));
        }
        assertThat(db.queryForObject("SELECT COUNT(*) FROM support_messages WHERE sender_id = ?", Long.class, customer.getId()))
            .isEqualTo(1L);

        for (int number = 2; number <= 32; number++) {
            mvc.perform(post(CUSTOMER + "/messages").with(user(customer)).contentType(MediaType.APPLICATION_JSON)
                    .content(message(UUID.randomUUID(), "Tin nhắn " + number)))
                .andExpect(status().isOk());
        }
        mvc.perform(get(CUSTOMER + "/messages").with(user(customer)))
            .andExpect(jsonPath("$.messages.length()").value(30))
            .andExpect(jsonPath("$.messages[0].number").value(3))
            .andExpect(jsonPath("$.messages[29].number").value(32))
            .andExpect(jsonPath("$.hasMore").value(true));
        mvc.perform(get(CUSTOMER + "/messages").with(user(customer)).param("before", "3"))
            .andExpect(jsonPath("$.messages.length()").value(2))
            .andExpect(jsonPath("$.messages[0].number").value(1))
            .andExpect(jsonPath("$.hasMore").value(false));
        mvc.perform(post(CUSTOMER + "/messages").with(user(customer)).contentType(MediaType.APPLICATION_JSON)
                .content(message(UUID.randomUUID(), "   ")))
            .andExpect(status().isBadRequest());
    }

    private org.springframework.test.web.servlet.ResultActions assign(
        String thread, UserPrincipal actor, String action, int version
    ) throws Exception {
        return mvc.perform(post(thread + "/assignment").with(user(actor)).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("action", action, "version", version, "through", 1,
                "targetId", otherStaff.getId()))));
    }

    private String startChat() throws Exception {
        mvc.perform(post(CUSTOMER + "/messages").with(user(customer)).contentType(MediaType.APPLICATION_JSON)
            .content(message(UUID.randomUUID(), "Xin chào"))).andExpect(status().isOk());
        return INBOX + "/" + conversationId();
    }

    @Test
    void concurrentClaimsHaveOneWinner() throws Exception {
        String thread = startChat();
        TestTransaction.flagForCommit();
        TestTransaction.end();
        try (var executor = Executors.newFixedThreadPool(2)) {
            var barrier = new CyclicBarrier(2);
            var first = executor.submit(() -> {
                barrier.await(5, TimeUnit.SECONDS);
                return assign(thread, staff, "CLAIM", 0).andReturn().getResponse().getStatus();
            });
            var second = executor.submit(() -> {
                barrier.await(5, TimeUnit.SECONDS);
                return assign(thread, otherStaff, "CLAIM", 0).andReturn().getResponse().getStatus();
            });
            assertThat(java.util.List.of(first.get(), second.get())).containsExactlyInAnyOrder(200, 409);
            assertThat(db.queryForObject("SELECT COUNT(*) FROM support_conversation_events WHERE conversation_id = ?",
                Long.class, UUID.fromString(conversationId()))).isEqualTo(1L);
        } finally {
            db.update("DELETE FROM users WHERE id IN (?, ?, ?, ?)", customer.getId(), staff.getId(), otherStaff.getId(), admin.getId());
        }
    }

    @Test
    void transferReleaseExpiryAndStaleResolve() throws Exception {
        String thread = startChat();
        String content = message(UUID.randomUUID(), "Chào bạn");
        mvc.perform(post(thread + "/messages").with(user(staff)).contentType(MediaType.APPLICATION_JSON).content(content))
            .andExpect(status().isConflict());
        assign(thread, staff, "CLAIM", 0).andExpect(status().isOk());
        assign(thread, otherStaff, "TAKEOVER", 1).andExpect(status().isForbidden());
        mvc.perform(put(thread + "/read").with(user(otherStaff)).contentType(MediaType.APPLICATION_JSON)
            .content("{\"through\":1}")).andExpect(status().isNoContent());
        assign(thread, staff, "TRANSFER", 1).andExpect(status().isOk());
        String alerts = "/api/support-chat/alerts";
        mvc.perform(get(alerts).with(user(otherStaff))).andExpect(jsonPath("$[0].handoffVersion").value(2));
        mvc.perform(put(thread + "/read").with(user(otherStaff)).contentType(MediaType.APPLICATION_JSON)
            .content("{\"through\":1,\"assignmentVersion\":1}")).andExpect(status().isNoContent());
        mvc.perform(get(alerts).with(user(otherStaff))).andExpect(jsonPath("$[0].handoffVersion").value(2));
        mvc.perform(put(thread + "/read").with(user(otherStaff)).contentType(MediaType.APPLICATION_JSON)
            .content("{\"through\":1,\"assignmentVersion\":2}")).andExpect(status().isNoContent());
        mvc.perform(get(alerts).with(user(otherStaff))).andExpect(jsonPath("$").isEmpty());
        mvc.perform(get(INBOX).param("filter", "MINE").with(user(otherStaff)))
            .andExpect(jsonPath("$.conversations[0].assignedToMe").value(true));
        mvc.perform(post(thread + "/messages").with(user(staff)).contentType(MediaType.APPLICATION_JSON).content(content))
            .andExpect(status().isConflict());
        assign(thread, otherStaff, "RELEASE", 2).andExpect(status().isOk());
        assign(thread, admin, "CLAIM", 3).andExpect(status().isOk());
        db.update("UPDATE support_conversations SET assigned_at = ? WHERE customer_id = ?",
            java.time.OffsetDateTime.now().minusMinutes(6), customer.getId());
        chat.releaseExpiredAssignments();
        mvc.perform(get(thread).with(user(admin))).andExpect(jsonPath("$.status").value("WAITING"));
        assign(thread, staff, "CLAIM", 5).andExpect(status().isOk());
        mvc.perform(post(CUSTOMER + "/messages").with(user(customer)).contentType(MediaType.APPLICATION_JSON).content(content))
            .andExpect(status().isOk());
        assign(thread, staff, "RESOLVE", 6).andExpect(status().isConflict());
    }

    @Test
    void resolveReopenAndNotificationsAreScopedToRecipient() throws Exception {
        String thread = startChat();
        String alerts = "/api/support-chat/alerts";
        mvc.perform(get(alerts).with(user(admin))).andExpect(jsonPath("$[0].senderName").value("Khách thử"));
        mvc.perform(put(thread + "/read").with(user(admin)).contentType(MediaType.APPLICATION_JSON)
            .content("{\"through\":1}")).andExpect(status().isNoContent());
        mvc.perform(get(alerts).with(user(admin))).andExpect(jsonPath("$").isEmpty());
        mvc.perform(get(alerts).with(user(staff))).andExpect(jsonPath("$[0].number").value(1));
        assign(thread, staff, "CLAIM", 0).andExpect(status().isOk());
        mvc.perform(get(alerts).with(user(otherStaff))).andExpect(jsonPath("$").isEmpty());
        assign(thread, staff, "RESOLVE", 1).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("RESOLVED"));
        mvc.perform(post(CUSTOMER + "/messages").with(user(customer)).contentType(MediaType.APPLICATION_JSON)
            .content(message(UUID.randomUUID(), "Còn lịch mai không?"))).andExpect(status().isOk());
        mvc.perform(get(thread).with(user(admin))).andExpect(jsonPath("$.status").value("WAITING"));
        mvc.perform(get(alerts).with(user(admin))).andExpect(jsonPath("$[0].number").value(2));
        assign(thread, staff, "CLAIM", 3).andExpect(status().isOk());
        mvc.perform(post(thread + "/messages").with(user(staff)).contentType(MediaType.APPLICATION_JSON)
            .content(message(UUID.randomUUID(), "Còn ạ"))).andExpect(status().isOk());
        mvc.perform(get(alerts).with(user(admin))).andExpect(jsonPath("$").isEmpty());
        mvc.perform(get(alerts).with(user(customer))).andExpect(jsonPath("$[0].senderName").value("Minh Anh"));
        mvc.perform(put(CUSTOMER + "/read").with(user(customer)).contentType(MediaType.APPLICATION_JSON)
            .content("{\"through\":3}")).andExpect(status().isNoContent());
        mvc.perform(get(alerts).with(user(customer))).andExpect(jsonPath("$").isEmpty());
    }

    @Test
    void recentOrdersAttachmentRespects7DayWindowAndMediaOnlyMessagesWork() throws Exception {
        UUID recentOrderId = UUID.randomUUID();
        UUID oldOrderId = UUID.randomUUID();
        UUID strangerOrderId = UUID.randomUUID();
        UUID strangerId = db.queryForObject("SELECT id FROM users WHERE email = ?", UUID.class, "minhanh@petcare.vn");
        UUID productId = db.queryForObject("SELECT id FROM products ORDER BY code LIMIT 1", UUID.class);
        java.time.LocalDateTime now = java.time.LocalDateTime.now();

        db.update("""
            INSERT INTO orders (id, user_id, order_code, order_type, delivery_method, status,
                customer_name, customer_email, customer_phone, subtotal, total_amount, expires_at, created_at)
            VALUES (?, ?, 'PC-CHAT-RECENT', 'PRODUCT_ONLY', 'HOME_DELIVERY', 'PAID',
                'Khách thử', 'test@example.invalid', '0900000000', 250000, 250000, ?, ?)
            """, recentOrderId, customer.getId(), now.minusDays(2).plusMinutes(5), now.minusDays(2));
        db.update("""
            INSERT INTO order_items (id, order_id, product_id, product_name_snapshot, unit_price_snapshot, quantity)
            VALUES (?, ?, ?, 'Hạt Royal Canin Test', 250000, 1)
            """, UUID.randomUUID(), recentOrderId, productId);

        db.update("""
            INSERT INTO orders (id, user_id, order_code, order_type, delivery_method, status,
                customer_name, customer_email, customer_phone, subtotal, total_amount, expires_at, created_at)
            VALUES (?, ?, 'PC-CHAT-OLD', 'PRODUCT_ONLY', 'HOME_DELIVERY', 'COMPLETED',
                'Khách thử', 'test@example.invalid', '0900000000', 180000, 180000, ?, ?)
            """, oldOrderId, customer.getId(), now.minusDays(9).plusMinutes(5), now.minusDays(9));

        db.update("""
            INSERT INTO orders (id, user_id, order_code, order_type, delivery_method, status,
                customer_name, customer_email, customer_phone, subtotal, total_amount, expires_at, created_at)
            VALUES (?, ?, 'PC-CHAT-OTHER', 'PRODUCT_ONLY', 'HOME_DELIVERY', 'PAID',
                'Khách khác', 'minhanh@petcare.vn', '0900000000', 300000, 300000, ?, ?)
            """, strangerOrderId, strangerId, now.minusDays(1).plusMinutes(5), now.minusDays(1));

        // Only the order within 7 days is returned
        mvc.perform(get(CUSTOMER + "/recent-orders").with(user(customer)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].orderCode").value("PC-CHAT-RECENT"))
            .andExpect(jsonPath("$[0].summaryText").value("Hạt Royal Canin Test"));

        // Attaching >7 days old order is rejected with 400
        mvc.perform(post(CUSTOMER + "/messages").with(user(customer)).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of(
                    "clientMessageId", UUID.randomUUID(),
                    "body", "Kiểm tra đơn cũ",
                    "attachedOrderId", oldOrderId
                ))))
            .andExpect(status().isBadRequest());

        // Attaching another customer's order is rejected with 400
        mvc.perform(post(CUSTOMER + "/messages").with(user(customer)).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of(
                    "clientMessageId", UUID.randomUUID(),
                    "body", "Đơn người khác",
                    "attachedOrderId", strangerOrderId
                ))))
            .andExpect(status().isBadRequest());

        // Attaching recent order + empty text succeeds and hydrates attachedOrder
        mvc.perform(post(CUSTOMER + "/messages").with(user(customer)).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of(
                    "clientMessageId", UUID.randomUUID(),
                    "body", "",
                    "attachedOrderId", recentOrderId
                ))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.attachedOrder.orderCode").value("PC-CHAT-RECENT"))
            .andExpect(jsonPath("$.attachedOrder.totalAmount").value(250000));

        // Media-only message with image & video attachments succeeds and returns preview
        mvc.perform(post(CUSTOMER + "/messages").with(user(customer)).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of(
                    "clientMessageId", UUID.randomUUID(),
                    "body", "",
                    "attachments", java.util.List.of(
                        Map.of(
                            "objectKey", "chat/2026/12/aabbccddeeff-pet-photo.webp",
                            "contentType", "image/webp",
                            "fileName", "pet-photo.webp",
                            "fileSize", 512000
                        ),
                        Map.of(
                            "objectKey", "chat/2026/12/112233445566-pet-clip.mp4",
                            "contentType", "video/mp4",
                            "fileName", "pet-clip.mp4",
                            "fileSize", 4194304
                        )
                    )
                ))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.attachments.length()").value(2))
            .andExpect(jsonPath("$.attachments[0].mediaType").value("IMAGE"))
            .andExpect(jsonPath("$.attachments[1].mediaType").value("VIDEO"));

        // Oversized (>10MB) attachment rejected
        mvc.perform(post(CUSTOMER + "/messages").with(user(customer)).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of(
                    "clientMessageId", UUID.randomUUID(),
                    "body", "Video nặng quá",
                    "attachments", java.util.List.of(
                        Map.of(
                            "objectKey", "chat/2026/12/112233445566-huge.mp4",
                            "contentType", "video/mp4",
                            "fileName", "huge.mp4",
                            "fileSize", 11 * 1024 * 1024
                        )
                    )
                ))))
            .andExpect(status().isBadRequest());

        // Conversation preview reflects media fallback when last message has empty body
        mvc.perform(get(CUSTOMER).with(user(customer)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.conversation.lastMessageBody").value("[2 ảnh/video]"));
    }

    private String conversationId() throws Exception {
        return json.readTree(mvc.perform(get(CUSTOMER).with(user(customer))).andReturn().getResponse().getContentAsByteArray())
            .path("conversation").path("id").asText();
    }

    private String message(UUID clientId, String body) throws Exception {
        return json.writeValueAsString(Map.of("body", body, "clientMessageId", clientId));
    }

    private UserPrincipal makeUser(String name, String role, UUID branch) {
        UUID id = UUID.randomUUID();
        String email = id + "@example.invalid";
        String ref = id.toString();
        db.update("""
            INSERT INTO users (id, full_name, email, phone, password_hash, role, referral_code, branch_id, created_at)
            VALUES (?, ?, ?, '0000000000', 'test-only', ?, ?, ?, CURRENT_TIMESTAMP)
            """, id, name, email, role, ref, branch);
        return new UserPrincipal(id, name, email, "0000000000", "test-only", role, ref, branch);
    }
}
