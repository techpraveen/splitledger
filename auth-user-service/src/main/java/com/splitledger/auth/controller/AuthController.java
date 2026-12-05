package com.splitledger.auth.controller;

import com.splitledger.auth.dto.AuthDtos.*;
import com.splitledger.auth.service.AuthService;
import com.splitledger.auth.service.JwtService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
public class AuthController {
    private final AuthService authService;
    private final JwtService jwtService;

    @PostMapping("/register/initiate")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public MessageResponse initiate(@Valid @RequestBody RegisterInitRequest req) {
        return authService.initiateRegistration(req);
    }

    @PostMapping("/register/verify")
    @ResponseStatus(HttpStatus.CREATED)
    public TokenResponse verify(@Valid @RequestBody RegisterVerifyRequest req) {
        return authService.verifyRegistration(req);
    }

    @PostMapping("/login")
    public TokenResponse login(@Valid @RequestBody LoginRequest req) {
        return authService.login(req);
    }

    @PostMapping("/google")
    public TokenResponse google(@Valid @RequestBody GoogleLoginRequest req) {
        return authService.loginWithGoogle(req);
    }

    @PostMapping("/refresh")
    public TokenResponse refresh(@Valid @RequestBody RefreshRequest req) {
        return authService.refresh(req);
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authHeader) {
        jwtService.blacklistAccessToken(authHeader);
    }

    @PostMapping("/forgot-password/initiate")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public MessageResponse forgotPasswordInitiate(@Valid @RequestBody ForgotPasswordInitRequest req) {
        return authService.initiatePasswordReset(req);
    }

    @PostMapping("/forgot-password/reset")
    public MessageResponse forgotPasswordReset(@Valid @RequestBody ForgotPasswordResetRequest req) {
        return authService.resetPassword(req);
    }

    @GetMapping("/public-key")
    public Map<String, String> publicKey() {
        return Map.of("algorithm", "RS256", "publicKey", jwtService.getEncodedPublicKey());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, String> handleBadRequest(IllegalArgumentException ex) {
        return Map.of("error", ex.getMessage());
    }
}
