package com.petcare.o2o;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.petcare.o2o.module.auth.SecurityAuditLogRepository;
import com.petcare.o2o.module.booking.Booking;
import com.petcare.o2o.module.booking.BookingRepository;
import com.petcare.o2o.module.booking.QrTokenService;
import com.petcare.o2o.module.branch.Branch;
import com.petcare.o2o.module.branch.BranchRepository;
import com.petcare.o2o.module.branch.BranchTimeSlot;
import com.petcare.o2o.module.branch.BranchTimeSlotRepository;
import com.petcare.o2o.module.branch.SlotGeneratorService;
import com.petcare.o2o.module.catalog.Product;
import com.petcare.o2o.module.catalog.ProductRepository;
import com.petcare.o2o.module.order.Order;
import com.petcare.o2o.module.order.OrderExpirationJob;
import com.petcare.o2o.module.order.OrderRepository;
import com.petcare.o2o.module.order.Voucher;
import com.petcare.o2o.module.order.VoucherRepository;
import com.petcare.o2o.module.payment.VnpayService;
import com.petcare.o2o.module.pet.CareReminderRepository;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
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
class CheckoutHoldAndExpirationIntegrationTest {

    @Autowired
    private com.petcare.o2o.module.catalog.FlashSaleService sales;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private BookingRepository bookingRepository;

    @Autowired
    private BranchRepository branchRepository;

    @Autowired
    private BranchTimeSlotRepository slotRepository;

    @Autowired
    private SlotGeneratorService slotGeneratorService;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private VoucherRepository voucherRepository;

    @Autowired
    private CareReminderRepository careReminderRepository;

    @Autowired
    private SecurityAuditLogRepository auditLogRepository;

    @Autowired
    private OrderExpirationJob orderExpirationJob;

    @Autowired
    private VnpayService vnpayService;

    @Autowired
    private QrTokenService qrTokenService;

