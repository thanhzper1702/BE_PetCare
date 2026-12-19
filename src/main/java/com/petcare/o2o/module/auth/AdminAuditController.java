package com.petcare.o2o.module.auth;

import com.petcare.o2o.common.dto.PaginatedResponse;
import com.petcare.o2o.module.auth.AuthDtos.SecurityAuditLogDto;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin")
@Tag(name = "Admin Audit", description = "Security audit log inspection for administrators")
@SecurityRequirement(name = "bearerAuth")
public class AdminAuditController {

    private final SecurityAuditLogRepository auditLogRepository;

    public AdminAuditController(SecurityAuditLogRepository auditLogRepository) {
        this.auditLogRepository = auditLogRepository;
    }

    @GetMapping("/audit-logs")
    public PaginatedResponse<SecurityAuditLogDto> listAuditLogs(
        @RequestParam(defaultValue = "false") boolean anomalousOnly,
        @RequestParam(defaultValue = "1") int page,
        @RequestParam(defaultValue = "20") int pageSize
    ) {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(100, Math.max(1, pageSize));
        PageRequest pageable = PageRequest.of(safePage - 1, safeSize);
        Page<SecurityAuditLog> result = anomalousOnly
            ? auditLogRepository.findByIsAnomalousTrueOrderByCreatedAtDesc(pageable)
            : auditLogRepository.findAllByOrderByCreatedAtDesc(pageable);

        List<SecurityAuditLogDto> items = result.getContent().stream()
            .map(SecurityAuditLogDto::from)
            .toList();

        return new PaginatedResponse<>(
            items,
            result.getTotalElements(),
            safePage,
            safeSize,
            Math.max(1, result.getTotalPages())
        );
    }
}
