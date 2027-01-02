package com.petcare.o2o;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.petcare.o2o.module.booking.Booking;
import com.petcare.o2o.module.booking.BookingRepository;
import com.petcare.o2o.module.booking.QrTokenService;
import com.petcare.o2o.module.order.OrderLifecycleService;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class OrderOperationsIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;
    @Autowired BookingRepository bookings;
    @Autowired QrTokenService qr;
    @Autowired OrderLifecycleService lifecycle;
    private String admin, staff, customer;
    private static final String JSON = "application/json";

    @BeforeEach
    void login() throws Exception {
        admin = token("admin");
        staff = token("staff");
        customer = token("minhanh");
    }

    private String token(String name) throws Exception {
        return "Bearer " + data(mvc.perform(post("/api/auth/login").contentType(JSON)
            .content(json.writeValueAsString(Map.of("email", name + "@petcare.vn", "password", "password123"))))
            .andExpect(status().isOk())).get("accessToken").asText();
    }

    private JsonNode data(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsByteArray());
    }

    private ResultActions checkout(String method, boolean home, boolean booking) throws Exception {
        String body = """
            {"customerName":"Mai","customerEmail":"mai@example.invalid","customerPhone":"0909123456",
            "shippingAddress":"Quận 1","deliveryMethod":"%s","paymentMethod":"%s",
            "productItems":[{"productId":"prod_07","quantity":1}],"bookingItems":%s}
            """.formatted(home ? "HOME_DELIVERY" : "PICKUP_AT_BRANCH", method, booking ? """
            [{"serviceId":"srv_spa_basic","branchId":"br_q1","bookingDate":"%s","startTime":"14:30",
              "endTime":"15:30","petInfo":{"petName":"Kem","petType":"DOG","weightKg":5}}]
            """.formatted(LocalDate.now().plusDays(12)) : "[]");
        return mvc.perform(post("/api/orders/checkout").header("Authorization", customer).contentType(JSON).content(body));
    }

    private ResultActions change(UUID id, String actor, String action, Object... fields) throws Exception {
        var body = json.createObjectNode().put("action", action);
        for (int i = 0; i < fields.length; i += 2) body.put(fields[i].toString(), fields[i + 1].toString());
        return mvc.perform(patch("/api/operations/orders/" + id).header("Authorization", actor)
            .contentType(JSON).content(body.toString()));
    }

    private int stock() {
        return db.queryForObject("select stock_qty from products where code='prod_07'", Integer.class);
    }

    @Test
    @org.springframework.transaction.annotation.Transactional
    void customerCanShareOwnOrderWithoutTextAndReadItBack() throws Exception {
        var order = data(checkout("COD", true, false).andExpect(status().isCreated()));
        String id = order.path("orderId").asText();
        String path = "/api/support-chat/customer/";
        mvc.perform(get(path + "recent-orders").header("Authorization", customer))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].orderId").value(id))
            .andExpect(jsonPath("$[0].shippingAddress").doesNotExist());
        String payload = json.writeValueAsString(Map.of("clientMessageId", UUID.randomUUID(), "attachedOrderId", id));
        mvc.perform(post(path + "messages").header("Authorization", customer).contentType(JSON).content(payload))
            .andExpect(status().isOk()).andExpect(jsonPath("$.attachedOrder.orderId").value(id));
        mvc.perform(get(path + "messages").header("Authorization", customer))
            .andExpect(status().isOk()).andExpect(jsonPath("$.messages[-1].attachedOrder.orderId").value(id));
        var other = mvc.perform(post("/api/auth/register").contentType(JSON).content(json.writeValueAsString(
            Map.of("email", UUID.randomUUID() + "@example.invalid", "fullName", "Test Other",
                   "password", "Test12345!", "phone", "0901212419")))).andExpect(status().isCreated());
        mvc.perform(post(path + "messages").header("Authorization", "Bearer " + data(other).path("accessToken").asText())
            .contentType(JSON).content(payload)).andExpect(status().isBadRequest());
        mvc.perform(patch("/api/orders/" + id + "/cancel").header("Authorization", customer)).andExpect(status().isOk());
    }

    @Test
    void codHasOneCollectionAndReturnRestoresStockOnce() throws Exception {
        int initial = stock();
        JsonNode result = data(checkout("COD", true, false).andExpect(status().isCreated()));
        UUID id = UUID.fromString(result.get("orderId").asText());
        String query = java.net.URI.create(result.get("vnpayPaymentUrl").asText()).getRawQuery();
        mvc.perform(get("/api/payments/vnpay/return?" + query)).andExpect(status().isOk())
            .andExpect(jsonPath("$.order.paymentMethod").value("COD"))
            .andExpect(jsonPath("$.order.revenueRecognized").value(false));
        change(id, customer, "PROCESSING").andExpect(status().isForbidden());
        change(id, staff, "PROCESSING").andExpect(status().isForbidden());
        change(id, admin, "PAID").andExpect(status().isConflict());
        change(id, admin, "PROCESSING").andExpect(status().isOk());
        change(id, admin, "READY").andExpect(status().isConflict());
        change(id, admin, "SHIPPING").andExpect(status().isOk());
        change(id, admin, "DELIVERED").andExpect(status().isConflict());
        mvc.perform(patch("/api/orders/" + id + "/cancel").header("Authorization", customer))
            .andExpect(status().isConflict());
        change(id, admin, "DELIVERY_FAILED", "reason", "Hẹn lại").andExpect(status().isOk())
            .andExpect(jsonPath("$.revenueRecognized").value(false));
        change(id, admin, "RETRY").andExpect(status().isOk());
        change(id, admin, "DELIVER_AND_COLLECT").andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("COMPLETED")).andExpect(jsonPath("$.revenueRecognized").value(true));
        change(id, admin, "DELIVER_AND_COLLECT").andExpect(status().isConflict());
        assertThat(stock()).isEqualTo(initial - 1);
        change(id, admin, "RETURN_RECEIVED", "reason", "Đã trả đủ hàng").andExpect(status().isOk())
            .andExpect(jsonPath("$.refundStatus").value("PENDING")).andExpect(jsonPath("$.revenueRecognized").value(false));
        change(id, admin, "RETURN_RECEIVED", "reason", "Lặp").andExpect(status().isConflict());
        change(id, admin, "REFUNDED", "reason", "PC-01").andExpect(status().isOk())
            .andExpect(jsonPath("$.refundStatus").value("REFUNDED"));
        change(id, admin, "REFUNDED", "reason", "PC-01").andExpect(status().isConflict());
        assertThat(stock()).isEqualTo(initial);
        assertThat(db.queryForObject("select status from payment_transactions where order_id=?", String.class, id))
            .isEqualTo("REFUNDED");
    }

    @Test
    void prepaidDeliveryClosesWithoutSecondCollection() throws Exception {
        checkout("COD", true, true).andExpect(status().isBadRequest());
        checkout("COD", false, false).andExpect(status().isBadRequest());
        JsonNode order = data(checkout("VNPAY", true, false).andExpect(status().isCreated()));
        UUID id = UUID.fromString(order.get("orderId").asText());
        assertThat(lifecycle.confirmOrderPaid(id, order.get("orderCode").asText(), "test", "00", "")).isTrue();
        change(id, admin, "PROCESSING").andExpect(status().isOk());
        change(id, admin, "SHIPPING").andExpect(status().isOk());
        change(id, admin, "DELIVER_AND_COLLECT").andExpect(status().isConflict());
        change(id, admin, "DELIVERED").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("COMPLETED"));
    }

    @Test
    void staffCanFinishMixedOrderOnlyAfterCheckinCashAndBothHandovers() throws Exception {
        JsonNode order = data(checkout("PAY_AT_STORE", false, true).andExpect(status().isCreated()));
        UUID id = UUID.fromString(order.get("orderId").asText());
        Booking visit = bookings.findByOrderId(id).get(0);
        change(id, staff, "PAID").andExpect(status().isConflict());
        change(id, staff, "IN_SERVICE", "bookingId", visit.getId()).andExpect(status().isConflict());
        visit.setBookingDate(LocalDate.now());
        String code = order.get("orderCode").asText();
        String sig = qr.computeBookingSignature(visit.getId(), code, "br_q1", visit.getBookingDate(), visit.getStartTime());
        visit.setQrSignature(sig);
        visit.setQrToken(qr.buildQrToken(code, "br_q1", visit.getBookingDate(), visit.getStartTime(), sig));
        bookings.saveAndFlush(visit);
        mvc.perform(post("/api/bookings/check-in").header("Authorization", staff).contentType(JSON)
            .content(json.writeValueAsString(Map.of("qrToken", visit.getQrToken())))).andExpect(status().isOk());
        change(id, staff, "IN_SERVICE", "bookingId", visit.getId()).andExpect(status().isOk());
        change(id, staff, "COMPLETED", "bookingId", visit.getId()).andExpect(status().isConflict());
        change(id, staff, "READY_FOR_PICKUP", "bookingId", visit.getId()).andExpect(status().isOk());
        change(id, staff, "COMPLETED", "bookingId", visit.getId()).andExpect(status().isConflict());
        change(id, staff, "PROCESSING").andExpect(status().isOk());
        change(id, staff, "READY").andExpect(status().isOk());
        change(id, staff, "DELIVERED").andExpect(status().isConflict());
        change(id, staff, "PAID").andExpect(status().isOk());
        change(id, staff, "PAID").andExpect(status().isConflict());
        change(id, staff, "COMPLETED", "bookingId", visit.getId()).andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("PROCESSING"));
        change(id, staff, "DELIVERED").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("COMPLETED"));
        assertThat(db.queryForObject("select count(*) from payment_transactions where order_id=? and status='SUCCESS'",
            Integer.class, id)).isOne();
    }

    @Test
    void noShowAndRescheduleReleaseEachReservationOnce() throws Exception {
        UUID id = UUID.fromString(data(checkout("PAY_AT_STORE", false, true).andExpect(status().isCreated()))
            .get("orderId").asText());
        Booking visit = bookings.findByOrderId(id).get(0);
        int before = reserved(visit.getSlotId());
        change(id, staff, "NO_SHOW", "bookingId", visit.getId()).andExpect(status().isConflict());
        visit.setBookingDate(LocalDate.now().minusDays(1));
        bookings.saveAndFlush(visit);
        change(id, staff, "NO_SHOW", "bookingId", visit.getId()).andExpect(status().isOk());
        assertThat(reserved(visit.getSlotId())).isEqualTo(before - 1);
        var slots = data(mvc.perform(get("/api/branches/br_q1/slots").param("serviceId", "srv_spa_basic")
            .param("date", LocalDate.now().plusDays(14).toString())).andExpect(status().isOk()));
        UUID next = UUID.fromString(slots.get(0).get("slotId").asText());
        int initial = reserved(next);
        change(id, staff, "RESCHEDULE", "bookingId", visit.getId(), "slotId", next).andExpect(status().isOk());
        assertThat(bookings.findByOrderId(id).get(0).getQrToken()).isNotEqualTo(visit.getQrToken());
        assertThat(reserved(visit.getSlotId())).isEqualTo(before - 1);
        assertThat(reserved(next)).isEqualTo(initial + 1);
        change(id, admin, "CANCELLED", "reason", "Khách hủy").andExpect(status().isOk());
        assertThat(reserved(next)).isEqualTo(initial);
    }

    private int reserved(UUID id) {
        return db.queryForObject("select booked_count from branch_time_slots where id=?", Integer.class, id);
    }
}