    private String login(String email) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"email": "%s", "password": "password123"}
                    """.formatted(email)))
            .andExpect(status().isOk())
            .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("accessToken").asText();
    }

    private Map<String, String> buildSignedVnpayParams(String orderCode, long totalVnd, String responseCode, String txnNo) {
        Map<String, String> params = new TreeMap<>();
        params.put("vnp_Amount", String.valueOf(totalVnd * 100));
        params.put("vnp_BankCode", "NCB");
        params.put("vnp_Command", "pay");
        params.put("vnp_OrderInfo", "Thanh toan don hang PetCare " + orderCode);
        params.put("vnp_PayDate", "20261214210000");
        params.put("vnp_ResponseCode", responseCode);
        params.put("vnp_TmnCode", "TESTTMN01");
        params.put("vnp_TransactionNo", txnNo);
        params.put("vnp_TransactionStatus", responseCode);
        params.put("vnp_TxnRef", orderCode);
        params.put("vnp_Version", "2.1.0");
        params.put("vnp_SecureHash", vnpayService.signParamsForTestOrReturn(params));
        return params;
    }

    private MockHttpServletRequestBuilder getWithParams(String path, Map<String, String> params) {
        MockHttpServletRequestBuilder req = get(path);
        for (Map.Entry<String, String> e : params.entrySet()) {
            req.queryParam(e.getKey(), e.getValue());
        }
        return req;
    }

    @Test
    void checkoutImmediateHoldFiveMinuteExpiryRestoreAndLatePaymentConflict() throws Exception {
        String token = login("minhanh@petcare.vn");
        LocalDate date = LocalDate.now().plusDays(3);

        Branch branch = branchRepository.findByCode("br_q1").orElseThrow();
        Product beforeProd = productRepository.findByCode("prod_04").orElseThrow();
        int initialStock = beforeProd.getStockQty();
        int initialFlashSold = sales.active().get(beforeProd.getId()).sold();
        Voucher beforeVoucher = voucherRepository.findByCodeIgnoreCase("COMBO50K").orElseThrow();
        int initialVoucherUsed = beforeVoucher.getUsedCount();

        String checkoutBody = """
            {
              "customerName": "Nguyễn Minh Anh",
              "customerEmail": "minhanh@petcare.vn",
              "customerPhone": "0909123456",
              "deliveryMethod": "HOME_DELIVERY",
              "shippingAddress": "128 Nguyễn Thị Minh Khai, Q.1, TP.HCM",
              "voucherCode": "COMBO50K",
              "productItems": [
                {"productId": "prod_04", "quantity": 2, "isCrossSell": true}
              ],
              "bookingItems": [
                {
                  "serviceId": "srv_spa_basic",
                  "branchId": "br_q1",
                  "bookingDate": "%s",
                  "startTime": "08:30",
                  "endTime": "09:30",
                  "petInfo": {
                    "petName": "Mochi",
                    "petType": "CAT",
                    "weightKg": 4.2,
                    "notes": "Nhát người lạ"
                  }
                }
              ],
              "attribution": {
                "sessionId": "sess-hold-01",
                "utmSource": "google_seo"
              }
            }
            """.formatted(date);

        MvcResult res = mockMvc.perform(post("/api/orders/checkout")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(checkoutBody))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.orderCode").isNotEmpty())
            .andExpect(jsonPath("$.totalAmount").value(427200))
            .andExpect(jsonPath("$.vnpayPaymentUrl").isNotEmpty())
            .andReturn();

        JsonNode json = objectMapper.readTree(res.getResponse().getContentAsString());
        UUID orderId = UUID.fromString(json.get("orderId").asText());
        String orderCode = json.get("orderCode").asText();
        assertThat(json.get("vnpayPaymentUrl").asText()).contains("vnp_SecureHash=");

        // Verify immediate atomic hold right after checkout
        Order heldOrder = orderRepository.findById(orderId).orElseThrow();
        assertThat(heldOrder.getStatus()).isEqualTo("PENDING_PAYMENT");
        assertThat(heldOrder.getExpiresAt()).isAfter(LocalDateTime.now().plusMinutes(4));
        assertThat(heldOrder.getCrossSellDiscount()).isEqualByComparingTo("25800");
        assertThat(heldOrder.getVoucherDiscount()).isEqualByComparingTo("50000");
        assertThat(heldOrder.getShippingFee()).isEqualByComparingTo("25000");

        BranchTimeSlot heldSlot = slotRepository
            .findByBranchIdAndSlotDateAndStartTime(branch.getId(), date, LocalTime.of(8, 30))
            .orElseThrow();
        assertThat(heldSlot.getBookedCount()).isEqualTo(1);

        Product heldProd = productRepository.findById(beforeProd.getId()).orElseThrow();
        assertThat(heldProd.getStockQty()).isEqualTo(initialStock - 2);
        assertThat(sales.active().get(heldProd.getId()).sold()).isEqualTo(initialFlashSold + 2);

        Voucher heldVoucher = voucherRepository.findByCodeIgnoreCase("COMBO50K").orElseThrow();
        assertThat(heldVoucher.getUsedCount()).isEqualTo(initialVoucherUsed + 1);

        // Simulate 5m expiration and invoke scheduler
        heldOrder.setExpiresAt(LocalDateTime.now().minusMinutes(1));
        orderRepository.saveAndFlush(heldOrder);
        orderExpirationJob.cancelExpiredPendingOrders();

        Order expiredOrder = orderRepository.findById(orderId).orElseThrow();
        assertThat(expiredOrder.getStatus()).isEqualTo("CANCELLED");
        assertThat(expiredOrder.getCancelReason()).isEqualTo("EXPIRED_5M_UNPAID");

        Booking expiredBooking = bookingRepository.findByOrderId(orderId).get(0);
        assertThat(expiredBooking.getStatus()).isEqualTo("CANCELLED");

        assertThat(slotRepository.findById(heldSlot.getId()).orElseThrow().getBookedCount()).isEqualTo(0);
        Product restoredProd = productRepository.findById(beforeProd.getId()).orElseThrow();
        assertThat(restoredProd.getStockQty()).isEqualTo(initialStock);
        assertThat(sales.active().get(restoredProd.getId()).sold()).isEqualTo(initialFlashSold);
        assertThat(voucherRepository.findByCodeIgnoreCase("COMBO50K").orElseThrow().getUsedCount())
            .isEqualTo(initialVoucherUsed);

        // Late payment conflict after expiry
        Map<String, String> lateParams = buildSignedVnpayParams(orderCode, 427200L, "00", "14009999");
        mockMvc.perform(getWithParams("/api/payments/vnpay/ipn", lateParams))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.RspCode").value("02"));
        assertThat(orderRepository.findById(orderId).orElseThrow().getStatus()).isEqualTo("CANCELLED");

        mockMvc.perform(getWithParams("/api/payments/vnpay/return", lateParams))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.lateConflict").value(true))
            .andExpect(jsonPath("$.orderStatus").value("CANCELLED"));
    }

    @Test
    void vnpayChecksumFailedPaymentAndHappyPathCheckinPdfQrAndReview(@Autowired org.springframework.jdbc.core.JdbcTemplate db) throws Exception {
        String customerToken = login("minhanh@petcare.vn");
        String staffToken = login("staff@petcare.vn");
        LocalDate dateFail = LocalDate.now().plusDays(4);
        LocalDate datePaid = LocalDate.now().plusDays(5);

        Product initProd = productRepository.findByCode("prod_07").orElseThrow();
        int initialStock = initProd.getStockQty();

        // 1. Order A for bad checksum & failed VNPay release
        MvcResult failCheckout = mockMvc.perform(post("/api/orders/checkout")
                .header("Authorization", "Bearer " + customerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "customerName": "Nguyễn Minh Anh",
                      "customerEmail": "minhanh@petcare.vn",
                      "customerPhone": "0909123456",
                      "deliveryMethod": "PICKUP_AT_BRANCH",
                      "productItems": [{"productId": "prod_07", "quantity": 1}],
                      "bookingItems": [
                        {
                          "serviceId": "srv_spa_basic",
                          "branchId": "br_q1",
                          "bookingDate": "%s",
                          "startTime": "09:30",
                          "endTime": "10:30",
                          "petInfo": {"petName": "Bơ", "petType": "DOG", "weightKg": 6.5}
                        }
                      ]
                    }
                    """.formatted(dateFail)))
            .andExpect(status().isCreated())
            .andReturn();

        JsonNode failJson = objectMapper.readTree(failCheckout.getResponse().getContentAsString());
        UUID failOrderId = UUID.fromString(failJson.get("orderId").asText());
        String failOrderCode = failJson.get("orderCode").asText();
        long failTotal = failJson.get("totalAmount").asLong();

        // Bad checksum -> 97
        Map<String, String> badSigParams = buildSignedVnpayParams(failOrderCode, failTotal, "00", "14001111");
        badSigParams.put("vnp_SecureHash", "0000deadbeefinvalidhash");
        mockMvc.perform(getWithParams("/api/payments/vnpay/ipn", badSigParams))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.RspCode").value("97"));
        assertThat(orderRepository.findById(failOrderId).orElseThrow().getStatus()).isEqualTo("PENDING_PAYMENT");

        // Failed payment code 24 -> 00 ack + FAILED + stock restored
        Map<String, String> failParams = buildSignedVnpayParams(failOrderCode, failTotal, "24", "14001112");
        mockMvc.perform(getWithParams("/api/payments/vnpay/ipn", failParams))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.RspCode").value("00"));
        assertThat(orderRepository.findById(failOrderId).orElseThrow().getStatus()).isEqualTo("FAILED");
        assertThat(productRepository.findById(initProd.getId()).orElseThrow().getStockQty()).isEqualTo(initialStock);

        String source = "campaign-" + UUID.randomUUID();
        String sessionId = "sess-" + UUID.randomUUID();
        mockMvc.perform(post("/api/events/batch").contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"events":[{"eventId":"%s","eventName":"page_view","timestamp":"%s",
                      "sessionId":"%s","utmSource":"%s","pagePath":"/chien-dich/combo-spa-tiet-kiem"}]}
                    """.formatted(UUID.randomUUID(), java.time.Instant.now(), sessionId, source)))
            .andExpect(status().is2xxSuccessful());

        // Order B keeps attribution through a declined amount and a successful payment.
        MvcResult paidCheckout = mockMvc.perform(post("/api/orders/checkout")
                .header("Authorization", "Bearer " + customerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "customerName": "Nguyễn Minh Anh",
                      "customerEmail": "minhanh@petcare.vn",
                      "customerPhone": "0909123456",
                      "deliveryMethod": "PICKUP_AT_BRANCH",
                      "attribution": {"sessionId": "%s", "utmSource": "%s"},
                      "productItems": [{"productId": "prod_07", "quantity": 1}],
                      "bookingItems": [
                        {
                          "serviceId": "srv_spa_basic",
                          "branchId": "br_q1",
                          "bookingDate": "%s",
                          "startTime": "10:30",
                          "endTime": "11:30",
                          "petInfo": {"petName": "Lu", "petType": "DOG", "weightKg": 8.0}
                        }
                      ]
                    }
                    """.formatted(sessionId, source, datePaid)))
            .andExpect(status().isCreated())
            .andReturn();

        JsonNode paidJson = objectMapper.readTree(paidCheckout.getResponse().getContentAsString());
        UUID paidOrderId = UUID.fromString(paidJson.get("orderId").asText());
        String paidOrderCode = paidJson.get("orderCode").asText();
        long paidTotal = paidJson.get("totalAmount").asLong();

        String admin = login("admin@petcare.vn");
        String statusUrl = "/api/admin/orders/" + paidOrderId + "/status";
        for (String next : List.of("PAID", "PROCESSING", "COMPLETED")) {
            mockMvc.perform(patch(statusUrl).header("Authorization", "Bearer " + admin)
                    .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"" + next + "\"}"))
                .andExpect(status().isConflict());
        }
        Map<String, String> wrongAmount = buildSignedVnpayParams(paidOrderCode, paidTotal + 1, "00", "14002222");
        mockMvc.perform(getWithParams("/api/payments/vnpay/ipn", wrongAmount))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.RspCode").value("04"));
        assertThat(orderRepository.findById(paidOrderId).orElseThrow().getStatus()).isEqualTo("PENDING_PAYMENT");

        Map<String, String> okParams = buildSignedVnpayParams(paidOrderCode, paidTotal, "00", "14002222");
        mockMvc.perform(getWithParams("/api/payments/vnpay/ipn", okParams))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.RspCode").value("00"));

        // Idempotent duplicate IPN returns 02
        mockMvc.perform(getWithParams("/api/payments/vnpay/ipn", okParams))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.RspCode").value("02"));

        Order paidOrder = orderRepository.findById(paidOrderId).orElseThrow();
        assertThat(paidOrder.getStatus()).isEqualTo("PAID");
        assertThat(paidOrder.getSessionId()).isEqualTo(sessionId);
        assertThat(paidOrder.getUtmSource()).isEqualTo(source);
        assertThat(paidOrder.getInvoiceSignature()).isNotBlank();

        assertThat(db.queryForObject("select count(*) from tracking_events where event_name='purchase' and order_id=?",
            Integer.class, paidOrderId.toString())).isEqualTo(1);
        MvcResult overview = mockMvc.perform(get("/api/admin/analytics/overview")
                .header("Authorization", "Bearer " + admin)
                .queryParam("periodType", "month")
                .queryParam("anchorDate", LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).toString())
                .queryParam("utmSource", source))
            .andExpect(status().isOk())
            .andReturn();
        JsonNode channels = objectMapper.readTree(overview.getResponse().getContentAsString()).get("utmAttribution");
        assertThat(channels).filteredOn(row -> source.equals(row.path("utmSource").asText()))
            .singleElement().satisfies(row -> {
                assertThat(row.path("orders").asInt()).isEqualTo(1);
                assertThat(row.path("revenue").decimalValue()).isEqualByComparingTo(BigDecimal.valueOf(paidTotal));
                assertThat(row.path("convertedSessions").asInt()).isEqualTo(1);
            });
        mockMvc.perform(patch(statusUrl).header("Authorization", "Bearer " + admin)
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"PROCESSING\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.revenueRecognized").value(true));
        mockMvc.perform(patch("/api/orders/" + paidOrderId + "/cancel")
                .header("Authorization", "Bearer " + customerToken)).andExpect(status().isConflict());
        mockMvc.perform(patch(statusUrl).header("Authorization", "Bearer " + admin)
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"CANCELLED\"}"))
            .andExpect(status().isConflict());
        Booking booking = bookingRepository.findByOrderId(paidOrderId).get(0);
        assertThat(booking.getStatus()).isEqualTo("CONFIRMED");
        assertThat(careReminderRepository.existsByBookingId(booking.getId())).isTrue();

        // QR PNG image valid signature vs invalid signature
        String imgSig = qrTokenService.signQrImageQuery(booking.getId());
        MvcResult qrPngRes = mockMvc.perform(get("/api/qr/" + booking.getId() + ".png?sig=" + imgSig))
            .andExpect(status().isOk())
            .andExpect(content().contentType(MediaType.IMAGE_PNG))
            .andReturn();
        byte[] pngBytes = qrPngRes.getResponse().getContentAsByteArray();
        assertThat(pngBytes.length).isGreaterThan(100);
        assertThat(pngBytes[0]).isEqualTo((byte) 0x89);
        assertThat(pngBytes[1]).isEqualTo((byte) 0x50);

        mockMvc.perform(get("/api/qr/" + booking.getId() + ".png?sig=invalid"))
            .andExpect(status().isForbidden());

        // Invoice PDF endpoint
        MvcResult pdfRes = mockMvc.perform(get("/api/orders/" + paidOrderId + "/invoice.pdf")
                .header("Authorization", "Bearer " + customerToken))
            .andExpect(status().isOk())
            .andExpect(content().contentType(MediaType.APPLICATION_PDF))
            .andReturn();
        String pdfHeader = new String(pdfRes.getResponse().getContentAsByteArray(), 0, 5, StandardCharsets.US_ASCII);
        assertThat(pdfHeader).isEqualTo("%PDF-");

        // Future booking date cannot be checked in early -> 400
        mockMvc.perform(post("/api/bookings/check-in")
                .header("Authorization", "Bearer " + staffToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"qrToken": "%s"}
                    """.formatted(booking.getQrToken())))
            .andExpect(status().isBadRequest());

        // Simulate appointment day arriving (today) with valid re-signed QR token -> succeeds, repeat -> 409
        LocalDate today = LocalDate.now();
        String todaySig = qrTokenService.computeBookingSignature(
            booking.getId(),
            paidOrderCode,
            "br_q1",
            today,
            booking.getStartTime()
        );
        String todayToken = qrTokenService.buildQrToken(
            paidOrderCode,
            "br_q1",
            today,
            booking.getStartTime(),
            todaySig
        );
        booking.setBookingDate(today);
        booking.setQrSignature(todaySig);
        booking.setQrToken(todayToken);
        bookingRepository.saveAndFlush(booking);

        mockMvc.perform(post("/api/bookings/check-in")
                .header("Authorization", "Bearer " + staffToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"qrToken": "%s"}
                    """.formatted(booking.getQrToken())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("CHECKED_IN"))
            .andExpect(jsonPath("$.orderCode").value(paidOrderCode));

        mockMvc.perform(post("/api/bookings/check-in")
                .header("Authorization", "Bearer " + staffToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"qrToken": "%s"}
                    """.formatted(booking.getQrToken())))
            .andExpect(status().isConflict());

        // Tampered qrSignature in DB rejected with 400 and audited
        long auditBefore = auditLogRepository.count();
        booking.setQrSignature("tampered_signature_000000");
        bookingRepository.saveAndFlush(booking);
        mockMvc.perform(post("/api/bookings/check-in")
                .header("Authorization", "Bearer " + staffToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"qrToken": "%s"}
                    """.formatted(booking.getQrToken())))
            .andExpect(status().isBadRequest());
        assertThat(auditLogRepository.count()).isGreaterThan(auditBefore);

        // Payment alone does not unlock a product review, even in an active mixed order.
        mockMvc.perform(post("/api/reviews").header("Authorization", "Bearer " + customerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"targetType":"PRODUCT","targetId":"prod_07","orderId":"%s","rating":5,"comment":"Chưa giao hàng"}
                    """.formatted(paidOrderId)))
            .andExpect(status().isForbidden());
        for (String next : List.of("READY", "DELIVERED")) {
            mockMvc.perform(patch(statusUrl).header("Authorization", "Bearer " + admin)
                    .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"" + next + "\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PROCESSING"));
        }
        // Verified purchase review updates product rating & count
        int reviewsBefore = productRepository.findById(initProd.getId()).orElseThrow().getReviewCount();
        mockMvc.perform(post("/api/reviews")
                .header("Authorization", "Bearer " + customerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "targetType": "PRODUCT",
                      "targetId": "prod_07",
                      "rating": 5,
                      "comment": "Cún nhà mình rất thích, nhai sạch răng rõ rệt!"
                    }
                    """))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.verifiedPurchase").value(true))
            .andExpect(jsonPath("$.rating").value(5));

        Product reviewedProd = productRepository.findById(initProd.getId()).orElseThrow();
        assertThat(reviewedProd.getReviewCount()).isEqualTo(reviewsBefore + 1);
    }

    @Test
    void concurrentCheckoutRaceForLastRemainingSlotAllowsExactlyOneWinner() throws Exception {
        String token = login("minhanh@petcare.vn");
        LocalDate raceDate = LocalDate.now().plusDays(10);
        Branch branch = branchRepository.findByCode("br_q1").orElseThrow();

        BranchTimeSlot slot = slotGeneratorService.ensureSpecificSlot(
            branch.getId(),
            raceDate,
            LocalTime.of(13, 30),
            LocalTime.of(14, 30)
        );
        // Leave exactly 1 remaining spot
        slot.setBookedCount(slot.getMaxCapacity() - 1);
        slotRepository.saveAndFlush(slot);

        int threads = 6;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            final int idx = i;
            Callable<Integer> task = () -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                MvcResult res = mockMvc.perform(post("/api/orders/checkout")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                            {
                              "customerName": "Nguyễn Minh Anh",
                              "customerEmail": "minhanh@petcare.vn",
                              "customerPhone": "0909123456",
                              "deliveryMethod": "PICKUP_AT_BRANCH",
                              "productItems": [],
                              "bookingItems": [
                                {
                                  "serviceId": "srv_spa_basic",
                                  "branchId": "br_q1",
                                  "bookingDate": "%s",
                                  "startTime": "13:30",
                                  "endTime": "14:30",
                                  "petInfo": {"petName": "RacePet%d", "petType": "DOG", "weightKg": 5.0}
                                }
                              ]
                            }
                            """.formatted(raceDate, idx)))
                    .andReturn();
                return res.getResponse().getStatus();
            };
            futures.add(pool.submit(task));
        }

        assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
        start.countDown();

        List<Integer> statuses = new ArrayList<>();
        for (Future<Integer> f : futures) {
            statuses.add(f.get(15, TimeUnit.SECONDS));
        }
        pool.shutdownNow();

        long createdCount = statuses.stream().filter(s -> s == 201).count();
        long conflictCount = statuses.stream().filter(s -> s == 409).count();

        assertThat(createdCount).isEqualTo(1);
        assertThat(conflictCount).isEqualTo(5);

        BranchTimeSlot finalSlot = slotRepository.findById(slot.getId()).orElseThrow();
        assertThat(finalSlot.getBookedCount()).isEqualTo(finalSlot.getMaxCapacity());
    }
}
