package com.petcare.o2o.module.admin;

import com.petcare.o2o.module.booking.Booking;
import com.petcare.o2o.module.catalog.PetService;
import com.petcare.o2o.module.catalog.Product;
import com.petcare.o2o.module.order.Order;
import com.petcare.o2o.module.order.OrderItem;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** One allocation per order for the entire report, before applying a category filter. */
final class AnalyticsRevenue {
    record Split(BigDecimal total, BigDecimal productRevenue, BigDecimal serviceRevenue) {}
    private record Line(UUID id, String category, boolean product, BigDecimal gross) {}

    private final Map<UUID, BigDecimal> products = new HashMap<>();
    private final Map<UUID, BigDecimal> services = new HashMap<>();
    private final Map<UUID, Split> splits = new HashMap<>();

    AnalyticsRevenue(List<Order> orders, String category,
                     Map<UUID, List<OrderItem>> items, Map<UUID, List<Booking>> bookings,
                     Map<UUID, Product> productMap, Map<UUID, PetService> serviceMap) {
        for (Order order : orders) {
            List<Line> lines = new ArrayList<>();
            for (OrderItem item : items.getOrDefault(order.getId(), List.of())) {
                Product product = productMap.get(item.getProductId());
                lines.add(new Line(item.getId(), product == null ? null : product.getCategory(), true,
                    item.getUnitPriceSnapshot().multiply(BigDecimal.valueOf(item.getQuantity()))));
            }
            for (Booking booking : bookings.getOrDefault(order.getId(), List.of())) {
                if ("CANCELLED".equals(booking.getStatus())) continue;
                PetService service = serviceMap.get(booking.getServiceId());
                lines.add(new Line(booking.getId(), service == null ? null : service.getCategory(), false,
                    booking.getServicePriceSnapshot()));
            }
            splits.put(order.getId(), allocate(lines, category, Objects.requireNonNullElse(order.getTotalAmount(), BigDecimal.ZERO)));
        }
    }

    private Split allocate(List<Line> lines, String category, BigDecimal total) {
        // Allocate discounts and delivery fees in proportion to gross line amounts.
        // Rounding the cumulative amount avoids a remainder or a negative final line.
        lines.sort(Comparator.comparing(Line::product).reversed().thenComparing(Line::id));
        BigDecimal gross = lines.stream().map(Line::gross).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal cumulative = BigDecimal.ZERO;
        BigDecimal allocated = BigDecimal.ZERO;
        BigDecimal product = BigDecimal.ZERO;
        BigDecimal service = BigDecimal.ZERO;
        boolean all = "ALL".equals(category);
        for (Line line : lines) {
            cumulative = cumulative.add(line.gross());
            BigDecimal throughLine = gross.signum() == 0 || cumulative.compareTo(gross) == 0
                ? total : total.multiply(cumulative).divide(gross, 0, RoundingMode.HALF_UP).min(total);
            BigDecimal amount = throughLine.subtract(allocated);
            allocated = throughLine;
            (line.product() ? products : services).put(line.id(), amount);
            if (all || category.equalsIgnoreCase(line.category())) {
                if (line.product()) product = product.add(amount);
                else service = service.add(amount);
            }
        }
        if (all && lines.isEmpty()) product = total;
        return new Split(product.add(service), product, service);
    }

    Split split(Order order) { return splits.get(order.getId()); }
    BigDecimal total(Order order) { return split(order).total(); }
    BigDecimal product(OrderItem item) { return products.getOrDefault(item.getId(), BigDecimal.ZERO); }
    BigDecimal service(Booking booking) { return services.getOrDefault(booking.getId(), BigDecimal.ZERO); }
}
