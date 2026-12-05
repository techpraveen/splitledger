package com.splitledger.auth.service;

import com.splitledger.auth.entity.User;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.HexFormat;
import java.util.UUID;

@Service
public class JwtService {
    private final KeyPair keyPair;
    private final StringRedisTemplate redis;
    private final long accessExpMs;
    private final long refreshExpMs;

    public JwtService(
            StringRedisTemplate redis,
            @Value("${splitledger.jwt.access-expiration-ms}") long accessExpMs,
            @Value("${splitledger.jwt.refresh-expiration-ms}") long refreshExpMs,
            @Value("${splitledger.jwt.private-key:}") String privateKeyB64,
            @Value("${splitledger.jwt.public-key:}") String publicKeyB64) {
        this.redis = redis;
        this.accessExpMs = accessExpMs;
        this.refreshExpMs = refreshExpMs;
        this.keyPair = loadOrGenerateKeyPair(privateKeyB64, publicKeyB64);
    }

    private KeyPair loadOrGenerateKeyPair(String privB64, String pubB64) {
        if (privB64 != null && !privB64.isBlank() && pubB64 != null && !pubB64.isBlank()) {
            try {
                KeyFactory kf = KeyFactory.getInstance("RSA");
                PrivateKey priv = kf.generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(privB64.trim())));
                PublicKey pub = kf.generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(pubB64.trim())));
                return new KeyPair(pub, priv);
            } catch (Exception e) {
                throw new IllegalStateException("Invalid JWT_PRIVATE_KEY / JWT_PUBLIC_KEY configuration", e);
            }
        }
        return Jwts.SIG.RS256.keyPair().build();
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
