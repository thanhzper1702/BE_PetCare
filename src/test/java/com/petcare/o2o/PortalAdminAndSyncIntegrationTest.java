package com.petcare.o2o;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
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
import com.petcare.o2o.module.booking.Booking;
import com.petcare.o2o.module.booking.BookingRepository;
import com.petcare.o2o.module.booking.QrTokenService;
import com.petcare.o2o.module.notification.EmailService;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PortalAdminAndSyncIntegrationTest {
    @Autowired private JdbcTemplate testDb;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private EmailService emailService;

    @Autowired
    private BookingRepository bookingRepository;

    @Autowired
    private QrTokenService qrTokenService;

    private String login(String email, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password)))
            .andExpect(status().isOk())
            .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("accessToken").asText();
    }

    @Test
    @Transactional
    void dashboardSeparatesServiceDateCustomerHistoryAndSameOrderAccessories(@Autowired jakarta.persistence.EntityManager em) throws Exception {
        testDb.update("""
            INSERT INTO orders(id,user_id,order_code,order_type,delivery_method,status,customer_name,
              customer_email,customer_phone,subtotal,total_amount,expires_at,created_at)
            SELECT random_uuid(),u.id,x.code,'MIXED_CROSS_SELL','PICKUP_AT_BRANCH','COMPLETED','Test',
              u.email,u.phone,100000,100000,x.placed,x.placed FROM users u CROSS JOIN
              (VALUES ('KPI-1',TIMESTAMP '2024-02-28 10:00:00'), ('KPI-2',TIMESTAMP '2024-03-12 09:00:00'),
                ('KPI-3',TIMESTAMP '2024-04-01 09:00:00')) x(code,placed) WHERE u.email='minhanh@petcare.vn'
            """);
        testDb.update("""
            INSERT INTO order_items(id,order_id,product_id,product_name_snapshot,unit_price_snapshot,quantity)
            SELECT random_uuid(),o.id,p.id,p.name,40000,1 FROM orders o JOIN products p
              ON p.id=(SELECT id FROM products WHERE category='ACCESSORY' ORDER BY code LIMIT 1)
              WHERE o.order_code LIKE 'KPI-%'
            """);
        testDb.update("""
            INSERT INTO pets(id,user_id,name,species,weight_kg,created_at)
            SELECT random_uuid(),id,'KPI-Pet','DOG',3,TIMESTAMP '2024-01-01 00:00:00'
            FROM users WHERE email='minhanh@petcare.vn'
            """);
        testDb.update("""
            INSERT INTO branch_time_slots(id,branch_id,slot_date,start_time,end_time,max_capacity)
            SELECT random_uuid(),b.id,DATE '2024-03-12',t.start_at,t.end_at,t.capacity FROM branches b CROSS JOIN
              (VALUES (TIME '11:30:00',TIME '12:30:00',2),(TIME '16:00:00',TIME '17:00:00',8))
              t(start_at,end_at,capacity) WHERE b.code='br_q1'
            """);
        testDb.update("""
            INSERT INTO bookings(id,order_id,branch_id,slot_id,service_id,pet_id,booking_date,start_time,end_time,
              pet_name_snapshot,service_price_snapshot,status,qr_token,qr_signature)
            SELECT random_uuid(),o.id,t.branch_id,t.id,(SELECT id FROM pet_services ORDER BY code LIMIT 1),p.id,
              t.slot_date,t.start_time,t.end_time,p.name,60000,'COMPLETED',o.order_code,'test'
            FROM orders o JOIN pets p ON p.user_id=o.user_id AND p.name='KPI-Pet'
              JOIN branch_time_slots t ON t.slot_date=DATE '2024-03-12'
              AND t.start_time=CASE WHEN o.order_code='KPI-1' THEN TIME '11:30:00' ELSE TIME '16:00:00' END
              WHERE o.order_code IN ('KPI-1','KPI-2')
            """);
        var admin = user("bi-test").roles("ADMIN");
        mockMvc.perform(get("/api/admin/analytics/overview").with(admin)
                .param("periodType", "DAY").param("anchorDate", "2024-03-12"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.kpis.totalOrders").value(1))
            .andExpect(jsonPath("$.kpis.avgClv").value(200000))
            .andExpect(jsonPath("$.kpis.avgPeriodSpend").value(100000))
            .andExpect(jsonPath("$.kpis.bookingCustomers").value(1))
            .andExpect(jsonPath("$.kpis.accessoryCustomers").value(1))
            .andExpect(jsonPath("$.kpis.crossSellRatePct").value(100.0))
            .andExpect(jsonPath("$.heatmapSlots[0]").value("11:30"))
            .andExpect(jsonPath("$.heatmapSlots[1]").value("16:00"))
            .andExpect(jsonPath("$.kpis.bookedSlots").value(2))
            .andExpect(jsonPath("$.kpis.slotCapacity").value(10))
            .andExpect(jsonPath("$.kpis.avgUtilizationPct").value(20.0));
        testDb.update("update bookings set status='CANCELLED' where qr_token='KPI-2'");
        em.clear(); // JDBC changed the row outside Hibernate's persistence context.
        mockMvc.perform(get("/api/admin/analytics/overview").with(admin)
                .param("periodType", "DAY").param("anchorDate", "2024-03-12"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.kpis.bookingCustomers").value(0))
            .andExpect(jsonPath("$.kpis.accessoryCustomers").value(0))
            .andExpect(jsonPath("$.kpis.bookedSlots").value(1))
            .andExpect(jsonPath("$.kpis.avgUtilizationPct").value(10.0));
    }

    @Test
    @Transactional
    void dashboardUsesSessionsNetAmountsAndTheSameDrilldownFilters(@Autowired JdbcTemplate db,
            @Autowired jakarta.persistence.EntityManager em) throws Exception {
        var admin = user("bi-test").roles("ADMIN");
        db.update("""
            INSERT INTO orders (id,user_id,order_code,order_type,delivery_method,status,customer_name,
                customer_email,customer_phone,subtotal,discount_amount,total_amount,utm_source,session_id,expires_at,created_at,
                payment_method)
            SELECT random_uuid(),u.id,o.code,'PRODUCT_ONLY','SHIP',o.state,'Test','test@example.invalid',
                '0900000000',100000,10000,90000,'Facebook',o.session_id,
                TIMESTAMP '2025-03-11 11:05:00',TIMESTAMP '2025-03-11 11:00:00',
                CASE WHEN o.code='BI-2' THEN 'PAY_AT_STORE' ELSE 'VNPAY' END
            FROM users u CROSS JOIN (VALUES ('BI-1','PAID','a'),('BI-2','COMPLETED','a'),
                ('BI-3','FAILED','b'),('BI-4','CANCELLED','c'),('BI-5','PROCESSING','b')) o(code,state,session_id)
            WHERE u.email='minhanh@petcare.vn'
            """);
        db.update("""
            INSERT INTO order_items(id,order_id,product_id,product_name_snapshot,unit_price_snapshot,quantity)
            SELECT random_uuid(),o.id,p.id,p.name,o.subtotal,1 FROM orders o JOIN products p ON p.id=(
                SELECT id FROM products WHERE category=CASE WHEN o.order_code='BI-4' THEN 'ACCESSORY'
                    ELSE 'FOOD' END ORDER BY code LIMIT 1) WHERE o.order_code LIKE 'BI-%'
            """);
        db.update("""
            INSERT INTO tracking_events(id,event_id,event_name,occurred_at,session_id,page_path,order_id,
                utm_source,device_type,ip_address,is_suspicious)
            SELECT random_uuid(),concat('BI-event-',e.i),e.n,dateadd(minute,e.i,TIMESTAMP '2025-03-11 10:55:00'),
                e.sid,'/','BI-1','facebook','desktop','127.0.0.1',e.i=6
            FROM (VALUES (1,'page_view','a'),(2,'product_view','a'),(3,'add_to_cart','a'),
                (4,'begin_checkout','a'),(5,'purchase','a'),(6,'affiliate_click','a'),
                (7,'page_view','b'),(8,'page_view','c')) e(i,n,sid)
            """);

        // A browsing session can match the category via the item view before an order exists.
        db.update("""
            INSERT INTO tracking_events(id,event_id,event_name,occurred_at,session_id,page_path,entity_type,
                entity_id,utm_source,device_type,ip_address,is_suspicious)
            SELECT random_uuid(),concat('browse-',e.i),e.n,dateadd(minute,e.i,TIMESTAMP '2025-03-11 12:00:00'),
                'visitor','/',CASE WHEN e.i=2 THEN 'PRODUCT' END,
                CASE WHEN e.i=2 THEN (SELECT code FROM products WHERE category='FOOD' ORDER BY code LIMIT 1) END,
                'facebook','desktop','127.0.0.1',false
            FROM (VALUES (1,'page_view'),(2,'product_view')) e(i,n)
            """);

        mockMvc.perform(get("/api/admin/analytics/overview").with(admin)
                .param("periodType", "DAY").param("anchorDate", "2025-03-11")
                .param("category", "FOOD").param("utmSource", "facebook").param("segment", "PRODUCT_ONLY"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.kpis.totalOrders").value(4))
            .andExpect(jsonPath("$.kpis.completedOrders").value(1))
            .andExpect(jsonPath("$.kpis.processingOrderValue").value(90000))
            .andExpect(jsonPath("$.fulfillmentSla[11].completedCount").value(1))
            .andExpect(jsonPath("$.fulfillmentSla[11].pendingCount").value(2))
            .andExpect(jsonPath("$.kpis.totalRevenue").value(180000))
            .andExpect(jsonPath("$.revenueSeries[11].revenue").value(180000))
            .andExpect(jsonPath("$.revenueSeries[11].vnpayRevenue").value(90000))
            .andExpect(jsonPath("$.revenueSeries[11].storeRevenue").value(90000))
            .andExpect(jsonPath("$.categoryMix[0].revenue").value(180000))
            .andExpect(jsonPath("$.utmAttribution[0].visits").value(2))
            .andExpect(jsonPath("$.utmAttribution[0].convertedSessions").value(1))
            .andExpect(jsonPath("$.utmAttribution[0].conversionRate").value(50))
            .andExpect(jsonPath("$.funnel.stages[0].sessions").value(2))
            .andExpect(jsonPath("$.funnel.stages[4].sessions").value(1))
            .andExpect(jsonPath("$.safety.blockedClicks").value(1))
            .andExpect(jsonPath("$.safety.monthlyTrend.length()").value(24))
            .andExpect(jsonPath("$.safety.monthlyTrend[11].failedPayments").value(1))
            .andExpect(jsonPath("$.safety.recentAlerts[0].id").value("payment-rate"))
            .andExpect(jsonPath("$.safety.recentAlerts[1].id").value("flagged-clicks"));

        mockMvc.perform(get("/api/admin/orders").with(admin)
                .param("from", "2025-03-11").param("to", "2025-03-11").param("category", "FOOD")
                .param("utmSource", "facebook").param("segment", "PRODUCT_ONLY"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(4))
            .andExpect(jsonPath("$[?(@.revenueRecognized == true)]", org.hamcrest.Matchers.hasSize(2)));

        mockMvc.perform(get("/api/admin/analytics/overview").with(user("viewer").roles("ANALYTICS_VIEWER"))
                .param("periodType", "DAY").param("anchorDate", "2025-03-11").param("category", "FOOD"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.safety.blockedClicks").value(1))
            .andExpect(jsonPath("$.funnel.stages[0].sessions").value(3))
            .andExpect(jsonPath("$.funnel.stages[1].sessions").value(2))
            .andExpect(jsonPath("$.utmAttribution[0].conversionRate").value(33.3))
            .andExpect(jsonPath("$.safety.recentAlerts").isEmpty());

        db.update("""
            INSERT INTO payment_transactions (id,order_id,txn_ref,amount,status,created_at)
            SELECT random_uuid(),id,'BI-TXN',total_amount,'SUCCESS',created_at FROM orders WHERE order_code='BI-5'
            """);
        em.clear(); // Reload the order after recording its payment outside JPA.
        mockMvc.perform(get("/api/admin/analytics/overview").with(admin)
                .param("periodType", "DAY").param("anchorDate", "2025-03-11").param("category", "FOOD"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.kpis.completedOrders").value(1))
            .andExpect(jsonPath("$.kpis.processingOrderValue").value(0))
            .andExpect(jsonPath("$.kpis.totalRevenue").value(270000));
        mockMvc.perform(get("/api/admin/orders").with(admin)
                .param("from", "2025-03-11").param("to", "2025-03-11").param("category", "FOOD"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[?(@.revenueRecognized == true)]", org.hamcrest.Matchers.hasSize(3)));

        db.update("UPDATE orders SET pickup_branch_id = (SELECT id FROM branches WHERE code = 'br_q1') WHERE order_code = 'BI-2'");
        em.clear();
        mockMvc.perform(get("/api/admin/analytics/overview").with(admin)
                .param("periodType", "DAY").param("anchorDate", "2025-03-11").param("category", "FOOD")
                .param("branchId", "UNASSIGNED"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.kpis.totalOrders").value(3))
            .andExpect(jsonPath("$.kpis.totalRevenue").value(180000))
            .andExpect(jsonPath("$.kpis.avgUtilizationPct").value(0))
            .andExpect(jsonPath("$.branchDistribution[0].revenue").value(90000))
            .andExpect(jsonPath("$.branchDistribution[0].sharePct").value(33.3))
            .andExpect(jsonPath("$.branchDistribution[?(@.branchId == 'UNASSIGNED')].revenue",
                org.hamcrest.Matchers.contains(180000.0)))
            .andExpect(jsonPath("$.branchDistribution[?(@.branchId == 'UNASSIGNED')].sharePct",
                org.hamcrest.Matchers.contains(66.7)));
        mockMvc.perform(get("/api/admin/orders").with(admin)
                .param("from", "2025-03-11").param("to", "2025-03-11").param("category", "FOOD")
                .param("branchId", "UNASSIGNED"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(3))
            .andExpect(jsonPath("$[?(@.orderCode == 'BI-2')]", org.hamcrest.Matchers.empty()));

    }

    @Test
    @Transactional
    void monthlyRevenueTargetIsSharedAndOnlyAdminsCanEditIt() throws Exception {
        String url = "/api/admin/analytics/revenue-target";
        var editor = user("editor").roles("ADMIN");
        var other = user("other").roles("ADMIN");
        var viewer = user("viewer").roles("ANALYTICS_VIEWER");
        String value = "{\"monthlyTarget\":30000000}";
        mockMvc.perform(get(url).with(editor)).andExpect(status().isOk())
            .andExpect(jsonPath("$.monthlyTarget").isEmpty());
        mockMvc.perform(put(url).with(editor).contentType(MediaType.APPLICATION_JSON).content(value))
            .andExpect(status().isOk()).andExpect(jsonPath("$.monthlyTarget").value(30000000));
        mockMvc.perform(get(url).with(viewer)).andExpect(status().isOk())
            .andExpect(jsonPath("$.monthlyTarget").value(30000000));
        mockMvc.perform(put(url).with(viewer).contentType(MediaType.APPLICATION_JSON).content(value))
            .andExpect(status().isForbidden());
        mockMvc.perform(delete(url).with(viewer)).andExpect(status().isForbidden());
        mockMvc.perform(get(url).with(user("customer").roles("CUSTOMER"))).andExpect(status().isForbidden());
        for (String invalid : new String[] {"null", "0", "-1", "1.25", "100000000000000"}) {
            mockMvc.perform(put(url).with(editor).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"monthlyTarget\":" + invalid + "}")).andExpect(status().isBadRequest());
        }
        mockMvc.perform(get(url).with(other)).andExpect(status().isOk())
            .andExpect(jsonPath("$.monthlyTarget").value(30000000));
        mockMvc.perform(delete(url).with(other)).andExpect(status().isOk());
        mockMvc.perform(get(url).with(editor)).andExpect(status().isOk())
            .andExpect(jsonPath("$.monthlyTarget").isEmpty());
    }

    @Test
    void analyticsViewerCanReadDashboardButCannotManageData() throws Exception {
        var viewer = user("sv3-viewer").roles("ANALYTICS_VIEWER");
        mockMvc.perform(get("/api/admin/analytics/overview").with(viewer))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.funnel.stages").isArray())
            .andExpect(jsonPath("$.safety.recentAlerts").isEmpty());

        mockMvc.perform(get("/api/admin/orders").with(viewer))
            .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/admin/events").with(viewer))
            .andExpect(status().isForbidden());
        mockMvc.perform(put("/api/auth/password").with(viewer))
            .andExpect(status().isForbidden());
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
                  "startTime": "13:30",
                  "endTime": "14:30",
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
        String payAtStoreReturnUrl = coJson.get("vnpayPaymentUrl").asText();
        String returnSig = payAtStoreReturnUrl.substring(payAtStoreReturnUrl.indexOf("sig=") + 4);

        // Unsigned unauthenticated PAY_AT_STORE return is rejected (prevents IDOR)
        mockMvc.perform(get("/api/payments/vnpay/return")
                .param("method", "PAY_AT_STORE")
                .param("vnp_ResponseCode", "00")
                .param("vnp_TxnRef", orderCode)
                .param("orderId", orderId))
            .andExpect(status().isForbidden());

        // Signed PAY_AT_STORE return endpoint succeeds
        mockMvc.perform(get("/api/payments/vnpay/return")
                .param("method", "PAY_AT_STORE")
                .param("vnp_ResponseCode", "00")
                .param("vnp_TxnRef", orderCode)
                .param("orderId", orderId)
                .param("sig", returnSig))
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
            .andExpect(jsonPath("$.monthlyTrend[0].avgOrderValue").exists())
            .andExpect(jsonPath("$.utmAttribution[0].visits").exists())
            .andExpect(jsonPath("$.heatmapCells").isArray())
            .andExpect(jsonPath("$.heatmapSlots").isArray())
            .andExpect(jsonPath("$.crossSell[0].revenue").exists())
            .andExpect(jsonPath("$.clvSegments[0].tier").value("Mới (1 đơn)"))
            .andExpect(jsonPath("$.clvSegments[0].totalRevenue").exists())
            .andExpect(jsonPath("$.safety.monthlyTrend[0].monthKey").exists())
            .andExpect(jsonPath("$.safety.monthlyTrend[0].authAlerts").exists())
            .andExpect(jsonPath("$.funnel.stages.length()").value(5))
            .andExpect(jsonPath("$.funnel.stages[0].key").value("visit"))
            .andExpect(jsonPath("$.funnel.stages[4].key").value("purchase"))
            .andExpect(jsonPath("$.funnel.overallConversionPct").isNumber());

        // Dynamic PeriodType + Granularity + Order drill-down filtering endpoints
        mockMvc.perform(get("/api/admin/analytics/overview")
                .param("periodType", "DAY")
                .param("anchorDate", "2026-12-15")
                .param("groupBy", "HOUR")
                .param("branchId", "ALL")
                .param("utmSource", "ALL")
                .header("Authorization", "Bearer " + adminToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.resolvedPeriodType").value("DAY"))
            .andExpect(jsonPath("$.resolvedGranularity").value("HOUR"))
            .andExpect(jsonPath("$.revenueSeries.length()").value(24));

        mockMvc.perform(get("/api/admin/analytics/overview")
                .param("periodType", "MONTH")
                .param("anchorDate", "2024-02-15")
                .param("groupBy", "DAY")
                .param("branchId", "ALL")
                .param("utmSource", "ALL")
                .header("Authorization", "Bearer " + adminToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.revenueSeries.length()").value(29));

        mockMvc.perform(get("/api/admin/analytics/overview")
                .param("periodType", "YEAR")
                .param("anchorDate", "2026-12-15")
                .param("groupBy", "MONTH")
                .param("branchId", "ALL")
                .param("utmSource", "ALL")
                .header("Authorization", "Bearer " + adminToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.revenueSeries.length()").value(12));

        mockMvc.perform(get("/api/admin/orders")
                .param("utmSource", "ALL")
                .param("from", "2026-01-01")
                .param("to", "2026-12-31")
                .param("segment", "ALL")
                .header("Authorization", "Bearer " + adminToken))
            .andExpect(status().isOk());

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

    @Test
    void comboCheckoutAppliesComboPriceAndRejectsMismatchedCombo() throws Exception {
        String token = login("minhanh@petcare.vn", "password123");
        String date1 = LocalDate.now().plusDays(12).toString();
        String date2 = LocalDate.now().plusDays(13).toString();
        String date3 = LocalDate.now().plusDays(14).toString();

        // 1. Exact combo pair: srv_spa_basic (220k) + prod_01 (365k) with combo_spa_poodle (499k)
        mockMvc.perform(post("/api/orders/checkout")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "customerName": "Nguyễn Minh Anh",
                      "customerEmail": "minhanh@petcare.vn",
                      "customerPhone": "0909123456",
                      "deliveryMethod": "PICKUP_AT_BRANCH",
                      "paymentMethod": "PAY_AT_STORE",
                      "productItems": [{"productId": "prod_01", "quantity": 1, "isCrossSell": true, "comboId": "combo_spa_poodle"}],
                      "bookingItems": [
                        {
                          "serviceId": "srv_spa_basic",
                          "branchId": "br_q1",
                          "bookingDate": "%s",
                          "startTime": "08:30",
                          "endTime": "09:30",
                          "petInfo": {"petName": "Mochi", "petType": "DOG", "weightKg": 5.0}
                        }
                      ]
                    }
                    """.formatted(date1)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.totalAmount").value(499000));

        // 2. Combo pair with qty=2: 1st unit gets 86k combo savings, 2nd unit gets 10% (36.5k) -> 950k - 122.5k = 827.5k
        mockMvc.perform(post("/api/orders/checkout")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "customerName": "Nguyễn Minh Anh",
                      "customerEmail": "minhanh@petcare.vn",
                      "customerPhone": "0909123456",
                      "deliveryMethod": "PICKUP_AT_BRANCH",
                      "paymentMethod": "PAY_AT_STORE",
                      "productItems": [{"productId": "prod_01", "quantity": 2, "isCrossSell": true, "comboId": "combo_spa_poodle"}],
                      "bookingItems": [
                        {
                          "serviceId": "srv_spa_basic",
                          "branchId": "br_q1",
                          "bookingDate": "%s",
                          "startTime": "09:30",
                          "endTime": "10:30",
                          "petInfo": {"petName": "Mochi", "petType": "DOG", "weightKg": 5.0}
                        }
                      ]
                    }
                    """.formatted(date2)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.totalAmount").value(827500));

        // 3. Mismatched product (prod_07 = 89k) claiming combo_spa_poodle gets only 10% cross-sell (8.9k) -> 220k + 89k - 8.9k = 300.1k
        mockMvc.perform(post("/api/orders/checkout")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "customerName": "Nguyễn Minh Anh",
                      "customerEmail": "minhanh@petcare.vn",
                      "customerPhone": "0909123456",
                      "deliveryMethod": "PICKUP_AT_BRANCH",
                      "paymentMethod": "PAY_AT_STORE",
                      "productItems": [{"productId": "prod_07", "quantity": 1, "isCrossSell": true, "comboId": "combo_spa_poodle"}],
                      "bookingItems": [
                        {
                          "serviceId": "srv_spa_basic",
                          "branchId": "br_q1",
                          "bookingDate": "%s",
                          "startTime": "10:30",
                          "endTime": "11:30",
                          "petInfo": {"petName": "Mochi", "petType": "DOG", "weightKg": 5.0}
                        }
                      ]
                    }
                    """.formatted(date3)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.totalAmount").value(300100));
    }

    @Test
    void checkinEnforcesStaffBranchAndBookingDateRules() throws Exception {
        String customerToken = login("minhanh@petcare.vn", "password123");
        String staffQ1Token = login("staff@petcare.vn", "password123");
        String adminToken = login("admin@petcare.vn", "password123");
        String bookingDate = LocalDate.now().plusDays(15).toString();

        // Create CONFIRMED PAY_AT_STORE booking at Phú Nhuận (br_pn) while staff@petcare.vn belongs to Quận 1 (br_q1)
        MvcResult res = mockMvc.perform(post("/api/orders/checkout")
                .header("Authorization", "Bearer " + customerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "customerName": "Nguyễn Minh Anh",
                      "customerEmail": "minhanh@petcare.vn",
                      "customerPhone": "0909123456",
                      "deliveryMethod": "PICKUP_AT_BRANCH",
                      "paymentMethod": "PAY_AT_STORE",
                      "bookingItems": [
                        {
                          "serviceId": "srv_cat_groom",
                          "branchId": "br_pn",
                          "bookingDate": "%s",
                          "startTime": "13:30",
                          "endTime": "14:30",
                          "petInfo": {"petName": "Bông", "petType": "CAT", "weightKg": 4.2}
                        }
                      ]
                    }
                    """.formatted(bookingDate)))
            .andExpect(status().isCreated())
            .andReturn();

        JsonNode json = objectMapper.readTree(res.getResponse().getContentAsString());
        UUID orderId = UUID.fromString(json.get("orderId").asText());
        String orderCode = json.get("orderCode").asText();
        Booking booking = bookingRepository.findByOrderId(orderId).get(0);

        // 1. Staff assigned to br_q1 cannot check in br_pn booking -> 403 Forbidden
        mockMvc.perform(post("/api/bookings/check-in")
                .header("Authorization", "Bearer " + staffQ1Token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"qrToken": "%s"}
                    """.formatted(booking.getQrToken())))
            .andExpect(status().isForbidden());

        // 2. Admin checking in future booking -> 400 Bad Request
        mockMvc.perform(post("/api/bookings/check-in")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"qrToken": "%s"}
                    """.formatted(booking.getQrToken())))
            .andExpect(status().isBadRequest());

        // 3. Past booking date -> 400 Bad Request
        LocalDate yesterday = LocalDate.now().minusDays(1);
        String pastSig = qrTokenService.computeBookingSignature(booking.getId(), orderCode, "br_pn", yesterday, booking.getStartTime());
        booking.setBookingDate(yesterday);
        booking.setQrSignature(pastSig);
        booking.setQrToken(qrTokenService.buildQrToken(orderCode, "br_pn", yesterday, booking.getStartTime(), pastSig));
        bookingRepository.saveAndFlush(booking);

        mockMvc.perform(post("/api/bookings/check-in")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"qrToken": "%s"}
                    """.formatted(booking.getQrToken())))
            .andExpect(status().isBadRequest());

        // 4. Today booking date -> Multi-branch ADMIN succeeds (200 OK), while Q1 staff is still forbidden (403)
        LocalDate today = LocalDate.now();
        String todaySig = qrTokenService.computeBookingSignature(booking.getId(), orderCode, "br_pn", today, booking.getStartTime());
        booking.setBookingDate(today);
        booking.setQrSignature(todaySig);
        booking.setQrToken(qrTokenService.buildQrToken(orderCode, "br_pn", today, booking.getStartTime(), todaySig));
        bookingRepository.saveAndFlush(booking);

        mockMvc.perform(post("/api/bookings/check-in")
                .header("Authorization", "Bearer " + staffQ1Token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"qrToken": "%s"}
                    """.formatted(booking.getQrToken())))
            .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/bookings/check-in")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"qrToken": "%s"}
                    """.formatted(booking.getQrToken())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("CHECKED_IN"));
    }

    @Test
    void adminMarketingEventsListFilterAndClearWork() throws Exception {
        String customerToken = login("minhanh@petcare.vn", "password123");
        String adminToken = login("admin@petcare.vn", "password123");

        // Non-admin denied
        mockMvc.perform(get("/api/admin/events")
                .header("Authorization", "Bearer " + customerToken))
            .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/admin/events")
                .header("Authorization", "Bearer " + customerToken))
            .andExpect(status().isForbidden());

        // Ingest real tracking event via /api/events/batch
        String evtId = "evt_admin_test_" + System.nanoTime();
        mockMvc.perform(post("/api/events/batch")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "events": [
                        {
                          "eventId": "%s",
                          "eventName": "view_item",
                          "sessionId": "sess_admin_marketing",
                          "pagePath": "/san-pham/hat-royal-canin",
                          "entityType": "PRODUCT",
                          "entityId": "prod_01",
                          "utmSource": "tiktok",
                          "utmMedium": "social",
                          "utmCampaign": "combo_spa_thang_12",
                          "deviceType": "mobile"
                        }
                      ]
                    }
                    """.formatted(evtId)))
            .andExpect(status().isAccepted());

        // Admin reads filtered tracking events from DB
        mockMvc.perform(get("/api/admin/events")
                .param("eventName", "view_item")
                .param("utmSource", "tiktok")
                .header("Authorization", "Bearer " + adminToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].eventId").value(evtId))
            .andExpect(jsonPath("$[0].utmSource").value("tiktok"))
            .andExpect(jsonPath("$[0].deviceType").value("mobile"));

        // Admin clears tracking events in DB
        mockMvc.perform(delete("/api/admin/events")
                .header("Authorization", "Bearer " + adminToken))
            .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/admin/events")
                .header("Authorization", "Bearer " + adminToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void vaccineReminderNotificationSyncNewsletterAndCompletedReviewWork() throws Exception {
        String customerToken = login("minhanh@petcare.vn", "password123");
        String adminToken = login("admin@petcare.vn", "password123");

        // 1. Pet with vaccine due in 15 days auto-generates 1 deduped in-app VACCINE notification
        String dueLastVaccine = LocalDate.now().minusYears(1).plusDays(15).toString();
        MvcResult petRes = mockMvc.perform(post("/api/pets")
                .header("Authorization", "Bearer " + customerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "name": "Cà Phê",
                      "petType": "DOG",
                      "breed": "Corgi",
                      "weightKg": 9.5,
                      "lastVaccineDate": "%s",
                      "notes": "Nhắc tiêm định kỳ"
                    }
                    """.formatted(dueLastVaccine)))
            .andExpect(status().isCreated())
            .andReturn();
        String petId = objectMapper.readTree(petRes.getResponse().getContentAsString()).get("id").asText();

        MvcResult notif1 = mockMvc.perform(get("/api/notifications")
                .header("Authorization", "Bearer " + customerToken))
            .andExpect(status().isOk())
            .andReturn();
        JsonNode list1 = objectMapper.readTree(notif1.getResponse().getContentAsString());
        long vaccineCount1 = 0;
        for (JsonNode n : list1) {
            if ("VACCINE".equals(n.get("category").asText()) && n.get("title").asText().contains("Cà Phê")) {
                vaccineCount1++;
            }
        }
        assertThat(vaccineCount1).isEqualTo(1);

        // Calling GET /api/notifications again does NOT duplicate the reminder
        MvcResult notif2 = mockMvc.perform(get("/api/notifications")
                .header("Authorization", "Bearer " + customerToken))
            .andExpect(status().isOk())
            .andReturn();
        long vaccineCount2 = 0;
        for (JsonNode n : objectMapper.readTree(notif2.getResponse().getContentAsString())) {
            if ("VACCINE".equals(n.get("category").asText()) && n.get("title").asText().contains("Cà Phê")) {
                vaccineCount2++;
            }
        }
        assertThat(vaccineCount2).isEqualTo(1);

        mockMvc.perform(delete("/api/pets/" + petId)
                .header("Authorization", "Bearer " + customerToken))
            .andExpect(status().isNoContent());

        // 2. Public newsletter subscribe: new -> 201, duplicate -> 200 alreadySubscribed=true, invalid -> 400
        String subEmail = "reader_" + System.nanoTime() + "@petcare.vn";
        mockMvc.perform(post("/api/newsletter/subscribe")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"email": "%s", "source": "footer"}
                    """.formatted(subEmail)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.subscribed").value(true))
            .andExpect(jsonPath("$.alreadySubscribed").value(false));

        mockMvc.perform(post("/api/newsletter/subscribe")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"email": "%s", "source": "footer"}
                    """.formatted(subEmail.toUpperCase())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.subscribed").value(true))
            .andExpect(jsonPath("$.alreadySubscribed").value(true));

        mockMvc.perform(post("/api/newsletter/subscribe")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\": \"not-an-email\"}"))
            .andExpect(status().isBadRequest());

        // 3. COMPLETED PAY_AT_STORE service order qualifies for verifiedPurchase=true review
        String dateStr = LocalDate.now().plusDays(16).toString();
        MvcResult ordRes = mockMvc.perform(post("/api/orders/checkout")
                .header("Authorization", "Bearer " + customerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "customerName": "Nguyễn Minh Anh",
                      "customerEmail": "minhanh@petcare.vn",
                      "customerPhone": "0909123456",
                      "deliveryMethod": "PICKUP_AT_BRANCH",
                      "paymentMethod": "PAY_AT_STORE",
                      "bookingItems": [
                        {
                          "serviceId": "srv_puppy_first",
                          "branchId": "br_q1",
                          "bookingDate": "%s",
                          "startTime": "15:30",
                          "endTime": "16:30",
                          "petInfo": {"petName": "Sữa", "petType": "DOG", "weightKg": 3.0}
                        }
                      ]
                    }
                    """.formatted(dateStr)))
            .andExpect(status().isCreated())
            .andReturn();
        String completedOrderId = objectMapper.readTree(ordRes.getResponse().getContentAsString()).get("orderId").asText();

        String statusUrl = "/api/admin/orders/" + completedOrderId + "/status";
        mockMvc.perform(patch(statusUrl).header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"COMPLETED\"}"))
            .andExpect(status().isConflict());
        testDb.update("update bookings set status='CHECKED_IN' where order_id=?", UUID.fromString(completedOrderId));
        mockMvc.perform(patch(statusUrl).header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"PAID\"}"))
            .andExpect(status().isOk());
        assertThat(testDb.queryForObject("select count(*) from payment_transactions where order_id=? " +
            "and status='SUCCESS' and not checksum_verified", Integer.class, UUID.fromString(completedOrderId))).isEqualTo(1);
        // Simulate the completed service for this review test. QR is covered separately.
        testDb.update("update bookings set status='COMPLETED' where order_id=?", UUID.fromString(completedOrderId));
        mockMvc.perform(patch("/api/admin/orders/" + completedOrderId + "/status")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\": \"COMPLETED\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("COMPLETED"));

        mockMvc.perform(post("/api/reviews")
                .header("Authorization", "Bearer " + customerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "targetType": "SERVICE",
                      "targetId": "srv_puppy_first",
                      "rating": 5,
                      "comment": "Bác sĩ khám rất nhẹ nhàng, tư vấn lịch tiêm rõ ràng!"
                    }
                    """))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.verifiedPurchase").value(true));
    }

    @Test
    void securityHardeningFlashSaleSlotsTrackingAndErrorHandlingWork() throws Exception {
        String customerToken = login("minhanh@petcare.vn", "password123");
        String adminToken = login("admin@petcare.vn", "password123");

        // 1. GET /api/products?isFlashSale=true returns only Flash Sale products
        MvcResult flashRes = mockMvc.perform(get("/api/products")
                .param("isFlashSale", "true")
                .param("page", "1")
                .param("pageSize", "20"))
            .andExpect(status().isOk())
            .andReturn();
        JsonNode flashItems = objectMapper.readTree(flashRes.getResponse().getContentAsString()).get("items");
        assertThat(flashItems.size()).isGreaterThan(0);
        assertThat(flashItems.size()).isLessThan(44);
        for (JsonNode item : flashItems) {
            assertThat(item.get("isFlashSale").asBoolean()).isTrue();
        }

        // 2. TimeSlotDto exposes isPast boolean
        String tomorrow = LocalDate.now().plusDays(1).toString();
        mockMvc.perform(get("/api/branches/br_q1/slots").param("date", tomorrow))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].isPast").value(false));

        // 3. Checkout rejects non-standard time slot (08:31-09:31) and >30-day advance booking with 400
        mockMvc.perform(post("/api/orders/checkout")
                .header("Authorization", "Bearer " + customerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "customerName": "Nguyễn Minh Anh",
                      "customerEmail": "minhanh@petcare.vn",
                      "customerPhone": "0909123456",
                      "deliveryMethod": "PICKUP_AT_BRANCH",
                      "paymentMethod": "PAY_AT_STORE",
                      "bookingItems": [
                        {
                          "serviceId": "srv_spa_basic",
                          "branchId": "br_q1",
                          "bookingDate": "%s",
                          "startTime": "08:31",
                          "endTime": "09:31",
                          "petInfo": {"petName": "Mochi", "petType": "DOG", "weightKg": 5.0}
                        }
                      ]
                    }
                    """.formatted(tomorrow)))
            .andExpect(status().isBadRequest());

        String tooFar = LocalDate.now().plusDays(35).toString();
        mockMvc.perform(post("/api/orders/checkout")
                .header("Authorization", "Bearer " + customerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "customerName": "Nguyễn Minh Anh",
                      "customerEmail": "minhanh@petcare.vn",
                      "customerPhone": "0909123456",
                      "deliveryMethod": "PICKUP_AT_BRANCH",
                      "paymentMethod": "PAY_AT_STORE",
                      "bookingItems": [
                        {
                          "serviceId": "srv_spa_basic",
                          "branchId": "br_q1",
                          "bookingDate": "%s",
                          "startTime": "08:30",
                          "endTime": "09:30",
                          "petInfo": {"petName": "Mochi", "petType": "DOG", "weightKg": 5.0}
                        }
                      ]
                    }
                    """.formatted(tooFar)))
            .andExpect(status().isBadRequest());

        // 4. Anonymous /api/events/batch ignores spoofed/non-existent userId instead of FK 500
        String spoofEvt = "evt_spoof_" + System.nanoTime();
        mockMvc.perform(post("/api/events/batch")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "events": [
                        {
                          "eventId": "%s",
                          "eventName": "PAGE_VIEW",
                          "sessionId": "sess_spoof",
                          "userId": "00000000-0000-0000-0000-000000000099",
                          "pagePath": "/",
                          "utmSource": "Direct",
                          "deviceType": "desktop"
                        }
                      ]
                    }
                    """.formatted(spoofEvt)))
            .andExpect(status().isAccepted())
            .andExpect(jsonPath("$.acceptedCount").value(1));

        mockMvc.perform(get("/api/admin/events")
                .param("eventName", "page_view")
                .header("Authorization", "Bearer " + adminToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].eventId").value(spoofEvt))
            .andExpect(jsonPath("$[0].userId").isEmpty());

        // 5. Framework errors return 400 / 405 instead of 500
        mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{bad-json"))
            .andExpect(status().isBadRequest());

        mockMvc.perform(delete("/api/combos")
                .header("Authorization", "Bearer " + customerToken))
            .andExpect(status().isMethodNotAllowed());
    }

    @Test
    void adminMediaRbacAndProductObjectKeyPersistenceWork() throws Exception {
        String customerToken = login("minhanh@petcare.vn", "password123");
        String adminToken = login("admin@petcare.vn", "password123");

        String presignBody = """
            {
              "fileName": "hat-royal-canin.webp",
              "contentType": "image/webp",
              "fileSize": 102400,
              "folder": "products"
            }
            """;

        // 1. Unauthenticated -> 401; Customer -> 403
        mockMvc.perform(post("/api/admin/media/presign")
                .contentType(MediaType.APPLICATION_JSON)
                .content(presignBody))
            .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/admin/media/presign")
                .header("Authorization", "Bearer " + customerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(presignBody))
            .andExpect(status().isForbidden());

        // 2. Admin can read R2 config and gets 503 on presign when R2 credentials are empty in test profile
        mockMvc.perform(get("/api/admin/media/config")
                .header("Authorization", "Bearer " + adminToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.r2Enabled").value(false))
            .andExpect(jsonPath("$.maxFileSizeBytes").value(5242880));

        mockMvc.perform(post("/api/admin/media/presign")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(presignBody))
            .andExpect(status().isServiceUnavailable());

        // 3. Admin creates product with Cloudflare R2 Object Key -> stored in DB & returned on public GET /api/products/{slug}
        String r2Key = "products/2026/12/a1b2c3d4e5f6-hat-r2-test.webp";
        MvcResult createdRes = mockMvc.perform(post("/api/admin/products")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "sku": "PC-R2-%d",
                      "name": "Hạt dinh dưỡng R2 Test",
                      "brand": "PetCare R2",
                      "category": "FOOD",
                      "petType": "DOG",
                      "price": 245000,
                      "originalPrice": 290000,
                      "stock": 15,
                      "imageUrl": "%s",
                      "imageObjectKey": "%s",
                      "shortDescription": "Sản phẩm test ảnh Cloudflare R2",
                      "description": "Lưu Object Key trong PostgreSQL và ghép Public Domain ở Frontend",
                      "isFlashSale": false
                    }
                    """.formatted(System.nanoTime(), r2Key, r2Key)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.imageUrl").value(r2Key))
            .andExpect(jsonPath("$.imageObjectKey").value(r2Key))
            .andReturn();

        JsonNode createdJson = objectMapper.readTree(createdRes.getResponse().getContentAsString());
        String productId = createdJson.get("id").asText();
        String productSlug = createdJson.get("slug").asText();

        mockMvc.perform(get("/api/products/" + productSlug))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.imageUrl").value(r2Key))
            .andExpect(jsonPath("$.imageObjectKey").value(r2Key));

        // 4. Rejects wrong-folder or traversal Object Key on product upsert
        mockMvc.perform(post("/api/admin/products")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "sku": "PC-R2-BAD-%d",
                      "name": "Sản phẩm Key sai thư mục",
                      "brand": "PetCare",
                      "category": "FOOD",
                      "petType": "DOG",
                      "price": 150000,
                      "stock": 5,
                      "imageObjectKey": "services/2026/12/a1b2c3d4e5f6-wrong.webp",
                      "shortDescription": "Test sai folder",
                      "description": "Test chặn object key sai thư mục",
                      "isFlashSale": false
                    }
                    """.formatted(System.nanoTime())))
            .andExpect(status().isBadRequest());

        mockMvc.perform(delete("/api/admin/products/" + productId)
                .header("Authorization", "Bearer " + adminToken))
            .andExpect(status().isNoContent());
    }

    @Test
    void verifiedPurchaseReviewCrudAndRatingRecalculationWork() throws Exception {
        String customerToken = login("minhanh@petcare.vn", "password123");
        String staffToken = login("staff@petcare.vn", "password123");
        String adminToken = login("admin@petcare.vn", "password123");

        // 1. GET /api/reviews/me requires auth (401)
        mockMvc.perform(get("/api/reviews/me"))
            .andExpect(status().isUnauthorized());

        // 2. Customer who has NOT purchased prod_03 is blocked with 403 Forbidden
        mockMvc.perform(post("/api/reviews")
                .header("Authorization", "Bearer " + customerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "targetType": "PRODUCT",
                      "targetId": "prod_03",
                      "rating": 5,
                      "comment": "Chưa mua mà cố tình gửi đánh giá"
                    }
                    """))
            .andExpect(status().isForbidden());

        // 3. Create PAY_AT_STORE order (status = PROCESSING, not paid yet) -> still blocked (403)
        MvcResult checkoutRes = mockMvc.perform(post("/api/orders/checkout")
                .header("Authorization", "Bearer " + customerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "customerName": "Nguyễn Minh Anh",
                      "customerEmail": "minhanh@petcare.vn",
                      "customerPhone": "0909123456",
                      "deliveryMethod": "PICKUP_AT_BRANCH",
                      "paymentMethod": "PAY_AT_STORE",
                      "productItems": [{"productId": "prod_03", "quantity": 1}]
                    }
                    """))
            .andExpect(status().isCreated())
            .andReturn();
        String orderId = objectMapper.readTree(checkoutRes.getResponse().getContentAsString())
            .get("orderId").asText();

        mockMvc.perform(post("/api/reviews")
                .header("Authorization", "Bearer " + customerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "targetType": "PRODUCT",
                      "targetId": "prod_03",
                      "orderId": "%s",
                      "rating": 4,
                      "comment": "Đơn đang xử lý chưa thanh toán"
                    }
                    """.formatted(orderId)))
            .andExpect(status().isForbidden());

        // 4. Mark order COMPLETED -> customer can review once (201) & duplicate is rejected (409)
        String statusUrl = "/api/admin/orders/" + orderId + "/status";
        mockMvc.perform(patch(statusUrl).header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"COMPLETED\"}"))
            .andExpect(status().isConflict());
        for (String next : java.util.List.of("PROCESSING", "READY")) {
            mockMvc.perform(patch(statusUrl).header("Authorization", "Bearer " + adminToken)
                    .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"" + next + "\"}"))
                .andExpect(status().isOk());
        }
        mockMvc.perform(patch(statusUrl).header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"PAID\"}"))
            .andExpect(status().isOk());
        assertThat(testDb.queryForObject("select count(*) from payment_transactions where order_id=? " +
            "and status='SUCCESS' and not checksum_verified", Integer.class, UUID.fromString(orderId))).isEqualTo(1);
        mockMvc.perform(patch(statusUrl).header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"COMPLETED\"}"))
            .andExpect(status().isConflict());
        mockMvc.perform(patch(statusUrl).header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"DELIVERED\"}"))
            .andExpect(status().isOk());
        assertThat(testDb.queryForObject("select status from orders where id=?", String.class,
            UUID.fromString(orderId))).isEqualTo("COMPLETED");

        MvcResult revRes = mockMvc.perform(post("/api/reviews")
                .header("Authorization", "Bearer " + customerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "targetType": "PRODUCT",
                      "targetId": "prod_03",
                      "orderId": "%s",
                      "rating": 4,
                      "comment": "Sữa tắm thơm nhẹ, bé không bị ngứa sau khi tắm!"
                    }
                    """.formatted(orderId)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.verifiedPurchase").value(true))
            .andExpect(jsonPath("$.orderId").value(orderId))
            .andExpect(jsonPath("$.rating").value(4))
            .andReturn();
        String reviewId = objectMapper.readTree(revRes.getResponse().getContentAsString())
            .get("id").asText();

        // Duplicate review for same order item -> 409 Conflict
        mockMvc.perform(post("/api/reviews")
                .header("Authorization", "Bearer " + customerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "targetType": "PRODUCT",
                      "targetId": "prod_03",
                      "orderId": "%s",
                      "rating": 5,
                      "comment": "Thử gửi đánh giá trùng trên cùng đơn hàng"
                    }
                    """.formatted(orderId)))
            .andExpect(status().isConflict());

        // Verify product ratingAvg=4.0, reviewCount=1 & GET /api/reviews/me contains it
        MvcResult prodAfterCreate = mockMvc.perform(get("/api/products")
                .param("search", "SOS")
                .param("pageSize", "20"))
            .andExpect(status().isOk())
            .andReturn();
        String prodSlug = null;
        for (JsonNode p : objectMapper.readTree(prodAfterCreate.getResponse().getContentAsString()).get("items")) {
            if ("prod_03".equals(p.get("code").asText())) {
                prodSlug = p.get("slug").asText();
                assertThat(p.get("reviewCount").asInt()).isEqualTo(1);
                assertThat(p.get("ratingAvg").asDouble()).isEqualTo(4.0);
            }
        }
        assertThat(prodSlug).isNotNull();

        mockMvc.perform(get("/api/reviews/me")
                .header("Authorization", "Bearer " + customerToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].id").value(reviewId));

        // 5. Another user cannot edit or delete someone else's review (403)
        mockMvc.perform(put("/api/reviews/" + reviewId)
                .header("Authorization", "Bearer " + staffToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"rating\":1,\"comment\":\"Cố sửa đánh giá người khác\"}"))
            .andExpect(status().isForbidden());

        mockMvc.perform(delete("/api/reviews/" + reviewId)
                .header("Authorization", "Bearer " + staffToken))
            .andExpect(status().isForbidden());

        // 6. Author edits review (4 -> 5 stars) -> product recalculates to 5.0 (1)
        mockMvc.perform(put("/api/reviews/" + reviewId)
                .header("Authorization", "Bearer " + customerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"rating\":5,\"comment\":\"Dùng thêm vài lần thấy lông mượt rõ rệt, rất ưng ý!\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.rating").value(5));

        mockMvc.perform(get("/api/products/" + prodSlug))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.reviewCount").value(1))
            .andExpect(jsonPath("$.ratingAvg").value(5.0));

        // 7. Author deletes review -> product recalculates back to 0.0 (0)
        mockMvc.perform(delete("/api/reviews/" + reviewId)
                .header("Authorization", "Bearer " + customerToken))
            .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/products/" + prodSlug))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.reviewCount").value(0))
            .andExpect(jsonPath("$.ratingAvg").value(0.0));
    }

    @Test
    void adminUserManagementLifecycleAndGuardsWork() throws Exception {
        String adminToken = login("admin@petcare.vn", "password123");
        String staffToken = login("staff@petcare.vn", "password123");
        String customerToken = login("minhanh@petcare.vn", "password123");

        // Non-admin denied
        mockMvc.perform(get("/api/admin/users")
                .header("Authorization", "Bearer " + staffToken))
            .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/admin/users")
                .header("Authorization", "Bearer " + customerToken))
            .andExpect(status().isForbidden());

        // List seeded users & find admin ID + customer ID
        MvcResult listRes = mockMvc.perform(get("/api/admin/users")
                .header("Authorization", "Bearer " + adminToken))
            .andExpect(status().isOk())
            .andReturn();
        JsonNode users = objectMapper.readTree(listRes.getResponse().getContentAsString());
        String adminId = null;
        String customerId = null;
        for (JsonNode u : users) {
            if ("admin@petcare.vn".equals(u.get("email").asText())) adminId = u.get("id").asText();
            if ("minhanh@petcare.vn".equals(u.get("email").asText())) customerId = u.get("id").asText();
        }
        assertThat(adminId).isNotNull();
        assertThat(customerId).isNotNull();

        // STAFF without branchId rejected (400)
        mockMvc.perform(post("/api/admin/users")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "fullName": "Nhân viên thiếu chi nhánh",
                      "email": "nobranch@petcare.vn",
                      "phone": "0901111222",
                      "password": "password123",
                      "role": "STAFF"
                    }
                    """))
            .andExpect(status().isBadRequest());

        // Duplicate email rejected (409)
        mockMvc.perform(post("/api/admin/users")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "fullName": "Trùng email",
                      "email": "staff@petcare.vn",
                      "phone": "0901111222",
                      "password": "password123",
                      "role": "STAFF",
                      "branchId": "br_pn"
                    }
                    """))
            .andExpect(status().isConflict());

        // Create STAFF assigned to Phú Nhuận (br_pn)
        String email = "staff_pn_" + System.nanoTime() + "@petcare.vn";
        MvcResult createRes = mockMvc.perform(post("/api/admin/users")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "fullName": "Lê Ngọc Thảo",
                      "email": "%s",
                      "phone": "0908777666",
                      "password": "staffpass123",
                      "role": "STAFF",
                      "branchId": "br_pn"
                    }
                    """.formatted(email)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.role").value("STAFF"))
            .andExpect(jsonPath("$.branchId").isNotEmpty())
            .andExpect(jsonPath("$.active").value(true))
            .andReturn();
        String newStaffId = objectMapper.readTree(createRes.getResponse().getContentAsString()).get("id").asText();

        // New staff can log in
        login(email, "staffpass123");

        // Update staff password & branch to Thủ Đức (br_td)
        mockMvc.perform(put("/api/admin/users/" + newStaffId)
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "fullName": "Lê Ngọc Thảo (TD)",
                      "phone": "0908777999",
                      "role": "STAFF",
                      "branchId": "br_td",
                      "newPassword": "newpass456",
                      "active": true
                    }
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.fullName").value("Lê Ngọc Thảo (TD)"));

        login(email, "newpass456");

        // Lock user -> blocks login (401)
        mockMvc.perform(patch("/api/admin/users/" + newStaffId)
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"active\": false}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.active").value(false));

        mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s\",\"password\":\"newpass456\"}".formatted(email)))
            .andExpect(status().isUnauthorized());

        // Self-protection: cannot demote, lock or delete self (400)
        mockMvc.perform(put("/api/admin/users/" + adminId)
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "fullName": "Quản trị viên PetCare",
                      "phone": "0909888999",
                      "role": "STAFF",
                      "branchId": "br_q1",
                      "active": true
                    }
                    """))
            .andExpect(status().isBadRequest());

        mockMvc.perform(patch("/api/admin/users/" + adminId)
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"active\": false}"))
            .andExpect(status().isBadRequest());

        mockMvc.perform(delete("/api/admin/users/" + adminId)
                .header("Authorization", "Bearer " + adminToken))
            .andExpect(status().isBadRequest());

        // User with orders cannot be hard-deleted (409 Conflict)
        mockMvc.perform(delete("/api/admin/users/" + customerId)
                .header("Authorization", "Bearer " + adminToken))
            .andExpect(status().isConflict());

        // Clean unused created staff can be deleted (204)
        mockMvc.perform(delete("/api/admin/users/" + newStaffId)
                .header("Authorization", "Bearer " + adminToken))
            .andExpect(status().isNoContent());
    }
}
