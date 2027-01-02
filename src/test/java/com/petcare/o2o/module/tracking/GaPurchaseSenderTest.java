package com.petcare.o2o.module.tracking;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.petcare.o2o.module.order.Order;
import com.petcare.o2o.module.order.OrderItemRepository;
import com.petcare.o2o.module.booking.BookingRepository;
import java.util.UUID;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class GaPurchaseSenderTest {
    @Test
    void checkoutIdAndShippingAreKeptSeparateFromPurchaseValue() {
        var json = new ObjectMapper();
        var sender = new GaPurchaseSender(mock(OrderItemRepository.class), mock(BookingRepository.class), json, "", "");
        var order = new Order();
        order.setId(UUID.randomUUID());
        order.setAnalyticsIds("234.567", "112233");
        order.setTotalAmount(BigDecimal.valueOf(114000));
        order.setShippingFee(BigDecimal.valueOf(25000));
        var body = json.valueToTree(sender.payload(order));
        var params = body.at("/events/0/params");
        assertThat(body.at("/events/0/name").asText()).isEqualTo("purchase");
        assertThat(body.path("client_id").asText()).isEqualTo("234.567");
        assertThat(params.path("transaction_id").asText()).isEqualTo(order.getId().toString());
        assertThat(params.path("shipping").asInt()).isEqualTo(25000);
        assertThat(params.path("value").asInt()).isEqualTo(89000);
        order.setAnalyticsIds("user@example.invalid", "-1");
        assertThat(order.getGaClientId()).isNull();
        assertThat(order.getGaSessionId()).isNull();
    }
}
