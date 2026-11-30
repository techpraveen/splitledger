package com.splitledger.events;

import java.math.BigDecimal;
import java.util.UUID;

public record SplitSharePayload(UUID userId, BigDecimal owedAmount) {}
