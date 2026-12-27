package com.splitledger.gateway.security;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
@Component @Slf4j
public class JwtAuthGlobalFilter implements GlobalFilter, Ordered {
    private final WebClient webClient;
    private final String authUrl;
    private final AtomicReference<PublicKey> keyCache = new AtomicReference<>();
    public JwtAuthGlobalFilter(org.springframework.beans.factory.ObjectProvider<WebClient.Builder> b, @Value("${app.services.auth-url}") String u) { this.webClient = b.getIfAvailable(WebClient::builder).build(); this.authUrl = u; }
    @Override public Mono<Void> filter(ServerWebExchange ex, GatewayFilterChain chain) {
        String p = ex.getRequest().getURI().getPath();
        if (ex.getRequest().getMethod() == HttpMethod.OPTIONS
                || p.startsWith("/api/v1/auth/")
                || p.startsWith("/actuator/")
                || (ex.getRequest().getMethod() == HttpMethod.GET && p.equals("/api/v1/health"))) {
            return chain.filter(ex);
        }
        String h = ex.getRequest().getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
        String token = (h != null && h.startsWith("Bearer ")) ? h.substring(7) : null;
        if (token == null && p.equals("/api/v1/notifications/stream")) {
            token = ex.getRequest().getQueryParams().getFirst("token");
        }
        if (token == null || token.isBlank()) { ex.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED); return ex.getResponse().setComplete(); }
        final String jwt = token;
        return key().flatMap(pk -> {
            try {
                Claims c = Jwts.parser().verifyWith(pk).build().parseSignedClaims(jwt).getPayload();
                ServerHttpRequest r = ex.getRequest().mutate().headers(hd -> { hd.remove("X-User-Id"); hd.remove("X-User-Email"); if (c.getSubject() != null) hd.set("X-User-Id", c.getSubject()); if (c.get("email", String.class) != null) hd.set("X-User-Email", c.get("email", String.class)); }).build();
                return chain.filter(ex.mutate().request(r).build());
            } catch (Exception e) { ex.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED); return ex.getResponse().setComplete(); }
        });
    }
    private Mono<PublicKey> key() {
        if (keyCache.get() != null) return Mono.just(keyCache.get());
        return webClient.get().uri(authUrl + "/api/v1/auth/public-key").retrieve().bodyToMono(new ParameterizedTypeReference<Map<String, String>>() {}).map(b -> {
            try { PublicKey k = KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(b.get("publicKey")))); keyCache.set(k); return k; } catch (Exception e) { throw new RuntimeException(e); }
        });
    }
    @Override public int getOrder() { return -100; }
}
