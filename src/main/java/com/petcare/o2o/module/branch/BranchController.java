package com.petcare.o2o.module.branch;

import com.petcare.o2o.module.branch.BranchDtos.BranchDto;
import com.petcare.o2o.module.branch.BranchDtos.TimeSlotDto;
import java.time.LocalDate;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/branches")
public class BranchController {

    private final BranchService branchService;

    public BranchController(BranchService branchService) {
        this.branchService = branchService;
    }

    @GetMapping
    public org.springframework.http.ResponseEntity<List<BranchDto>> listBranches(
        @RequestParam(required = false) Double lat,
        @RequestParam(required = false) Double lng
    ) {
        return org.springframework.http.ResponseEntity.ok()
            .cacheControl(org.springframework.http.CacheControl.maxAge(java.time.Duration.ofSeconds(60)).cachePublic())
            .body(branchService.getBranches(lat, lng));
    }

    @GetMapping("/{slug}")
    public BranchDto getBranch(@PathVariable String slug) {
        return branchService.getBranchBySlug(slug);
    }

    @GetMapping("/{branchId}/slots")
    public List<TimeSlotDto> getSlots(
        @PathVariable String branchId,
        @RequestParam(required = false) String serviceId,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date
    ) {
        return branchService.getTimeSlots(branchId, serviceId, date);
    }
}
