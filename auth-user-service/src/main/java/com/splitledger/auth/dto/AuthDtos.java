package com.splitledger.auth.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public final class AuthDtos {
    public record RegisterInitRequest(
            @NotBlank @Size(max = 100) String fullName,
            @NotBlank @Email String email,
            @NotBlank @Size(min = 8, max = 72) String password,
            @Size(max = 100) String upiId,
            @Size(max = 20) String phoneNumber
    ) {}

    public record RegisterVerifyRequest(
            @NotBlank @Email String email,
            @NotBlank @Size(min = 6, max = 6) String otp
    ) {}

    public record LoginRequest(
            @NotBlank @Email String email,
            @NotBlank String password
    ) {}

    public record GoogleLoginRequest(@NotBlank String idToken) {}
    public record RefreshRequest(@NotBlank String refreshToken) {}
    public record DeleteAccountRequest(@NotBlank String password) {}

    public record UserSummary(String id, String fullName, String email, String upiId, String avatarUrl, String phoneNumber) {
        public UserSummary(String id, String fullName, String email, String upiId, String avatarUrl) {
            this(id, fullName, email, upiId, avatarUrl, null);
        }
        public UserSummary(String id, String fullName, String email, String upiId) {
            this(id, fullName, email, upiId, null, null);
        }
    }
    public record TokenResponse(String accessToken, String refreshToken, long expiresInSeconds, UserSummary user) {}
    public record ForgotPasswordInitRequest(@NotBlank @Email String email) {}
    public record ForgotPasswordResetRequest(
            @NotBlank @Email String email,
            @NotBlank @Size(min = 6, max = 6) String otp,
            @NotBlank @Size(min = 8, max = 72) String newPassword
    ) {}
    public record MessageResponse(String message, Long expiresInSeconds) {
        public MessageResponse(String message) { this(message, null); }
    }
}
