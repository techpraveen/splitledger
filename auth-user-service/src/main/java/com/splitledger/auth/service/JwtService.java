package com.splitledger.auth.service;

import com.splitledger.auth.entity.User;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.HexFormat;
import java.util.UUID;

@Service
public class JwtService {
    private final KeyPair keyPair = Jwts.SIG.RS256.keyPair().build();
    private final StringRedisTemplate redis;
    private final long accessExpMs;
    private final long refreshExpMs;

    public JwtService(
            StringRedisTemplate redis,
            @Value("${splitledger.jwt.access-expiration-ms}") long accessExpMs,
            @Value("${splitledger.jwt.refresh-expiration-ms}") long refreshExpMs) {
        this.redis = redis;
        this.accessExpMs = accessExpMs;
        this.refreshExpMs = refreshExpMs;
    }

    public String getEncodedPublicKey() {
        return Base64.getEncoder().encodeToString(keyPair.getPublic().getEncoded());
    }

    public long getAccessExpirationSeconds() {
        return accessExpMs / 1000L;
    }

    public String generateAccessToken(User user) {
        Instant now = Instant.now();
        return Jwts.builder()
                .id(UUID.randomUUID().toString())
                .subject(user.getId())
                .claim("email", user.getEmail())
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusMillis(accessExpMs)))
                .signWith(keyPair.getPrivate(), Jwts.SIG.RS256)
                .compact();
    }

    public String issueRefreshToken(String userId) {
        String tokenId = UUID.randomUUID().toString();
        String secret = UUID.randomUUID().toString();
        String rawToken = userId + "." + tokenId + "." + secret;
        redis.opsForValue().set(
                "auth:refresh:" + userId + ":" + tokenId,
                sha256(rawToken),
                Duration.ofMillis(refreshExpMs)
        );
        return rawToken;
    }

    public String validateAndConsumeRefreshToken(String rawToken) {
        String[] parts = rawToken.split("\\.");
        if (parts.length != 3) throw new IllegalArgumentException("Invalid refresh token format");
        String key = "auth:refresh:" + parts[0] + ":" + parts[1];
        String storedHash = redis.opsForValue().getAndDelete(key);
        if (storedHash == null || !storedHash.equals(sha256(rawToken))) {
            throw new IllegalArgumentException("Refresh token expired or already used");
        }
        return parts[0];
    }

    public void blacklistAccessToken(String bearerHeader) {
        if (bearerHeader == null || !bearerHeader.startsWith("Bearer ")) return;
        Claims claims = Jwts.parser()
                .verifyWith(keyPair.getPublic())
                .build()
                .parseSignedClaims(bearerHeader.substring(7))
                .getPayload();
        long ttlMs = claims.getExpiration().getTime() - System.currentTimeMillis();
        if (ttlMs > 0) {
            redis.opsForValue().set("auth:blacklist:" + claims.getId(), "1", Duration.ofMillis(ttlMs));
        }
    }

    public static String sha256(String input) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
