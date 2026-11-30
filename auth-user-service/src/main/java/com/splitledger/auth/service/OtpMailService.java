package com.splitledger.auth.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class OtpMailService {
    private final JavaMailSender mailSender;

    @Value("${spring.mail.username:}")
    private String mailUsername;

    public void sendSignupOtp(String toEmail, String fullName, String otp) {
        if (mailUsername == null || mailUsername.isBlank()) {
            log.warn("[DEV-MODE OTP] SMTP not configured. Signup OTP for {} ({}) -> {}", fullName, toEmail, otp);
            return;
        }
        SimpleMailMessage msg = new SimpleMailMessage();
        msg.setFrom(mailUsername);
        msg.setTo(toEmail);
        msg.setSubject("SplitLedger Verification Code: " + otp);
        msg.setText("Hi " + fullName + ",\n\nYour SplitLedger verification OTP is: " + otp
                + "\nThis code expires in 10 minutes.\n\n— SplitLedger Team");
        mailSender.send(msg);
    }
}
