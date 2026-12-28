package com.petcare.o2o.common;

import java.time.Instant;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

/**
 * Lightweight public health check endpoints for Render & UptimeRobot monitoring.
 * Intentionally avoids database queries so 5-minute keep-alive pings do not consume Neon compute hours.
 */
@RestController
public class HealthController {

    @RequestMapping(
        value = {"/", "/api/health"},
        method = {RequestMethod.GET, RequestMethod.HEAD}
    )
    public ResponseEntity<Map<String, Object>> health() {
        return ResponseEntity.ok(Map.of(
            "status", "ok",
            "service", "petcare-backend",
            "timestamp", Instant.now().toString()
        ));
    }
}
