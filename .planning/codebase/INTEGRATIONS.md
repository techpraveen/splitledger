# External Integrations

**Analysis Date:** 2026-12-27

## Databases

**Primary RDBMS (Database-per-Service on MySQL 8.0):**
- Provisioned locally in `compose.yaml` (`mysql:8.0`, container port `3306` mapped to host `3308`) and initialized by `docker/init-databases.sql` with `utf8mb4` / `utf8mb4_unicode_ci`.
- All 4 domain services use Spring Data JPA (`spring.jpa.open-in-view: false`, `spring.jpa.hibernate.ddl-auto: validate`), Flyway (`spring.flyway.enabled: true`, `baseline-on-migrate: true`), `mysql-connector-j`, and HikariCP (`maximum-pool-size: 5`, `minimum-idle: 1` in `application-dev.yml`).

| Service | Database Name | Migrations (`src/main/resources/db/migration/`) | Tables |
|---------|---------------|--------------------------------------------------|--------|
| `auth-user-service` | `splitledger_auth_db` | `V1__create_auth_tables.sql`, `V2__add_user_avatar_url.sql` | `users`, `expense_groups`, `group_members`, `user_devices` |
| `expense-ledger-service` | `splitledger_ledger_db` | `V1__create_ledger_tables.sql` | `expenses`, `expense_splits` |
| `settlement-wallet-service` | `splitledger_settlement_db` | `V1__create_settlement_tables.sql` | `settlements`, `group_ledger_entries` |
| `notification-analytics-service` | `splitledger_analytics_db` | `V1__create_notification_tables.sql`, `V2__add_notification_group_context.sql` | `notifications`, `support_tickets` |

**In-Memory Store & Distributed Locking (Redis 7.4 + Redisson 4.3.1):**
- Provisioned locally in `compose.yaml` (`redis:7.4-alpine` on port `6379`); Render deployment enables TLS via `SPRING_DATA_REDIS_SSL_ENABLED: "true"` (`render.yaml`).
- `auth-user-service` (`StringRedisTemplate` with `spring.data.redis.repositories.enabled: false` in `auth-user-service/src/main/resources/application.yml`):
  - `auth:refresh:{userId}:{tokenId}` — SHA-256 hash of refresh token (`JwtService.java`, TTL `604800000` ms / 7 days).
  - `auth:blacklist:{jti}` — Revoked access token JTI (`JwtService.java`, TTL = remaining token lifetime).
  - `reg:pending:{email}` / `otp:rate:{email}` — Signup OTP hash, attempt counter (max 5), and request rate limit (max 3 per 15 min; 10 min OTP TTL in `AuthService.java`).
  - `pwdreset:pending:{email}` / `pwdreset:rate:{email}` — Password reset OTP hash, attempt counter, and rate limit (`AuthService.java`).
- `settlement-wallet-service` (`RedissonClient` via `redisson-spring-boot-starter:4.3.1`):
  - Distributed lock `lock:settlement:{settlementId}` acquired via `tryLock(5, 10, TimeUnit.SECONDS)` during `SettlementService.claimPayment` and `SettlementService.verifySettlement` (`settlement-wallet-service/src/main/java/com/splitledger/settlement/service/SettlementService.java`).
- `api-gateway` declares `spring-boot-starter-data-redis-reactive` in `api-gateway/pom.xml` (no active Redis keys or rate-limiter config are wired in gateway code or YAML).

## Messaging / Kafka

**Broker & Serialization:**
- Local broker: `apache/kafka:3.8.0` in KRaft mode (`compose.yaml`, `9092:9092` external, `kafka:29092` internal, `9093` controller).
- Local inspection UI: `provectuslabs/kafka-ui:latest` on port `8090` (`compose.yaml`).
- Cloud/PaaS Kafka (`render.yaml`): Configured for `SASL_SSL` with `SASL_MECHANISM: PLAIN` via `SPRING_KAFKA_BOOTSTRAP_SERVERS` and `SPRING_KAFKA_PROPERTIES_SASL_JAAS_CONFIG`.
- Serialization: `StringSerializer`/`StringDeserializer` for keys (`groupId` used as partition key); `JacksonJsonSerializer`/`JacksonJsonDeserializer` in `KafkaTopicConfig.java` (`expense-ledger-service`, `settlement-wallet-service`, `notification-analytics-service`) and `JsonSerializer`/`JsonDeserializer` in `application-dev.yml`, with `auto-offset-reset: earliest` and trusted package `com.splitledger.events`.

**Topics & Event Contracts (`common-events`):**
- Topic constants defined in `common-events/src/main/java/com/splitledger/events/KafkaTopics.java`:
  - `expense.events` (`KAFKA_TOPIC_EXPENSE_EVENTS`)
  - `settlement.events` (`KAFKA_TOPIC_SETTLEMENT_EVENTS`)
  - `expense.events.dlt` / `settlement.events.dlt` (constants declared in `KafkaTopics.java`; no DLT producer/consumer handlers are wired in service code)
