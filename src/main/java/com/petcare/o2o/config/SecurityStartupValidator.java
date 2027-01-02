package com.petcare.o2o.config;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Validates cryptographic secret configuration at startup and emits high-visibility warnings
 * if placeholder development secrets remain configured in non-local/production deployments.
 */
@Component
public class SecurityStartupValidator implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SecurityStartupValidator.class);
    private static final int MIN_HMAC_SECRET_BYTES = 32;

    private final AppProperties appProperties;
    private final Environment environment;

    public SecurityStartupValidator(AppProperties appProperties, Environment environment) {
        this.appProperties = appProperties;
        this.environment = environment;
    }

    @Override
    public void run(ApplicationArguments args) {
        String jwtSecret = appProperties.jwt() != null ? appProperties.jwt().secret() : null;
        if (jwtSecret == null || jwtSecret.getBytes(StandardCharsets.UTF_8).length < MIN_HMAC_SECRET_BYTES) {
            throw new IllegalStateException("JWT_SECRET must be at least 32 bytes (256-bit) for HMAC signing.");
        }

        if (isTestProfile()) {
            return;
        }

        boolean looksProduction = isProductionPublicUrl(appProperties.publicBaseUrl());
        checkPlaceholder("JWT_SECRET", jwtSecret, looksProduction);
        if (appProperties.security() != null) {
            checkPlaceholder("QR_HMAC_SECRET", appProperties.security().qrHmacSecret(), looksProduction);
            checkPlaceholder("INVOICE_HMAC_SECRET", appProperties.security().invoiceHmacSecret(), looksProduction);
        }
        if (appProperties.vnpay() != null) {
            checkPlaceholder("VNPAY_HASH_SECRET", appProperties.vnpay().hashSecret(), looksProduction);
        }
    }

    private void checkPlaceholder(String envName, String value, boolean looksProduction) {
        if (value == null || value.isBlank()) {
            log.warn("[SECURITY] {} đang trống. Vui lòng thiết lập khóa bí mật mạnh qua biến môi trường.", envName);
            return;
        }
        String lower = value.toLowerCase(Locale.ROOT);
        boolean placeholder = lower.contains("change-me") || lower.contains("change_me") || lower.startsWith("demo_");
        if (placeholder) {
            if (looksProduction) {
                log.error(
                    "[SECURITY] {} vẫn đang dùng giá trị mặc định trên môi trường public ({}). Hãy thay bằng khóa ngẫu nhiên mạnh trên Render!",
                    envName,
                    appProperties.publicBaseUrl()
                );
            } else {
                log.info("[SECURITY] {} đang dùng khóa phát triển cục bộ (local dev).", envName);
            }
        }
    }

    private boolean isTestProfile() {
        for (String profile : environment.getActiveProfiles()) {
            if ("test".equalsIgnoreCase(profile)) {
                return true;
            }
        }
        return false;
    }

    private boolean isProductionPublicUrl(String url) {
        if (url == null || url.isBlank()) {
            return false;
        }
        String lower = url.toLowerCase(Locale.ROOT);
        return lower.startsWith("https://") && !lower.contains("localhost") && !lower.contains("127.0.0.1");
    }
}
