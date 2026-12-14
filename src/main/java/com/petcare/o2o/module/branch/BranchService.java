package com.petcare.o2o.module.branch;

import com.petcare.o2o.common.exception.BadRequestException;
import com.petcare.o2o.common.exception.ResourceNotFoundException;
import com.petcare.o2o.module.branch.BranchDtos.BranchDto;
import com.petcare.o2o.module.branch.BranchDtos.TimeSlotDto;
import com.petcare.o2o.module.catalog.CatalogService;
import com.petcare.o2o.module.catalog.PetService;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class BranchService {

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
        if (serviceIdOrCode != null && !serviceIdOrCode.isBlank()) {
            PetService service = catalogService.resolveService(serviceIdOrCode);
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

        return slots.stream()
            .map(slot -> {
                boolean notInPast = date.isAfter(today) || (date.isEqual(today) && slot.getStartTime().isAfter(now));
                return TimeSlotDto.from(slot, notInPast);
            })
            .toList();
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
