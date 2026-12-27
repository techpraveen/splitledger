package com.splitledger.gateway;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class ApiGatewayHealthIntegrationTest {

    @Autowired
    private ApplicationContext applicationContext;

    @Test
    void getHealthThroughGatewayContextReturnsUpServiceUtcTimestampAndCorsHeaders() {
        WebTestClient client = WebTestClient.bindToApplicationContext(applicationContext)
                .configureClient()
                .baseUrl("http://localhost:8080")
                .build();

        client.get().uri("/api/v1/health")
                .header(HttpHeaders.ORIGIN, "http://localhost:3000")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:3000")
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_JSON)
                .expectBody()
                .jsonPath("$.status").isEqualTo("UP")
                .jsonPath("$.service").isEqualTo("api-gateway")
                .jsonPath("$.timestamp").value(ts -> {
                    String value = ts.toString();
                    assertThat(value).endsWith("Z");
                    assertThat(Instant.parse(value)).isNotNull();
                });
    }

    @Test
    void postAndDeleteHealthThroughGatewayContextReturnMethodNotAllowed() {
        WebTestClient client = WebTestClient.bindToApplicationContext(applicationContext).build();

        client.post().uri("/api/v1/health")
                .exchange()
                .expectStatus().isEqualTo(405);

        client.delete().uri("/api/v1/health")
                .exchange()
                .expectStatus().isEqualTo(405);
    }

    @Test
    void unroutedHealthSubpathsReturnNotFound() {
        WebTestClient client = WebTestClient.bindToApplicationContext(applicationContext).build();

        client.get().uri("/api/v1/health/internal")
                .exchange()
                .expectStatus().isNotFound();

        client.get().uri("/api/v1/health/")
                .exchange()
                .expectStatus().isNotFound();
    }
}
