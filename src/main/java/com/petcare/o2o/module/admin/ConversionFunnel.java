package com.petcare.o2o.module.admin;

import com.petcare.o2o.module.admin.AdminDtos.FunnelStageDto;
import com.petcare.o2o.module.admin.AdminDtos.ConversionFunnelDto;
import com.petcare.o2o.module.order.Order;
import com.petcare.o2o.module.tracking.TrackingEvent;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

final class ConversionFunnel {

    private static final List<String> STAGES = List.of(
        "visit", "view", "intent", "checkout", "purchase"
    );
    private static final Map<String, Integer> EVENT_STAGE = Map.of(
        "page_view", 0,
        "product_view", 1,
        "service_view", 1,
        "select_timeslot", 2,
        "add_to_cart", 2,
        "click_cross_sell", 2,
        "begin_checkout", 3,
        "purchase", 4
    );

    private ConversionFunnel() {}

    static ConversionFunnelDto summarize(List<TrackingEvent> events, List<Order> orders) {
        Map<String, Order> ordersByReference = orders.stream()
            .filter(Order::recognizesRevenue)
            .flatMap(order -> Stream.of(order.getId().toString(), order.getOrderCode())
                .map(reference -> Map.entry(reference, order)))
            .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
        Map<String, Integer> progress = new HashMap<>();
        int[] totals = new int[STAGES.size()];

        events.stream()
            .filter(event -> !Boolean.TRUE.equals(event.getIsSuspicious()))
            .filter(event -> EVENT_STAGE.containsKey(event.getEventName()))
            .sorted(Comparator.comparing(TrackingEvent::getOccurredAt)
                .thenComparingInt(event -> EVENT_STAGE.get(event.getEventName())))
            .forEach(event -> {
                String session = event.getSessionId();
                int stage = EVENT_STAGE.get(event.getEventName());
                if (session == null || session.isBlank() || progress.getOrDefault(session, 0) != stage) {
                    return;
                }
                if (stage == STAGES.size() - 1 && !matchesOrder(event, ordersByReference)) {
                    return;
                }
                totals[stage]++;
                progress.put(session, stage + 1);
            });

        List<FunnelStageDto> stages = new ArrayList<>();
        for (int index = 0; index < STAGES.size(); index++) {
            int previous = index == 0 ? totals[0] : totals[index - 1];
            stages.add(new FunnelStageDto(
                STAGES.get(index), totals[index], percentage(totals[index], previous),
                percentage(previous - totals[index], previous)
            ));
        }
        // Quick purchases can skip the detail screen. Count each visited session only once.
        int converted = (int) ordersByReference.values().stream().map(Order::getSessionId)
            .filter(progress::containsKey).distinct().count();
        return new ConversionFunnelDto(stages, percentage(totals[STAGES.size() - 1], totals[0]),
            converted, percentage(converted, totals[0]));
    }

    private static boolean matchesOrder(TrackingEvent event, Map<String, Order> ordersByReference) {
        String reference = event.getOrderId();
        if (reference == null || reference.isBlank()) {
            return false;
        }
        Order order = ordersByReference.get(reference);
        return order != null && event.getSessionId().equals(order.getSessionId());
    }

    private static double percentage(int count, int base) {
        return base == 0 ? 0.0 : Math.round(1000.0 * count / base) / 10.0;
    }
}
