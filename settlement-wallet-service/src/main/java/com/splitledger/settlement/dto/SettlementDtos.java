package com.splitledger.settlement.dto;

import com.splitledger.settlement.entity.SettlementStatus;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public final class SettlementDtos {
    public record InitiateSettlementRequest(
            @NotBlank String groupId,
            @NotBlank String payeeId,
            @Size(max = 100) String payeeUpiId,
            @Size(max = 100) String payeeName,
            @NotNull @DecimalMin("0.01") BigDecimal amount,
            String currency
    ) {}

    public record ClaimPaymentRequest(
            @Size(max = 64) String utrReference
    ) {}

    public record VerifySettlementRequest(
            boolean approved,
            @Size(max = 500) String rejectionRemarks
    ) {}

    public record SettlementResponse(
            String id,
            String groupId,
            String payerId,
            String payeeId,
            String payeeUpiId,
            String payeeName,
            BigDecimal amount,
            String currency,
            SettlementStatus status,
            String upiDeepLink,
            String utrReference,
            String rejectionRemarks,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {}

    public record NetMemberBalance(String userId, BigDecimal netBalance) {}

    public record SimplifiedDebtItem(String fromUserId, String toUserId, BigDecimal amount) {}
}
