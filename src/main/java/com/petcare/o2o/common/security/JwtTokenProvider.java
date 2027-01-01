package com.petcare.o2o.common.security;

import com.petcare.o2o.config.AppProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.UUID;
import javax.crypto.SecretKey;
import org.springframework.stereotype.Component;

@Component
public class JwtTokenProvider {

    private final SecretKey secretKey;
    private final long expirationMs;

    public JwtTokenProvider(AppProperties props) {
        byte[] keyBytes = props.jwt().secret().getBytes(StandardCharsets.UTF_8);
        this.secretKey = Keys.hmacShaKeyFor(keyBytes);
        this.expirationMs = props.jwt().expirationMs();
    }

    public String generateToken(UserPrincipal user) {
        Date now = new Date();
        Date expiry = new Date(now.getTime() + expirationMs);
        return Jwts.builder()
            .subject(user.getId().toString())
            .claim("email", user.getEmail())
            .claim("fullName", user.getFullName())
            .claim("phone", user.getPhone())
            .claim("role", user.getRole())
            .claim("referralCode", user.getReferralCode())
            .claim("branchId", user.getBranchId() != null ? user.getBranchId().toString() : null)
            .claim("tv", user.getTokenVersion())
            .issuedAt(now)
            .expiration(expiry)
            .signWith(secretKey)
            .compact();
    }

    public UserPrincipal parseToken(String token) {
        Claims claims = Jwts.parser()
            .verifyWith(secretKey)
            .build()
            .parseSignedClaims(token)
            .getPayload();

        String branchStr = claims.get("branchId", String.class);
        UUID branchId = branchStr != null && !branchStr.isBlank() ? UUID.fromString(branchStr) : null;
        Number tvNum = claims.get("tv", Number.class);
        int tokenVersion = tvNum != null ? tvNum.intValue() : 0;

        return new UserPrincipal(
            UUID.fromString(claims.getSubject()),
            claims.get("fullName", String.class),
            claims.get("email", String.class),
            claims.get("phone", String.class),
            "",
            claims.get("role", String.class),
            claims.get("referralCode", String.class),
            branchId,
            tokenVersion
        );
    }
}
