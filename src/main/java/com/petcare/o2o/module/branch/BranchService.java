package com.petcare.o2o.module.branch;

import com.petcare.o2o.common.exception.BadRequestException;
import com.petcare.o2o.common.exception.ResourceNotFoundException;
import com.petcare.o2o.module.branch.BranchDtos.BranchDto;
import com.petcare.o2o.module.branch.BranchDtos.TimeSlotDto;
import com.petcare.o2o.module.catalog.CatalogService;
import com.petcare.o2o.module.catalog.PetService;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class BranchService {

    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");
    private static final Pattern CLOSING_TIME_PATTERN = Pattern.compile("-\\s*(\\d{1,2}:\\d{2})");
    private static final LocalTime DEFAULT_CLOSING_TIME = LocalTime.of(21, 0);

    private final BranchRepository branchRepository;
    private final SlotGeneratorService slotGeneratorService;
    private final CatalogService catalogService;

    public BranchService(
        BranchRepository branchRepository,
        SlotGeneratorService slotGeneratorService,
        CatalogService catalogService
    ) {
        this.branchRepository = branchRepository;
        this.slotGeneratorService = slotGeneratorService;
        this.catalogService = catalogService;
    }

    @Transactional(readOnly = true)
    public List<BranchDto> getBranches(Double userLat, Double userLng) {
        List<BranchDto> list = branchRepository.findAllByOrderByCodeAsc().stream()
            .map(b -> BranchDto.from(b, b.distanceToKm(userLat, userLng)))
            .toList();

        if (userLat != null && userLng != null) {
            return list.stream()
                .sorted(Comparator.comparing(dto -> dto.distanceKm() != null ? dto.distanceKm() : Double.MAX_VALUE))
                .toList();
        }
        return list;
    }

    @Transactional(readOnly = true)
    public BranchDto getBranchBySlug(String slug) {
        Branch branch = branchRepository.findBySlug(slug)
            .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy chi nhánh: " + slug));
        return BranchDto.from(branch, null);
    }

    @Transactional
    public List<TimeSlotDto> getTimeSlots(String branchIdOrCode, String serviceIdOrCode, LocalDate date) {
        Branch branch = resolveBranch(branchIdOrCode);
        PetService service = null;
        if (serviceIdOrCode != null && !serviceIdOrCode.isBlank()) {
            service = catalogService.resolveService(serviceIdOrCode);
            if (!branch.offersService(service.getId())) {
                return List.of();
            }
        }
        if (date == null) {
            throw new BadRequestException("Vui lòng chọn ngày đặt lịch (YYYY-MM-DD).");
        }
        List<BranchTimeSlot> slots = slotGeneratorService.ensureSlotsForDate(branch.getId(), date);
        LocalDate today = LocalDate.now();
        LocalTime now = LocalTime.now();
        final PetService selectedService = service;

        return slots.stream()
            .map(slot -> {
                boolean notInPast = date.isAfter(today) || (date.isEqual(today) && slot.getStartTime().isAfter(now));
                boolean fitsBeforeClosing = fitsBeforeClosing(slot.getStartTime(), selectedService, branch.getOpenHours());
                String estimatedEnd = computeEstimatedEndTime(slot.getStartTime(), slot.getEndTime(), selectedService);
                return TimeSlotDto.from(slot, notInPast, fitsBeforeClosing, estimatedEnd);
            })
            .toList();
    }

    public static LocalTime parseClosingTime(String openHours) {
        if (openHours != null && !openHours.isBlank()) {
            Matcher matcher = CLOSING_TIME_PATTERN.matcher(openHours);
            if (matcher.find()) {
                try {
                    String raw = matcher.group(1);
                    if (raw.length() == 4) {
                        raw = "0" + raw;
                    }
                    return LocalTime.parse(raw);
                } catch (DateTimeParseException ignored) {
                    // Fallback to default closing time
                }
            }
        }
        return DEFAULT_CLOSING_TIME;
    }

    public static boolean isOvernightService(PetService service) {
        return service != null
            && ("HOTEL".equalsIgnoreCase(service.getCategory())
                || (service.getDurationMinutes() != null && service.getDurationMinutes() >= 1440));
    }

    public static boolean fitsBeforeClosing(LocalTime startTime, PetService service, String openHours) {
        if (startTime == null || service == null || service.getDurationMinutes() == null || isOvernightService(service)) {
            return true;
        }
        LocalTime closingTime = parseClosingTime(openHours);
        long endSeconds = startTime.toSecondOfDay() + (long) service.getDurationMinutes() * 60L;
        return endSeconds <= closingTime.toSecondOfDay();
    }

    public static String computeEstimatedEndTime(LocalTime startTime, LocalTime slotEndTime, PetService service) {
        if (service == null || service.getDurationMinutes() == null) {
            return slotEndTime.format(HH_MM);
        }
        if (isOvernightService(service)) {
            return null;
        }
        long endSeconds = startTime.toSecondOfDay() + (long) service.getDurationMinutes() * 60L;
        if (endSeconds >= 24 * 3600L) {
            return null;
        }
        return LocalTime.ofSecondOfDay(endSeconds).format(HH_MM);
    }

    @Transactional(readOnly = true)
    public Branch resolveBranch(String idOrCode) {
        try {
            UUID uuid = UUID.fromString(idOrCode);
            return branchRepository.findWithServicesById(uuid)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy chi nhánh: " + idOrCode));
        } catch (IllegalArgumentException ex) {
            return branchRepository.findByCode(idOrCode)
                .or(() -> branchRepository.findBySlug(idOrCode))
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy chi nhánh: " + idOrCode));
        }
    }
}
