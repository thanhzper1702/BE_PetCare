package com.petcare.o2o.module.admin;

import com.petcare.o2o.module.booking.Booking;
import com.petcare.o2o.module.order.OrderDtos.OrderBookingDto;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Keep report totals and the corresponding order list on the same scope. */
final class AnalyticsOrderFilters {
    static final String UNASSIGNED_BRANCH = "UNASSIGNED";

    static String reportingBranch(UUID pickupBranchId, List<Booking> bookings) {
        if (pickupBranchId != null) return pickupBranchId.toString();
        return bookings.stream()
            .min(Comparator.comparing(Booking::getBookingDate)
                .thenComparing(Booking::getStartTime)
                .thenComparing(b -> b.getId().toString()))
            .map(b -> b.getBranchId().toString())
            .orElse(UNASSIGNED_BRANCH);
    }

    static String reportingBranchForOrderDto(UUID pickupBranchId, List<OrderBookingDto> bookings) {
        if (pickupBranchId != null) return pickupBranchId.toString();
        return bookings.stream()
            .min(Comparator.comparing(OrderBookingDto::bookingDate)
                .thenComparing(OrderBookingDto::startTime)
                .thenComparing(OrderBookingDto::bookingId))
            .map(OrderBookingDto::branchId)
            .orElse(UNASSIGNED_BRANCH);
    }

    private AnalyticsOrderFilters() {}

    static String normalizeUtm(String source) {
        return source == null || source.isBlank() ? "direct" : source.trim().toLowerCase(Locale.ROOT);
    }

    static boolean includesBooking(String orderStatus, String bookingStatus) {
        // Payment failure and full cancellation release every slot. Preserve the
        // original category for incident counts, but exclude individually dropped bookings.
        return !"CANCELLED".equals(bookingStatus) || "FAILED".equals(orderStatus) || "CANCELLED".equals(orderStatus);
    }

    static boolean matchesSegment(String segment, String orderType, boolean hasProducts, boolean hasBookings) {
        if (segment == null || segment.isBlank() || "ALL".equalsIgnoreCase(segment)) return true;
        boolean mixed = !hasProducts && !hasBookings && "MIXED_CROSS_SELL".equals(orderType);
        boolean product = hasProducts || mixed || "PRODUCT_ONLY".equals(orderType);
        boolean booking = hasBookings || mixed || "BOOKING_ONLY".equals(orderType);
        return switch (segment.trim().toUpperCase(Locale.ROOT)) {
            case "CROSS_SELL" -> product && booking;
            case "BOOKING_ONLY" -> booking && !product;
            case "PRODUCT_ONLY" -> product && !booking;
            default -> true;
        };
    }
}
