package com.splitledger.events;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record SettlementEvent(
        UUID eventId,
        String eventType,
        Instant occurredAt,
        UUID settlementId,
        UUID groupId,
        UUID payerId,
        UUID payeeId,
        BigDecimal amount,
        String currency
) {}
