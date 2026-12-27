package com.splitledger.gateway.controller;

import com.splitledger.gateway.dto.GatewayDtos.HealthResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;

/**
 * Public gateway liveness endpoint reporting service status and UTC timestamp.
 */
@RestController
@CrossOrigin(originPatterns = "*")
public class HealthController {
    private final Clock clock;
    private final String serviceName;

    public HealthController(
            Clock clock,
            @Value("${spring.application.name:api-gateway}") String serviceName) {
        this.clock = clock;
        this.serviceName = serviceName;
    }

    /**
     * Returns the gateway liveness status, service identifier, and current UTC timestamp.
     */
    @GetMapping("/api/v1/health")
    public Mono<HealthResponse> health() {
        return Mono.fromSupplier(() -> new HealthResponse("UP", serviceName, Instant.now(clock)));
    }
}
