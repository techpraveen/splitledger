package com.splitledger.gateway.dto;

import java.time.Instant;

/**
 * Container for API Gateway DTO records.
 */
public final class GatewayDtos {
    private GatewayDtos() {
    }

    /**
     * Liveness payload returned by {@code GET /api/v1/health}.
     */
    public record HealthResponse(String status, String service, Instant timestamp) {
    }
}
