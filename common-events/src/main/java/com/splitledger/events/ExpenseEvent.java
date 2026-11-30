package com.splitledger.events;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ExpenseEvent(
        UUID eventId,
        String eventType,
        Instant occurredAt,
        UUID groupId,
        UUID expenseId,
        UUID paidByUserId,
        String title,
        String category,
        BigDecimal totalAmount,
        String currency,
        List<SplitSharePayload> splits
) {}
