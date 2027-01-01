package com.petcare.o2o.module.auth;

import java.time.LocalDateTime;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SecurityAuditService {

    private final SecurityAuditLogRepository repository;

    public SecurityAuditService(SecurityAuditLogRepository repository) {
        this.repository = repository;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(
        UUID userId,
        String action,
        String ipAddress,
        String userAgent,
        String status,
        boolean anomalous,
        String details
    ) {
        persistLog(userId, action, ipAddress, userAgent, status, anomalous, details);
    }

    @Transactional
    public void recordInCurrentTx(
        UUID userId,
        String action,
        String ipAddress,
        String userAgent,
        String status,
        boolean anomalous,
        String details
    ) {
        persistLog(userId, action, ipAddress, userAgent, status, anomalous, details);
    }

    private void persistLog(
        UUID userId,
        String action,
        String ipAddress,
        String userAgent,
        String status,
        boolean anomalous,
        String details
    ) {
        SecurityAuditLog log = new SecurityAuditLog();
        log.setUserId(userId);
        log.setAction(action);
        log.setIpAddress(ipAddress != null ? ipAddress : "unknown");
        log.setUserAgent(truncate(userAgent, 500));
        log.setStatus(status);
        if (anomalous) {
            log.flagAnomaly(truncate(details, 500));
        } else {
            log.setIsAnomalous(false);
            log.setDetails(truncate(details, 500));
        }
        repository.save(log);
    }

    @Transactional(readOnly = true)
    public boolean isIpLoginRateLimited(String ipAddress) {
        if (ipAddress == null || ipAddress.isBlank()) return false;
        LocalDateTime windowStart = LocalDateTime.now().minusMinutes(15);
        long recentFailures = repository.countByIpAddressAndActionAndCreatedAtAfter(
            ipAddress,
            "LOGIN_FAILED",
            windowStart
        );
        return recentFailures >= 5;
    }

    @Transactional(readOnly = true)
    public boolean isEmailLoginRateLimited(String email) {
        if (email == null || email.isBlank()) return false;
        LocalDateTime windowStart = LocalDateTime.now().minusMinutes(15);
        long recentFailures = repository.countByActionAndDetailsContainingIgnoreCaseAndCreatedAtAfter(
            "LOGIN_FAILED",
            email.trim(),
            windowStart
        );
        return recentFailures >= 8;
    }

    @Transactional(readOnly = true)
    public boolean isPasswordChangeRateLimited(UUID userId) {
        if (userId == null) return false;
        LocalDateTime windowStart = LocalDateTime.now().minusMinutes(15);
        long recentFailures = repository.countByUserIdAndActionAndStatusAndCreatedAtAfter(
            userId,
            "PASSWORD_CHANGE",
            "FAILED",
            windowStart
        );
        return recentFailures >= 5;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean recordLoginFailureAndDetectBruteForce(
        UUID userId,
        String ipAddress,
        String userAgent,
        String email
    ) {
        LocalDateTime windowStart = LocalDateTime.now().minusMinutes(5);
        long recentFailures = repository.countByIpAddressAndActionAndCreatedAtAfter(
            ipAddress,
            "LOGIN_FAILED",
            windowStart
        );
        boolean bruteForce = recentFailures >= 4;
        record(
            userId,
            "LOGIN_FAILED",
            ipAddress,
            userAgent,
            "FAILED",
            bruteForce,
            bruteForce
                ? "Phát hiện đăng nhập sai liên tiếp (>=5 lần/5 phút) cho email: " + email
                : "Sai mật khẩu hoặc tài khoản không tồn tại: " + email
        );
        return bruteForce;
    }

    private String truncate(String val, int max) {
        if (val == null) return null;
        return val.length() <= max ? val : val.substring(0, max);
    }
}
