package com.splitledger.gateway.controller;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.TimeZone;

class HealthControllerTest {

    @Test
    void getHealthReturnsUpStatusServiceAndUtcTimestamp() {
        Clock fixedClock = Clock.fixed(Instant.parse("2026-12-27T07:04:17Z"), ZoneOffset.UTC);
        WebTestClient client = WebTestClient
                .bindToController(new HealthController(fixedClock, "api-gateway"))
                .build();

        TimeZone original = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Kolkata"));
        try {
            client.get().uri("/api/v1/health")
                    .exchange()
                    .expectStatus().isOk()
                    .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_JSON)
                    .expectBody()
                    .jsonPath("$.status").isEqualTo("UP")
                    .jsonPath("$.service").isEqualTo("api-gateway")
                    .jsonPath("$.timestamp").isEqualTo("2026-12-27T07:04:17Z");
        } finally {
            TimeZone.setDefault(original);
        }
    }

    @Test
    void postHealthReturnsMethodNotAllowed() {
        Clock fixedClock = Clock.fixed(Instant.parse("2026-12-27T07:04:17Z"), ZoneOffset.UTC);
        WebTestClient client = WebTestClient
                .bindToController(new HealthController(fixedClock, "api-gateway"))
                .build();

        client.post().uri("/api/v1/health")
                .exchange()
                .expectStatus().isEqualTo(405);
    }
}
