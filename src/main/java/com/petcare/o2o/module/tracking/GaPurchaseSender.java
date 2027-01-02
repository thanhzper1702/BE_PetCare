package com.petcare.o2o.module.tracking;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.petcare.o2o.module.order.Order;
import com.petcare.o2o.module.order.OrderItemRepository;
import com.petcare.o2o.module.booking.BookingRepository;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class GaPurchaseSender {
    record Purchase(Order order) {}
    private final OrderItemRepository products;
    private final BookingRepository services;
    private final ObjectMapper json;
    private final String id;
    private final String secret;

    public GaPurchaseSender(OrderItemRepository products, BookingRepository services, ObjectMapper json,
                            @Value("${GA4_MEASUREMENT_ID:}") String id, @Value("${GA4_API_SECRET:}") String secret) {
        this.products = products;
        this.services = services;
        this.json = json;
        this.id = id;
        this.secret = secret;
    }

    @Async
    @TransactionalEventListener
    public void send(Purchase event) {
        if (!id.matches("G-[A-Z0-9]+") || secret.isBlank()) return;
        Order order = event.order();
        try {
            String body = json.writeValueAsString(payload(order));
            URI uri = URI.create("https://www.google-analytics.com/mp/collect?measurement_id=" + id
                + "&api_secret=" + java.net.URLEncoder.encode(secret, java.nio.charset.StandardCharsets.UTF_8));
            var request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(6))
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body)).build();
            int status = Client.HTTP.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
            if (status / 100 != 2) throw new IllegalStateException();
        } catch (Exception failure) {
            if (failure instanceof InterruptedException) Thread.currentThread().interrupt();
            // Exceptions can include the secret query string.
            org.slf4j.LoggerFactory.getLogger(getClass()).warn("GA4 delivery failed for {}", order.getId());
        }
    }

    private static class Client {
        static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    }

    Map<String, Object> payload(Order order) {
        var items = new ArrayList<Map<String, Object>>();
        products.findByOrderId(order.getId()).forEach(p -> items.add(Map.of(
            "item_id", p.getProductId().toString(), "quantity", p.getQuantity(), "price", p.getUnitPriceSnapshot())));
        services.findByOrderId(order.getId()).stream().filter(b -> !"CANCELLED".equals(b.getStatus()))
            .forEach(b -> items.add(Map.of("item_id", b.getServiceId().toString(),
                "quantity", 1, "price", b.getServicePriceSnapshot())));
        var params = new HashMap<String, Object>();
        params.put("transaction_id", order.getId().toString());
        params.put("currency", "VND");
        BigDecimal shipping = Objects.requireNonNullElse(order.getShippingFee(), BigDecimal.ZERO);
        params.put("shipping", shipping);
        params.put("value", order.getTotalAmount().subtract(shipping));
        params.put("items", items);
        if (order.getGaSessionId() != null) params.put("session_id", Long.parseLong(order.getGaSessionId()));
        return Map.of("client_id", order.getGaClientId(), "events", List.of(Map.of("name", "purchase", "params", params)));
    }
}
