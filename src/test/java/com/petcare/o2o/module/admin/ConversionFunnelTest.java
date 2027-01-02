package com.petcare.o2o.module.admin;

import static org.assertj.core.api.Assertions.assertThat;

import com.petcare.o2o.module.admin.AdminDtos.FunnelStageDto;
import com.petcare.o2o.module.order.Order;
import com.petcare.o2o.module.tracking.TrackingEvent;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ConversionFunnelTest {

    private final LocalDateTime start = LocalDateTime.of(2026, 6, 1, 9, 0);

    @Test
    void countsOrderedUniqueSessionsWithAcceptedPurchasesOnly() {
        Order paid = order("PC700001", "a", "PAID");
        Order failed = order("PC700002", "b", "FAILED");
        var result = ConversionFunnel.summarize(List.of(
            event("a", "purchase", 5, paid.getOrderCode()),
            event("a", "purchase", 4, paid.getOrderCode()),
            event("a", "begin_checkout", 3, null),
            event("a", "add_to_cart", 2, null),
            event("a", "product_view", 1, null),
            event("a", "page_view", 0, null),
            event("a", "page_view", 0, null),
            event("b", "page_view", 0, null),
            event("b", "service_view", 1, null),
            event("b", "select_timeslot", 2, null),
            event("b", "begin_checkout", 3, null),
            event("b", "purchase", 4, failed.getId().toString()),
            event("b", "purchase", 5, paid.getId().toString()),
            event("c", "service_view", 0, null),
            event("c", "page_view", 1, null),
            event("c", "begin_checkout", 2, null),
            flaggedEvent()
        ), List.of(paid, failed));

        assertThat(result.stages()).extracting(FunnelStageDto::sessions).containsExactly(3, 2, 2, 2, 1);
        assertThat(result.stages().getLast().conversionPct()).isEqualTo(50);
        assertThat(result.stages().getLast().dropOffPct()).isEqualTo(50);
        assertThat(result.overallConversionPct()).isEqualTo(33.3);
    }

    @Test
    void emptyRangeReturnsFiveZeroStages() {
        var result = ConversionFunnel.summarize(List.of(), List.of());

        assertThat(result.stages()).hasSize(5).allSatisfy(stage -> {
            assertThat(stage.sessions()).isZero();
            assertThat(stage.conversionPct()).isZero();
            assertThat(stage.dropOffPct()).isZero();
        });
        assertThat(result.overallConversionPct()).isZero();
    }

    @Test
    void quickBuyCountsOnceForPurchaseRateButDoesNotInventDetailViews() {
        var result = ConversionFunnel.summarize(List.of(
            event("quick", "page_view", 0, null), event("quick", "add_to_cart", 1, null),
            event("quick", "begin_checkout", 2, null), event("browse", "page_view", 0, null)),
            List.of(order("PC760001", "quick", "PAID"), order("PC760002", "quick", "PAID")));
        assertThat(result.overallConversionPct()).isZero();
        assertThat(result.convertedSessions()).isOne();
        assertThat(result.purchaseRatePct()).isEqualTo(50);
    }

    private Order order(String code, String session, String status) {
        Order order = new Order();
        order.setId(UUID.randomUUID());
        order.setOrderCode(code);
        order.setSessionId(session);
        order.setStatus(status);
        return order;
    }

    private TrackingEvent event(String session, String name, int minute, String orderId) {
        TrackingEvent event = new TrackingEvent();
        event.setOccurredAt(start.plusMinutes(minute));
        event.setSessionId(session);
        event.setEventName(name);
        event.setOrderId(orderId);
        return event;
    }

    private TrackingEvent flaggedEvent() {
        TrackingEvent event = event("bot", "page_view", 0, null);
        event.setIsSuspicious(true);
        return event;
    }
}