- Event payloads:
  - `ExpenseEvent` (`common-events/src/main/java/com/splitledger/events/ExpenseEvent.java`) containing `List<SplitSharePayload>` (`SplitSharePayload.java`).
  - `SettlementEvent` (`common-events/src/main/java/com/splitledger/events/SettlementEvent.java`).

**Producers & Consumers:**
- `expense-ledger-service`: `ExpenseLedgerService` publishes `EXPENSE_CREATED` to `expense.events`.
- `settlement-wallet-service`:
  - `SettlementService` publishes `SETTLEMENT_INITIATED`, `SETTLEMENT_CLAIM_SUBMITTED`, `SETTLEMENT_COMPLETED`, and `SETTLEMENT_REJECTED` to `settlement.events`.
  - `ExpenseEventConsumer` (`groupId: settlement-balance-cg`) consumes `expense.events` and writes idempotent `GroupLedgerEntry` deltas (`existsBySourceIdAndUserIdAndEntryType`).
- `notification-analytics-service`:
  - `NotificationDispatchService` (`groupId: analytics-notify-cg`) consumes both `settlement.events` and `expense.events` to persist `AppNotification` rows, send SMTP emails, and push real-time SSE `sync` events.

## Auth / JWT

**Asymmetric RS256 JWT Architecture:**
- **Token Issuer (`auth-user-service/src/main/java/com/splitledger/auth/service/JwtService.java`):**
  - Signs access tokens with `RS256` (`io.jsonwebtoken:jjwt-api:0.13.0`), setting `jti`, `sub` (user ID), and `email` claim.
  - Access token expiration: `900000` ms (15 minutes); refresh token expiration: `604800000` ms (7 days) (`auth-user-service/src/main/resources/application.yml`).
  - Loads Base64 PKCS#8 private key and X.509 public key from `splitledger.jwt.private-key` / `splitledger.jwt.public-key` (`SPLITLEDGER_JWT_PRIVATE_KEY`, `SPLITLEDGER_JWT_PUBLIC_KEY`), or auto-generates an ephemeral RS256 keypair on startup if unset.
  - Exposes public key via `GET /api/v1/auth/public-key` (`AuthController.java`).
- **Gateway Verification (`api-gateway/src/main/java/com/splitledger/gateway/security/JwtAuthGlobalFilter.java`):**
  - `GlobalFilter` (`order = -100`) fetches the RSA public key from `${app.services.auth-url}/api/v1/auth/public-key` via `WebClient` and caches it in an `AtomicReference<PublicKey>`.
  - Permits `OPTIONS` preflight, `/api/v1/auth/**`, and `/actuator/**` without JWT.
  - Extracts JWT from `Authorization: Bearer <token>` header, or `?token=` query parameter specifically for `/api/v1/notifications/stream` (SSE `EventSource`).
  - Strips any client-supplied `X-User-Id` / `X-User-Email` headers and injects verified `X-User-Id` (`SplitLedgerHeaders.USER_ID`) and `X-User-Email` (`SplitLedgerHeaders.USER_EMAIL`) downstream.
- **Downstream Security (`auth-user-service/src/main/java/com/splitledger/auth/config/SecurityConfig.java`):**
  - Stateless Spring Security (`SessionCreationPolicy.STATELESS`), CSRF disabled, `BCryptPasswordEncoder`, and `anyRequest().permitAll()` (trusts gateway-injected `X-User-Id` header).

**Google OAuth 2.0:**
- `auth-user-service/src/main/java/com/splitledger/auth/service/AuthService.java` verifies Google ID tokens via `GoogleIdTokenVerifier` (`com.google.api-client:google-api-client:2.7.2`, `NetHttpTransport`, `GsonFactory`) against `${splitledger.google.client-id}` (`GOOGLE_CLIENT_ID`) at `POST /api/v1/auth/google`.

## Gateway / Routing

**Reverse Proxy (`Caddyfile`):**
- `caddy:2.8-alpine` terminates HTTP/HTTPS on ports `80` and `443` for `${DOMAIN_NAME:localhost}`, enables `gzip`, and reverse-proxies `/api/*` and `/actuator/health` to `api-gateway:8080`.

