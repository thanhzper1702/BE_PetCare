package com.petcare.o2o.config;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app")
public record AppProperties(
    Jwt jwt,
    Security security,
    Cors cors,
    String publicBaseUrl,
    String feBaseUrl,
    Booking booking,
    Vnpay vnpay,
    Mail mail,
    R2 r2
) {
    public record Jwt(String secret, long expirationMs) {}

    public record Security(String qrHmacSecret, String invoiceHmacSecret) {}

    public record Cors(List<String> allowedOrigins) {}

    public record Booking(int holdMinutes, long expirationCheckMs) {}

    public record Vnpay(String tmnCode, String hashSecret, String payUrl, String returnUrl) {}

    public record Mail(String brevoApiKey, String brevoApiUrl, String senderEmail, String senderName) {}

    public record R2(
        String accountId,
        String endpoint,
        String accessKeyId,
        String secretAccessKey,
        String bucketName,
        String publicBaseUrl,
        long presignExpirationSeconds,
        long maxFileSizeBytes
    ) {}
}
