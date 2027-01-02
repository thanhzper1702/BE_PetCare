package com.petcare.o2o;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.petcare.o2o.module.auth.SecurityAuditLogRepository;
import com.petcare.o2o.module.order.Order;
import com.petcare.o2o.module.order.OrderRepository;
import com.petcare.o2o.module.payment.VnpayService;
import com.petcare.o2o.module.tracking.TrackingEventRepository;
import java.math.BigDecimal;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class TrackingAndAffiliateIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private TrackingEventRepository trackingEventRepository;

    @Autowired
    private SecurityAuditLogRepository auditLogRepository;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private VnpayService vnpayService;

    private String login(String email, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"email": "%s", "password": "%s"}
                    """.formatted(email, password)))
            .andExpect(status().isOk())
            .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("accessToken").asText();
    }

    @Test
    void rawUrlsNeverReachAnalyticsMetadata() throws Exception {
        String eventId = "evt-" + UUID.randomUUID();
        mockMvc.perform(post("/api/events/batch").contentType(MediaType.APPLICATION_JSON).content("""
            {"events":[{"eventId":"%s","eventName":"page_view","sessionId":"session123",
              "pagePath":"/san-pham?sig=private","metadata":{"search":"?sig=private","category":"FOOD","sig":"private"}}]}
            """.formatted(eventId))).andExpect(status().isAccepted());
        var event = trackingEventRepository.findAll().stream().filter(e -> eventId.equals(e.getEventId())).findFirst().orElseThrow();
        assertThat(event.getPagePath()).isEqualTo("/san-pham");
        assertThat(event.getMetadataJson()).contains("FOOD").doesNotContain("private", "search", "sig");
    }

    @Test
    void trackingBatchAcceptsFrontendTimestampDeduplicatesAndFlagsBurstClicks() throws Exception {
        String eventId1 = "evt-" + UUID.randomUUID();
        String eventIdPurchase = "evt-pur-" + UUID.randomUUID();
        String orderCodeRef = "PC990011";

        // Normal batch with FE "timestamp" alias + duplicate eventId + two client-only purchases ignored
        String normalBatch = """
            {
              "events": [
                {
                  "eventId": "%s",
                  "eventName": "page_view",
                  "timestamp": "2026-12-14T10:00:00Z",
                  "sessionId": "sess-track-1",
                  "pagePath": "/shop",
                  "utmSource": "google_seo",
                  "deviceType": "desktop"
                },
                {
                  "eventId": "%s",
                  "eventName": "page_view",
                  "timestamp": "2026-12-14T10:00:01Z",
                  "sessionId": "sess-track-1",
                  "pagePath": "/shop"
                },
                {
                  "eventId": "%s",
                  "eventName": "purchase",
                  "timestamp": "2026-12-14T10:05:00Z",
                  "sessionId": "sess-track-1",
                  "pagePath": "/checkout",
                  "orderId": "%s",
                  "value": 350000
                },
                {
                  "eventId": "%s",
                  "eventName": "purchase",
                  "timestamp": "2026-12-14T10:05:02Z",
                  "sessionId": "sess-track-1",
                  "pagePath": "/checkout",
                  "orderId": "%s",
                  "value": 350000
                }
              ]
            }
            """.formatted(eventId1, eventId1, eventIdPurchase, orderCodeRef, "evt-pur-dup-" + UUID.randomUUID(), orderCodeRef);

        mockMvc.perform(post("/api/events/batch")
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
                .contentType(MediaType.APPLICATION_JSON)
                .content(normalBatch))
            .andExpect(status().isAccepted())
            .andExpect(jsonPath("$.acceptedCount").value(1))
            .andExpect(jsonPath("$.deduplicatedCount").value(3));

        // Burst affiliate clicks (>= 3 clicks in 60s from same IP) trigger anti-fraud flag & audit log
        String burstIp = "203.0.113.88";
        long auditBefore = auditLogRepository.count();

        String burstPayload = """
            {
              "events": [
                {
                  "eventId": "%s",
                  "eventName": "affiliate_click",
                  "timestamp": "2026-12-14T10:10:00Z",
                  "sessionId": "sess-burst-1",
                  "pagePath": "/?ref=PET_MINH99",
                  "utmSource": "affiliate",
                  "refCode": "PET_MINH99",
                  "deviceType": "mobile"
                },
                {
                  "eventId": "%s",
                  "eventName": "affiliate_click",
                  "timestamp": "2026-12-14T10:10:02Z",
                  "sessionId": "sess-burst-2",
                  "pagePath": "/?ref=PET_MINH99",
                  "utmSource": "affiliate",
                  "refCode": "PET_MINH99",
                  "deviceType": "mobile"
                },
                {
                  "eventId": "%s",
                  "eventName": "affiliate_click",
                  "timestamp": "2026-12-14T10:10:04Z",
                  "sessionId": "sess-burst-3",
                  "pagePath": "/?ref=PET_MINH99",
                  "utmSource": "affiliate",
                  "refCode": "PET_MINH99",
                  "deviceType": "mobile"
                }
              ]
            }
            """.formatted(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());

        mockMvc.perform(post("/api/events/batch")
                .header("X-Forwarded-For", burstIp)
                .header("User-Agent", "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X)")
                .contentType(MediaType.APPLICATION_JSON)
                .content(burstPayload))
            .andExpect(status().isAccepted())
            .andExpect(jsonPath("$.acceptedCount").value(3))
            .andExpect(jsonPath("$.suspiciousCount").value(1));

        assertThat(auditLogRepository.count()).isGreaterThan(auditBefore);
    }

    @Test
    void affiliateSummaryTracksValidReferralsAndBlocksSelfReferralCommission() throws Exception {
        String minhAnhToken = login("minhanh@petcare.vn", "password123");

        // Register a distinct friend buyer
        String friendEmail = "friend_" + System.nanoTime() + "@petcare.vn";
        MvcResult regRes = mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "fullName": "Lê Quốc Bảo",
                      "email": "%s",
                      "phone": "0933444555",
                      "password": "password123"
                    }
                    """.formatted(friendEmail)))
            .andExpect(status().isCreated())
            .andReturn();
        String friendToken = objectMapper.readTree(regRes.getResponse().getContentAsString())
            .get("accessToken").asText();

        // 1 valid click from friend IP before purchase
        mockMvc.perform(post("/api/events/batch")
                .header("X-Forwarded-For", "192.0.2.45")
                .header("User-Agent", "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7)")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "events": [
                        {
                          "eventId": "%s",
                          "eventName": "affiliate_click",
                          "timestamp": "2026-12-14T11:00:00Z",
                          "sessionId": "sess-friend-1",
                          "pagePath": "/?ref=PET_MINH99",
                          "utmSource": "affiliate",
                          "refCode": "PET_MINH99",
                          "deviceType": "desktop"
                        }
                      ]
                    }
                    """.formatted(UUID.randomUUID())))
            .andExpect(status().isAccepted())
            .andExpect(jsonPath("$.suspiciousCount").value(0));

        // Friend checks out using Minh Anh's PET_MINH99 refCode -> commission granted after payment
        MvcResult friendCheckout = mockMvc.perform(post("/api/orders/checkout")
                .header("Authorization", "Bearer " + friendToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "customerName": "Lê Quốc Bảo",
                      "customerEmail": "%s",
                      "customerPhone": "0933444555",
                      "deliveryMethod": "PICKUP_AT_BRANCH",
                      "productItems": [{"productId": "prod_04", "quantity": 1}],
                      "bookingItems": [],
                      "attribution": {
                        "sessionId": "sess-friend-1",
                        "utmSource": "affiliate",
                        "utmMedium": "referral",
                        "refCode": "PET_MINH99"
                      }
                    }
                    """.formatted(friendEmail)))
            .andExpect(status().isCreated())
            .andReturn();

        JsonNode friendJson = objectMapper.readTree(friendCheckout.getResponse().getContentAsString());
        String friendOrderCode = friendJson.get("orderCode").asText();
        long friendTotal = friendJson.get("totalAmount").asLong();

        Map<String, String> vnpParams = new TreeMap<>();
        vnpParams.put("vnp_Amount", String.valueOf(friendTotal * 100));
        vnpParams.put("vnp_BankCode", "NCB");
        vnpParams.put("vnp_Command", "pay");
        vnpParams.put("vnp_OrderInfo", "Thanh toan don hang PetCare " + friendOrderCode);
        vnpParams.put("vnp_PayDate", "20261214211000");
        vnpParams.put("vnp_ResponseCode", "00");
        vnpParams.put("vnp_TmnCode", "TESTTMN01");
        vnpParams.put("vnp_TransactionNo", "14007777");
        vnpParams.put("vnp_TransactionStatus", "00");
        vnpParams.put("vnp_TxnRef", friendOrderCode);
        vnpParams.put("vnp_Version", "2.1.0");
        vnpParams.put("vnp_SecureHash", vnpayService.signParamsForTestOrReturn(vnpParams));

        MockHttpServletRequestBuilder ipnReq = get("/api/payments/vnpay/ipn");
        vnpParams.forEach(ipnReq::queryParam);
        mockMvc.perform(ipnReq)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.RspCode").value("00"));

        // Self-referral check: Minh Anh uses her own PET_MINH99 -> referrerUserId null, commission 0
        MvcResult selfCheckout = mockMvc.perform(post("/api/orders/checkout")
                .header("Authorization", "Bearer " + minhAnhToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "customerName": "Nguyễn Minh Anh",
                      "customerEmail": "minhanh@petcare.vn",
                      "customerPhone": "0909123456",
                      "deliveryMethod": "PICKUP_AT_BRANCH",
                      "productItems": [{"productId": "prod_07", "quantity": 1}],
                      "bookingItems": [],
                      "attribution": {
                        "sessionId": "sess-self-1",
                        "utmSource": "affiliate",
                        "refCode": "PET_MINH99"
                      }
                    }
                    """))
            .andExpect(status().isCreated())
            .andReturn();
        UUID selfOrderId = UUID.fromString(
            objectMapper.readTree(selfCheckout.getResponse().getContentAsString()).get("orderId").asText()
        );
        Order selfOrder = orderRepository.findById(selfOrderId).orElseThrow();
        assertThat(selfOrder.getReferrerUserId()).isNull();
        assertThat(selfOrder.getRefCode()).isNull();
        assertThat(selfOrder.getCommissionAmount()).isEqualByComparingTo(BigDecimal.ZERO);

        // Check Minh Anh's affiliate summary matches FE AffiliateSummary contract
        mockMvc.perform(get("/api/affiliate/summary")
                .header("Authorization", "Bearer " + minhAnhToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.referralCode").value("PET_MINH99"))
            .andExpect(jsonPath("$.referralUrl").value("https://petcare-o2o.vercel.app/?ref=PET_MINH99&utm_source=affiliate&utm_medium=referral"))
            .andExpect(jsonPath("$.commissionRate").value(0.05))
            .andExpect(jsonPath("$.validClicks").isNumber())
            .andExpect(jsonPath("$.convertedOrders").value(1))
            .andExpect(jsonPath("$.estimatedCommission").value(6450))
            .andExpect(jsonPath("$.recentConversions[0].orderCode").value(friendOrderCode));

        assertThat(trackingEventRepository.countByEventNameAndRefCodeAndIsSuspiciousFalse("affiliate_click", "PET_MINH99"))
            .isGreaterThanOrEqualTo(1);
    }
}
