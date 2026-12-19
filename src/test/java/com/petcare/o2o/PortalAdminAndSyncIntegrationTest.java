package com.petcare.o2o;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.petcare.o2o.module.notification.EmailService;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PortalAdminAndSyncIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private EmailService emailService;

    private String login(String email, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password)))
            .andExpect(status().isOk())
            .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("accessToken").asText();
    }

    @Test
    void webpAssetsAndPublicVouchersSyncProperly() throws Exception {
        MvcResult prodRes = mockMvc.perform(get("/api/products").param("pageSize", "200"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items").isArray())
            .andReturn();
        JsonNode items = objectMapper.readTree(prodRes.getResponse().getContentAsString()).get("items");
        assertThat(items.size()).isGreaterThan(12);
        for (JsonNode p : items) {
            String img = p.get("imageUrl").asText();
            assertThat(img).doesNotContain(".jpg");
            if (img.startsWith("/images/")) {
                assertThat(img).endsWith(".webp");
            }
        }

        mockMvc.perform(get("/api/vouchers"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].code").isNotEmpty());
    }

    @Test
    void accountPortalProfilePasswordPetsAndNotificationsWork() throws Exception {
        String email = "portal_" + System.nanoTime() + "@petcare.vn";
        MvcResult regRes = mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "fullName": "Người Dùng Portal",
                      "email": "%s",
                      "phone": "0988777666",
                      "password": "password123"
                    }
                    """.formatted(email)))
            .andExpect(status().isCreated())
            .andReturn();
        String token = objectMapper.readTree(regRes.getResponse().getContentAsString()).get("accessToken").asText();

        mockMvc.perform(put("/api/auth/me")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "fullName": "Nguyễn Minh Tú",
                      "phone": "0911222333",
                      "defaultAddress": "123 Lê Lợi, Q1, TP.HCM",
                      "notifyVaccineEmail": true,
                      "notifyPromoEmail": false
                    }
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.fullName").value("Nguyễn Minh Tú"))
            .andExpect(jsonPath("$.defaultAddress").value("123 Lê Lợi, Q1, TP.HCM"))
            .andExpect(jsonPath("$.notifyPromoEmail").value(false));

        mockMvc.perform(put("/api/auth/password")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"currentPassword\":\"wrong\",\"newPassword\":\"newpass123\"}"))
            .andExpect(status().isBadRequest());

        mockMvc.perform(put("/api/auth/password")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"currentPassword\":\"password123\",\"newPassword\":\"newpass123\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.updated").value(true));

        token = login(email, "newpass123");

        MvcResult petRes = mockMvc.perform(post("/api/pets")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "name": "Bông",
                      "petType": "CAT",
                      "breed": "Anh Lông Ngắn",
                      "weightKg": 4.2,
                      "notes": "Thích pate cá hồi"
                    }
                    """))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.petType").value("CAT"))
            .andExpect(jsonPath("$.breed").value("Anh Lông Ngắn"))
            .andReturn();
        String petId = objectMapper.readTree(petRes.getResponse().getContentAsString()).get("id").asText();

        mockMvc.perform(put("/api/pets/" + petId)
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "name": "Bông Béo",
                      "petType": "CAT",
                      "breed": "British Shorthair",
                      "weightKg": 4.8,
                      "notes": "Đã tiêm mũi nhắc"
                    }
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.name").value("Bông Béo"))
            .andExpect(jsonPath("$.breed").value("British Shorthair"));

        mockMvc.perform(delete("/api/pets/" + petId)
                .header("Authorization", "Bearer " + token))
            .andExpect(status().isNoContent());
    }

    @Test
    void payAtStoreCheckoutSignedInvoiceCancelAndNotificationsWork() throws Exception {
        String token = login("minhanh@petcare.vn", "password123");

        String branchesJson = mockMvc.perform(get("/api/branches")).andReturn().getResponse().getContentAsString();
        JsonNode firstBranch = objectMapper.readTree(branchesJson).get(0);
        String branchId = firstBranch.get("id").asText();
        String serviceId = firstBranch.get("servicesAvailable").get(0).asText();
        String tomorrow = LocalDate.now().plusDays(1).toString();

        String payload = """
            {
              "customerName": "Nguyễn Minh Anh",
              "customerEmail": "minhanh@petcare.vn",
              "customerPhone": "0909123456",
              "deliveryMethod": "PICKUP_AT_BRANCH",
              "pickupBranchId": "%s",
              "paymentMethod": "PAY_AT_STORE",
              "bookingItems": [
                {
                  "serviceId": "%s",
                  "branchId": "%s",
                  "bookingDate": "%s",
                  "startTime": "14:00",
                  "endTime": "15:00",
                  "petInfo": {
                    "petName": "Milo",
                    "petType": "DOG",
                    "weightKg": 6.0,
                    "notes": "Không dị ứng"
                  }
                }
              ]
            }
            """.formatted(branchId, serviceId, branchId, tomorrow);

        MvcResult checkoutRes = mockMvc.perform(post("/api/orders/checkout")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(payload))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.vnpayPaymentUrl").value(org.hamcrest.Matchers.containsString("method=PAY_AT_STORE")))
            .andReturn();
        JsonNode coJson = objectMapper.readTree(checkoutRes.getResponse().getContentAsString());
        String orderId = coJson.get("orderId").asText();
        String orderCode = coJson.get("orderCode").asText();

        // Verify PAY_AT_STORE return endpoint
        mockMvc.perform(get("/api/payments/vnpay/return")
                .param("method", "PAY_AT_STORE")
                .param("vnp_ResponseCode", "00")
                .param("vnp_TxnRef", orderCode)
                .param("orderId", orderId))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.orderStatus").value("PROCESSING"))
            .andExpect(jsonPath("$.order.paymentMethod").value("PAY_AT_STORE"))
            .andExpect(jsonPath("$.order.bookings[0].serviceId").value(serviceId));

        // Fetch order history to inspect signed invoice URL & notifications
        MvcResult myOrdersRes = mockMvc.perform(get("/api/orders/me")
                .header("Authorization", "Bearer " + token))
            .andExpect(status().isOk())
            .andReturn();
        String invoiceUrl = objectMapper.readTree(myOrdersRes.getResponse().getContentAsString())
            .get(0).get("invoicePdfUrl").asText();
        String sig = invoiceUrl.substring(invoiceUrl.indexOf("sig=") + 4);

        // Unsigned without token -> 401
        mockMvc.perform(get("/api/orders/" + orderId + "/invoice.pdf"))
            .andExpect(status().isUnauthorized());

        // Signed without token -> 200 PDF
        mockMvc.perform(get("/api/orders/" + orderId + "/invoice.pdf").param("sig", sig))
            .andExpect(status().isOk())
            .andExpect(content().contentType(MediaType.APPLICATION_PDF));

        // Verify confirmation email embeds inline CID QR PNG, signed invoice URL (?sig=), and PDF attachment
        EmailService.OrderConfirmedEmailPayload emailPayload =
            emailService.buildOrderConfirmedEmailPayload(UUID.fromString(orderId));
        assertThat(emailPayload).isNotNull();
        assertThat(emailPayload.htmlBody()).contains("src=\"cid:qrCheckin\"");
        assertThat(emailPayload.htmlBody()).doesNotContain("/api/qr/");
        assertThat(emailPayload.invoicePdfUrl()).contains("/api/orders/" + orderId + "/invoice.pdf?sig=");
        assertThat(emailPayload.htmlBody()).contains(emailPayload.invoicePdfUrl());
        assertThat(emailPayload.inlineQrPng()).isNotNull();
        assertThat(emailPayload.inlineQrPng().length).isGreaterThan(100);
        assertThat(emailPayload.inlineQrPng()[0]).isEqualTo((byte) 0x89);
        assertThat(emailPayload.inlineQrPng()[1]).isEqualTo((byte) 0x50);
        assertThat(emailPayload.invoicePdfBytes()).isNotNull();
        assertThat(new String(emailPayload.invoicePdfBytes(), 0, 4)).isEqualTo("%PDF");

        String emailSig = emailPayload.invoicePdfUrl().substring(emailPayload.invoicePdfUrl().indexOf("sig=") + 4);
        mockMvc.perform(get("/api/orders/" + orderId + "/invoice.pdf").param("sig", emailSig))
            .andExpect(status().isOk())
            .andExpect(content().contentType(MediaType.APPLICATION_PDF));

        // Notifications created & mark read works
        MvcResult notifRes = mockMvc.perform(get("/api/notifications")
                .header("Authorization", "Bearer " + token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].orderCode").isNotEmpty())
            .andReturn();
        String notifId = objectMapper.readTree(notifRes.getResponse().getContentAsString()).get(0).get("id").asText();

        mockMvc.perform(patch("/api/notifications/" + notifId + "/read")
                .header("Authorization", "Bearer " + token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.isRead").value(true));

        mockMvc.perform(delete("/api/notifications/read")
                .header("Authorization", "Bearer " + token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.deleted").value(org.hamcrest.Matchers.greaterThanOrEqualTo(1)));

        // Customer cancel works on PROCESSING order, and Admin cannot reopen CANCELLED -> PAID (409)
        mockMvc.perform(patch("/api/orders/" + orderId + "/cancel")
                .header("Authorization", "Bearer " + token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("CANCELLED"));

        String adminToken = login("admin@petcare.vn", "password123");
        mockMvc.perform(patch("/api/admin/orders/" + orderId + "/status")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"PAID\"}"))
            .andExpect(status().isConflict());
    }

    @Test
    void adminRbacAnalyticsAndCrudWorkEndToEnd() throws Exception {
        String customerToken = login("minhanh@petcare.vn", "password123");
        mockMvc.perform(get("/api/admin/analytics/overview")
                .header("Authorization", "Bearer " + customerToken))
            .andExpect(status().isForbidden());

        String adminToken = login("admin@petcare.vn", "password123");

        mockMvc.perform(get("/api/admin/analytics/overview")
                .param("range", "180d")
                .param("branchId", "ALL")
                .param("utmSource", "ALL")
                .header("Authorization", "Bearer " + adminToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.kpis").exists())
            .andExpect(jsonPath("$.monthlyTrend").isArray())
            .andExpect(jsonPath("$.utmAttribution").isArray())
            .andExpect(jsonPath("$.heatmapCells").isArray())
            .andExpect(jsonPath("$.heatmapSlots[0]").value("08:30"))
            .andExpect(jsonPath("$.heatmapSlots[8]").value("19:00"))
            .andExpect(jsonPath("$.crossSell").isArray())
            .andExpect(jsonPath("$.clvSegments").isArray())
            .andExpect(jsonPath("$.safety").exists());

        // Create -> Patch -> Delete product
        MvcResult createProd = mockMvc.perform(post("/api/admin/products")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "sku": "PC-TEST-%d",
                      "name": "Thức ăn kiểm thử PetCare",
                      "brand": "PetCare Lab",
                      "category": "FOOD",
                      "petType": "DOG",
                      "price": 150000,
                      "originalPrice": 190000,
                      "stock": 20,
                      "imageUrl": "/images/prod-kibble-dog.webp",
                      "shortDescription": "Mô tả ngắn",
                      "description": "Mô tả chi tiết",
                      "isFlashSale": false
                    }
                    """.formatted(System.nanoTime())))
            .andExpect(status().isCreated())
            .andReturn();
        String newProdId = objectMapper.readTree(createProd.getResponse().getContentAsString()).get("id").asText();

        mockMvc.perform(patch("/api/admin/products/" + newProdId)
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"stockDelta\": 5, \"toggleFlashSale\": true}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.stock").value(25))
            .andExpect(jsonPath("$.isFlashSale").value(true));

        mockMvc.perform(delete("/api/admin/products/" + newProdId)
                .header("Authorization", "Bearer " + adminToken))
            .andExpect(status().isNoContent());

        // Create (YYYY-MM-DD expiresAt) -> Toggle -> Rename + clear expiresAt -> Delete voucher
        String code = "TEST" + (System.nanoTime() % 100000);
        String renamed = code + "R";
        mockMvc.perform(post("/api/admin/vouchers")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "code": "%s",
                      "description": "Giảm thử nghiệm 25k",
                      "minSubtotal": 100000,
                      "discountType": "FLAT",
                      "discountValue": 25000,
                      "active": true,
                      "expiresAt": "2026-12-31"
                    }
                    """.formatted(code)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.code").value(code))
            .andExpect(jsonPath("$.flatDiscount").value(25000));

        mockMvc.perform(patch("/api/admin/vouchers/" + code)
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"toggleActive\": true}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.active").value(false));

        mockMvc.perform(put("/api/admin/vouchers/" + code)
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "code": "%s",
                      "description": "Giảm 12 phần trăm",
                      "minSubtotal": 200000,
                      "discountPercent": 12,
                      "maxDiscount": 80000,
                      "active": true,
                      "expiresAt": ""
                    }
                    """.formatted(renamed)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(renamed))
            .andExpect(jsonPath("$.expiresAt").isEmpty());

        mockMvc.perform(delete("/api/admin/vouchers/" + renamed)
                .header("Authorization", "Bearer " + adminToken))
            .andExpect(status().isNoContent());
    }
}
