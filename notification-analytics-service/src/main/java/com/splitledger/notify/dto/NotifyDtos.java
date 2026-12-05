package com.splitledger.notify.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;

public final class NotifyDtos {
    public record UserInfo(String id, String fullName, String email, String upiId) {}
    public record GroupInfo(String id, String name) {}

    public record NotificationResponse(
            String id,
            String eventType,
            String title,
            String message,
            String referenceId,
            String groupId,
            String groupName,
            boolean read,
            LocalDateTime createdAt
    ) {}

    public record SupportRequest(
            @NotBlank @Size(max = 40) String category,
            @NotBlank @Size(max = 150) String subject,
            @NotBlank @Size(max = 3000) String description
    ) {}
}
