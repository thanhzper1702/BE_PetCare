package com.petcare.o2o.module.admin;

import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/analytics/revenue-target")
@SecurityRequirement(name = "bearerAuth")
public class RevenueTargetController {
    public record Target(BigDecimal monthlyTarget) {}
    public record Update(@NotNull @Positive @Digits(integer = 14, fraction = 0) BigDecimal monthlyTarget) {}

    private final JdbcTemplate db;

    public RevenueTargetController(JdbcTemplate db) {
        this.db = db;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'ANALYTICS_VIEWER')")
    public Target read() {
        return new Target(db.queryForObject(
            "SELECT monthly_revenue_target FROM dashboard_settings WHERE id = 1", BigDecimal.class));
    }

    @PutMapping
    @PreAuthorize("hasRole('ADMIN')")
    public Target update(@Valid @RequestBody Update request) {
        return save(request.monthlyTarget());
    }

    @DeleteMapping
    @PreAuthorize("hasRole('ADMIN')")
    public Target clear() {
        return save(null);
    }

    private Target save(BigDecimal amount) {
        if (db.update("UPDATE dashboard_settings SET monthly_revenue_target = ? WHERE id = 1", amount) != 1) {
            throw new IllegalStateException("Dashboard settings are missing");
        }
        return new Target(amount);
    }
}
