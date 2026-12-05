package com.splitledger.ledger.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public final class LedgerDtos {
    public record SplitItemRequest(
            @NotBlank String userId,
            @NotNull @DecimalMin("0.01") BigDecimal owedAmount
    ) {}

    public record CreateExpenseRequest(
            @NotBlank String groupId,
            String paidByUserId,
            @NotBlank @Size(max = 150) String title,
            @Size(max = 50) String category,
            @NotNull @DecimalMin("0.01") BigDecimal totalAmount,
            String currency,
            List<String> equalSplitUserIds,
            @Valid List<SplitItemRequest> customSplits
    ) {}

    public record SplitItemResponse(String userId, BigDecimal owedAmount) {}

    public record ExpenseResponse(
            String id,
            String groupId,
            String paidByUserId,
            String title,
            String category,
            BigDecimal totalAmount,
            String currency,
            LocalDateTime createdAt,
            List<SplitItemResponse> splits
    ) {}

    public record UserBalanceResponse(
            String userId,
            BigDecimal totalPaid,
            BigDecimal totalOwed,
            BigDecimal netBalance
    ) {}
}
