package com.petcare.o2o.module.branch;

import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import java.util.List;

public final class BranchDtos {

    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

    private BranchDtos() {}

    public record BranchDto(
        String id,
        String code,
        String slug,
        String name,
        String district,
        String city,
        String address,
        String phone,
        String openHours,
        double lat,
        double lng,
        String imageUrl,
        List<String> servicesAvailable,
        BigDecimal ratingAvg,
        int reviewCount,
        Double distanceKm
    ) {
        public static BranchDto from(Branch b, Double distanceKm) {
            List<String> serviceIds = b.getServicesAvailable().stream()
                .map(s -> s.getId().toString())
                .toList();
            return new BranchDto(
                b.getId().toString(),
                b.getCode(),
                b.getSlug(),
                b.getName(),
                b.getDistrict(),
                b.getCity(),
                b.getAddress(),
                b.getPhone(),
                b.getOpenHours(),
                b.getLat(),
                b.getLng(),
                b.getImageUrl(),
                serviceIds,
                b.getRatingAvg(),
                b.getReviewCount(),
                distanceKm
            );
        }
    }

    public record TimeSlotDto(
        String slotId,
        String startTime,
        String endTime,
        int capacity,
        int bookedCount,
        boolean available,
        boolean isPast
    ) {
        public static TimeSlotDto from(BranchTimeSlot slot, boolean notInPast) {
            boolean avail = slot.hasAvailableSpot() && notInPast;
            return new TimeSlotDto(
                slot.getId().toString(),
                slot.getStartTime().format(HH_MM),
                slot.getEndTime().format(HH_MM),
                slot.getMaxCapacity(),
                slot.getBookedCount(),
                avail,
                !notInPast
            );
        }
    }
}
