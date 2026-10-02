package com.mub.myunfinishedbusiness.security;

import io.jsonwebtoken.*;
import io.jsonwebtoken.security.Keys;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.Date;
import java.util.List;
import java.util.Locale;

@Component
public class JwtTokenProvider {

    private static final Logger log = LoggerFactory.getLogger(JwtTokenProvider.class);
    private static final int MIN_SECRET_BYTES = 32;
    private static final int STRONG_SECRET_BYTES = 48;
    private static final List<String> PLACEHOLDER_FRAGMENTS = List.of(
        "change_this", "replace_with", "changeme", "default_secret"
    );

    @Value("${app.jwt.secret:}")
    private String jwtSecret;

    @Value("${app.jwt.expiration-ms:86400000}")
    private long jwtExpirationMs;

    @Value("${app.jwt.require-strong-secret:true}")
    private boolean requireStrongSecret;

    private final Clock clock;

    public JwtTokenProvider(Clock clock) {
        this.clock = clock;
    }

    @PostConstruct
    void validateConfiguration() {
        if (!StringUtils.hasText(jwtSecret)) {
            throw new IllegalStateException(
                "JWT_SECRET is required. Set a strong random secret (e.g., `openssl rand -base64 48`)."
            );
        }
        String normalized = jwtSecret.trim().toLowerCase(Locale.ROOT);
        for (String fragment : PLACEHOLDER_FRAGMENTS) {
            if (normalized.contains(fragment)) {
                throw new IllegalStateException(
                    "JWT_SECRET appears to be a placeholder value. Replace it with a generated random secret."
                );
            }
        }
        int requiredBytes = requireStrongSecret ? STRONG_SECRET_BYTES : MIN_SECRET_BYTES;
        int actualBytes = jwtSecret.getBytes(StandardCharsets.UTF_8).length;
        if (actualBytes < requiredBytes) {
            throw new IllegalStateException(
                "JWT_SECRET must be at least " + requiredBytes + " bytes long."
            );
        }
        if (jwtExpirationMs <= 0) {
            throw new IllegalStateException("app.jwt.expiration-ms must be positive.");
        }
    }

    private SecretKey getSigningKey() {
        // Derive a 512-bit HMAC key from the configured secret via SHA-512
        try {
            byte[] hash = MessageDigest.getInstance("SHA-512")
                .digest(jwtSecret.getBytes(StandardCharsets.UTF_8));
            return Keys.hmacShaKeyFor(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-512 not available", e);
        }
    }

    public String generateToken(Authentication authentication) {
        UserDetails userDetails = (UserDetails) authentication.getPrincipal();
        return buildToken(userDetails.getUsername());
    }

    public String generateToken(String username) {
        return buildToken(username);
    }

    private String buildToken(String username) {
        long nowMillis = clock.millis();
        Date now = new Date(nowMillis);
        Date expiry = new Date(nowMillis + jwtExpirationMs);

        return Jwts.builder()
            .subject(username)
            .issuedAt(now)
            .expiration(expiry)
            .signWith(getSigningKey())
            .compact();
    }

    public String extractUsername(String token) {
        return parseClaims(token).getSubject();
    }

    public boolean validateToken(String token) {
        try {
            parseClaims(token);
            return true;
        } catch (JwtException | IllegalArgumentException e) {
            log.warn("Invalid JWT token: {}", e.getMessage());
            return false;
        }
    }

    private Claims parseClaims(String token) {
        return Jwts.parser()
            .verifyWith(getSigningKey())
            .clock(() -> Date.from(clock.instant()))
            .build()
            .parseSignedClaims(token)
            .getPayload();
    }
}
