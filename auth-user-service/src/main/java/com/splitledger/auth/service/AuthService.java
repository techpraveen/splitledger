package com.splitledger.auth.service;

import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdTokenVerifier;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.gson.GsonFactory;
import com.splitledger.auth.dto.AuthDtos.*;
import com.splitledger.auth.entity.User;
import com.splitledger.auth.repository.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Duration;
import java.util.Collections;
import java.util.Map;

@Service
public class AuthService {
    private final UserRepository userRepo;
    private final PasswordEncoder passwordEncoder;
    private final StringRedisTemplate redis;
    private final JwtService jwtService;
    private final OtpMailService otpMailService;
    private final GoogleIdTokenVerifier googleVerifier;
    private final SecureRandom random = new SecureRandom();

    public AuthService(
            UserRepository userRepo,
            PasswordEncoder passwordEncoder,
            StringRedisTemplate redis,
            JwtService jwtService,
            OtpMailService otpMailService,
            @Value("${splitledger.google.client-id}") String googleClientId) {
        this.userRepo = userRepo;
        this.passwordEncoder = passwordEncoder;
        this.redis = redis;
        this.jwtService = jwtService;
        this.otpMailService = otpMailService;
        this.googleVerifier = new GoogleIdTokenVerifier.Builder(new NetHttpTransport(), GsonFactory.getDefaultInstance())
                .setAudience(Collections.singletonList(googleClientId))
                .build();
    }

    public MessageResponse initiateRegistration(RegisterInitRequest req) {
        String email = req.email().trim().toLowerCase();
        if (userRepo.existsByEmailIgnoreCase(email)) {
            throw new IllegalArgumentException("Email is already registered");
        }
        String rateKey = "otp:rate:" + email;
        Long count = redis.opsForValue().increment(rateKey);
        if (count != null && count == 1L) redis.expire(rateKey, Duration.ofMinutes(15));
        if (count != null && count > 3L) {
            throw new IllegalArgumentException("Too many OTP requests. Try again in 15 minutes.");
        }

        String normalizedPhone = normalizeOptionalPhone(req.phoneNumber());
        if (normalizedPhone != null && userRepo.existsByPhoneNumber(normalizedPhone)) {
            throw new IllegalArgumentException("Contact number is already linked to another account");
        }

        String otp = String.format("%06d", random.nextInt(1_000_000));
        String pendingKey = "reg:pending:" + email;
        HashOperations<String, String, String> hashOps = redis.opsForHash();
        hashOps.putAll(pendingKey, Map.of(
                "fullName", req.fullName().trim(),
                "email", email,
                "passwordHash", passwordEncoder.encode(req.password()),
                "upiId", req.upiId() == null ? "" : req.upiId().trim(),
                "phoneNumber", normalizedPhone == null ? "" : normalizedPhone,
                "otpHash", JwtService.sha256(otp),
                "attempts", "0"
        ));
        redis.expire(pendingKey, Duration.ofMinutes(10));
        otpMailService.sendSignupOtp(email, req.fullName().trim(), otp);
        return new MessageResponse("Verification OTP sent to " + email, 120L);
    }

    @Transactional
    public TokenResponse verifyRegistration(RegisterVerifyRequest req) {
        String email = req.email().trim().toLowerCase();
        String pendingKey = "reg:pending:" + email;
        HashOperations<String, String, String> hashOps = redis.opsForHash();
        Map<String, String> data = hashOps.entries(pendingKey);
        if (data.isEmpty()) {
            throw new IllegalArgumentException("OTP expired or registration not initiated");
        }
        Long attempts = hashOps.increment(pendingKey, "attempts", 1L);
        if (attempts != null && attempts > 5L) {
            redis.delete(pendingKey);
            throw new IllegalArgumentException("Maximum OTP attempts exceeded. Please register again.");
        }
        if (!data.get("otpHash").equals(JwtService.sha256(req.otp().trim()))) {
            throw new IllegalArgumentException("Invalid verification OTP");
        }
        redis.delete(pendingKey);

        String upi = data.get("upiId");
        String phone = data.get("phoneNumber");
        User user = userRepo.save(User.builder()
                .fullName(data.get("fullName"))
                .email(email)
                .passwordHash(data.get("passwordHash"))
                .upiId(upi == null || upi.isBlank() ? null : upi)
                .phoneNumber(phone == null || phone.isBlank() ? null : phone)
                .verified(true)
                .build());
        return buildTokens(user);
    }

    public TokenResponse login(LoginRequest req) {
        User user = userRepo.findByEmailIgnoreCase(req.email().trim())
                .orElseThrow(() -> new IllegalArgumentException("Invalid email or password"));
        if (user.getPasswordHash() == null || !passwordEncoder.matches(req.password(), user.getPasswordHash())) {
            throw new IllegalArgumentException("Invalid email or password");
        }
        return buildTokens(user);
    }

