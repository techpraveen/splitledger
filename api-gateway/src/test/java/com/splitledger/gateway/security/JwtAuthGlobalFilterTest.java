package com.splitledger.gateway.security;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.Iterator;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

class JwtAuthGlobalFilterTest {

    private JwtAuthGlobalFilter createFilter() {
        ObjectProvider<WebClient.Builder> provider = new ObjectProvider<>() {
            @Override
            public WebClient.Builder getObject(Object... args) {
                return WebClient.builder();
            }

            @Override
            public WebClient.Builder getIfAvailable() {
                return WebClient.builder();
            }

            @Override
            public WebClient.Builder getIfUnique() {
                return WebClient.builder();
            }

            @Override
            public WebClient.Builder getObject() {
                return WebClient.builder();
            }

            @Override
            public Iterator<WebClient.Builder> iterator() {
                return java.util.List.of(WebClient.builder()).iterator();
            }
        };
        return new JwtAuthGlobalFilter(provider, "http://localhost:9081");
    }

    @Test
    void allowsUnauthenticatedGetHealth() {
        JwtAuthGlobalFilter filter = createFilter();
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/health").build());
        AtomicBoolean chainCalled = new AtomicBoolean(false);
        GatewayFilterChain chain = ex -> {
            chainCalled.set(true);
            return Mono.empty();
        };

        StepVerifier.create(filter.filter(exchange, chain)).verifyComplete();

        assertThat(chainCalled).isTrue();
    }

    @Test
    void allowsGetHealthEvenWithMalformedAuthorizationHeader() {
        JwtAuthGlobalFilter filter = createFilter();
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/health")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer invalid.token")
                        .build());
        AtomicBoolean chainCalled = new AtomicBoolean(false);
        GatewayFilterChain chain = ex -> {
            chainCalled.set(true);
            return Mono.empty();
        };

        StepVerifier.create(filter.filter(exchange, chain)).verifyComplete();

        assertThat(chainCalled).isTrue();
    }

    @Test
    void rejectsUnauthenticatedHealthSubpathAndTrailingSlash() {
        JwtAuthGlobalFilter filter = createFilter();

        for (String path : new String[]{"/api/v1/health/internal", "/api/v1/health/"}) {
            MockServerWebExchange exchange = MockServerWebExchange.from(
                    MockServerHttpRequest.get(path).build());
            AtomicBoolean chainCalled = new AtomicBoolean(false);
            GatewayFilterChain chain = (ServerWebExchange ex) -> {
                chainCalled.set(true);
                return Mono.empty();
            };

            StepVerifier.create(filter.filter(exchange, chain)).verifyComplete();

            assertThat(chainCalled).as("chainCalled for %s", path).isFalse();
            assertThat(exchange.getResponse().getStatusCode())
                    .as("status for %s", path)
                    .isEqualTo(HttpStatus.UNAUTHORIZED);
        }
    }

    @Test
    void rejectsUnauthenticatedPostHealth() {
        JwtAuthGlobalFilter filter = createFilter();
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.post("/api/v1/health").build());
        AtomicBoolean chainCalled = new AtomicBoolean(false);
        GatewayFilterChain chain = ex -> {
            chainCalled.set(true);
            return Mono.empty();
        };

        StepVerifier.create(filter.filter(exchange, chain)).verifyComplete();

        assertThat(chainCalled).isFalse();
        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void rejectsUnauthenticatedProtectedApiRoute() {
        JwtAuthGlobalFilter filter = createFilter();
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/expenses").build());
        AtomicBoolean chainCalled = new AtomicBoolean(false);
        GatewayFilterChain chain = ex -> {
            chainCalled.set(true);
            return Mono.empty();
        };

        StepVerifier.create(filter.filter(exchange, chain)).verifyComplete();

        assertThat(chainCalled).isFalse();
        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }
}