**API Gateway Routes (`api-gateway/src/main/resources/application.yml`):**
- Spring Cloud Gateway Server WebFlux (`port: 8080`) with permissive wildcard CORS (`allowedOriginPatterns: "*"`, `allowedMethods: "*"`, `allowedHeaders: "*"`):
  - `auth-public-route`: `/api/v1/auth/**` -> `${AUTH_SERVICE_URL:http://localhost:9081}`
  - `user-group-route`: `/api/v1/users/**`, `/api/v1/groups/**` -> `${AUTH_SERVICE_URL:http://localhost:9081}`
  - `expense-ledger-route`: `/api/v1/expenses/**` -> `${LEDGER_SERVICE_URL:http://localhost:9082}`
  - `settlement-wallet-route`: `/api/v1/settlements/**` -> `${SETTLEMENT_SERVICE_URL:http://localhost:9083}`
  - `notification-support-route`: `/api/v1/notifications/**`, `/api/v1/support/**` -> `${NOTIFY_SERVICE_URL:http://localhost:9084}`

**Synchronous Inter-Service HTTP (`RestClient`) & Real-Time SSE:**
- `auth-user-service` (`UserGroupService.java`) calls `GET ${app.services.settlement-url}/api/v1/settlements/users/{userId}/deletion-eligibility` (default `http://settlement-wallet-service:9083`) before allowing permanent account deletion.
- `notification-analytics-service` (`NotificationDispatchService.java`) uses a Spring `RestClient` bean (`NotificationAnalyticsServiceApplication.java`) to call:
  - `GET ${app.services.auth-url}/api/v1/users/{id}`
  - `GET ${app.services.auth-url}/api/v1/groups/{id}`
  - `GET http://settlement-wallet-service:9083/api/v1/settlements/group/{groupId}` (hardcoded Compose service URL for UTR lookup).
- `notification-analytics-service` (`NotificationController.java`, `SseRegistryService.java`) exposes `GET /api/v1/notifications/stream` (`text/event-stream`) using Spring MVC `SseEmitter(0L)` backed by an in-memory `ConcurrentHashMap<String, CopyOnWriteArrayList<SseEmitter>>`, emitting `connected` and `sync` events with `Cache-Control: no-cache, no-transform` and `X-Accel-Buffering: no`.

## Monitoring / Logging

**Health & Metrics:**
- `spring-boot-starter-actuator` is included in all 5 service POMs (`api-gateway`, `auth-user-service`, `expense-ledger-service`, `settlement-wallet-service`, `notification-analytics-service`).
- `/actuator/health` is routed publicly in `Caddyfile` and `/actuator/**` is exempted from JWT checks in `JwtAuthGlobalFilter.java`.
- No Micrometer Prometheus exporter, OpenTelemetry, or Sentry SDKs are present.

**Logging:**
- SLF4J / Logback (Spring Boot default + Lombok `@Slf4j` in `JwtAuthGlobalFilter.java`, `OtpMailService.java`, `NotificationDispatchService.java`, `SseRegistryService.java`).
- Local runtime logs are present under `logs/` (`auth.log`, `gateway.log`, `ledger.log`, `notify.log`, `settlement.log`).

## Third-Party / PaaS Integrations

**SMTP Email (`spring-boot-starter-mail` / `JavaMailSender`):**
- Configured for Gmail SMTP (`smtp.gmail.com:587`, `mail.smtp.auth: true`, `mail.smtp.starttls.enable: true`) in `auth-user-service/src/main/resources/application-dev.yml` and `notification-analytics-service/src/main/resources/application-dev.yml` using `MAIL_USERNAME` and `MAIL_APP_PASSWORD`.
- `auth-user-service` (`OtpMailService.java`): Sends 6-digit signup and password-reset OTPs; falls back to logging the OTP when `spring.mail.username` is blank.
- `notification-analytics-service` (`NotificationDispatchService.java`): Sends settlement claim/completion/rejection emails (with `${app.frontend-url}/settlements/{id}` retry links) and forwards support tickets to `${app.support-email}`.

**UPI Deep Links:**
- `SettlementService.buildUpiDeepLink` (`settlement-wallet-service/src/main/java/com/splitledger/settlement/service/SettlementService.java`) generates `upi://pay?pa=...&pn=...&am=...&cu=...&tn=...` links for P2P UPI apps; payment verification relies on user-submitted 12-digit UTR references rather than a payment gateway webhook/API.

**Render PaaS (`render.yaml`):**
- Blueprint configures 5 Render Web Services (`splitledger-gateway`, `splitledger-auth`, `splitledger-ledger`, `splitledger-settlement`, `splitledger-notify`) backed by external managed MySQL, TLS Redis, and `SASL_SSL` Kafka services, with inter-service gateway routing over `https://splitledger-*.onrender.com`.

**Device Push Token Schema (Stubbed):**
- `auth-user-service` defines `user_devices` (`V1__create_auth_tables.sql`), `UserDevice.java`, `DevicePlatform.java` (`WEB`, `ANDROID`, `IOS`), and `UserDeviceRepository.java`, but no FCM/APNs or Web Push client integration is currently implemented.

---

*Integration audit: 2026-12-27*