    @Transactional
    public TokenResponse loginWithGoogle(GoogleLoginRequest req) {
        try {
            GoogleIdToken token = googleVerifier.verify(req.idToken());
            if (token == null) throw new IllegalArgumentException("Invalid Google ID token");
            GoogleIdToken.Payload payload = token.getPayload();
            String sub = payload.getSubject();
            String email = payload.getEmail().toLowerCase();
            String name = (String) payload.get("name");

            User user = userRepo.findByGoogleSub(sub)
                    .or(() -> userRepo.findByEmailIgnoreCase(email))
                    .map(existing -> {
                        if (existing.getGoogleSub() == null) existing.setGoogleSub(sub);
                        existing.setVerified(true);
                        return userRepo.save(existing);
                    })
                    .orElseGet(() -> userRepo.save(User.builder()
                            .fullName(name != null ? name : email)
                            .avatarUrl((String) payload.get("picture"))
                            .email(email)
                            .googleSub(sub)
                            .verified(true)
                            .build()));
            return buildTokens(user);
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("Failed to verify Google token: " + e.getMessage());
        }
    }

    public TokenResponse refresh(RefreshRequest req) {
        String userId = jwtService.validateAndConsumeRefreshToken(req.refreshToken());
        User user = userRepo.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found"));
        return buildTokens(user);
    }

    public MessageResponse initiatePasswordReset(ForgotPasswordInitRequest req) {
        String email = req.email().trim().toLowerCase();
        User user = userRepo.findByEmailIgnoreCase(email)
                .orElseThrow(() -> new IllegalArgumentException("No account found with this email"));

        String rateKey = "pwdreset:rate:" + email;
        Long count = redis.opsForValue().increment(rateKey);
        if (count != null && count == 1L) redis.expire(rateKey, Duration.ofMinutes(15));
        if (count != null && count > 3L) {
            throw new IllegalArgumentException("Too many reset requests. Try again in 15 minutes.");
        }

        String otp = String.format("%06d", random.nextInt(1_000_000));
        String resetKey = "pwdreset:pending:" + email;
        HashOperations<String, String, String> hashOps = redis.opsForHash();
        hashOps.putAll(resetKey, Map.of(
                "otpHash", JwtService.sha256(otp),
                "attempts", "0"
        ));
        redis.expire(resetKey, Duration.ofMinutes(10));
        otpMailService.sendSignupOtp(email, user.getFullName(), otp);
        return new MessageResponse("Password reset OTP sent to " + email, 120L);
    }

    @Transactional
    public MessageResponse resetPassword(ForgotPasswordResetRequest req) {
        String email = req.email().trim().toLowerCase();
        String resetKey = "pwdreset:pending:" + email;
        HashOperations<String, String, String> hashOps = redis.opsForHash();
        Map<String, String> data = hashOps.entries(resetKey);
        if (data.isEmpty()) {
            throw new IllegalArgumentException("Reset OTP expired or not requested");
        }
        Long attempts = hashOps.increment(resetKey, "attempts", 1L);
        if (attempts != null && attempts > 5L) {
            redis.delete(resetKey);
            throw new IllegalArgumentException("Maximum OTP attempts exceeded. Request a new code.");
        }
        if (!data.get("otpHash").equals(JwtService.sha256(req.otp().trim()))) {
            throw new IllegalArgumentException("Invalid reset OTP");
        }
        redis.delete(resetKey);

        User user = userRepo.findByEmailIgnoreCase(email)
                .orElseThrow(() -> new IllegalArgumentException("User not found"));
        user.setPasswordHash(passwordEncoder.encode(req.newPassword()));
        user.setVerified(true);
        userRepo.save(user);
        return new MessageResponse("Password updated successfully. You can now sign in.");
    }

    private TokenResponse buildTokens(User user) {
        String access = jwtService.generateAccessToken(user);
        String refresh = jwtService.issueRefreshToken(user.getId());
        return new TokenResponse(
                access,
                refresh,
                jwtService.getAccessExpirationSeconds(),
                new UserSummary(user.getId(), user.getFullName(), user.getEmail(), user.getUpiId(), user.getAvatarUrl())
        );
    }

    public static String normalizeOptionalPhone(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String cleaned = raw.trim().replaceAll("[\\s\\-()]", "");
        if (cleaned.matches("^[6-9]\\d{9}$")) {
            return "+91" + cleaned;
        }
        if (cleaned.matches("^0[6-9]\\d{9}$")) {
            return "+91" + cleaned.substring(1);
        }
        if (cleaned.matches("^\\+[1-9]\\d{7,14}$")) {
            return cleaned;
        }
        throw new IllegalArgumentException("Enter a valid 10-digit mobile number or international format (e.g., +919876543210)");
    }
}
