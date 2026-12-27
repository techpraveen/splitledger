# Codebase Concerns

**Analysis Date:** 2026-12-27

## Security & Secrets Hygiene

### Missing Downstream Service Authentication & Spoofable `X-User-Id` Header
- **Issue:** Downstream microservices perform no authentication or gateway-origin verification. `auth-user-service/src/main/java/com/splitledger/auth/config/SecurityConfig.java` sets `auth.anyRequest().permitAll()`, while `expense-ledger-service`, `settlement-wallet-service`, and `notification-analytics-service` have no Spring Security or internal signature filter. All controllers (`UserGroupController`, `ExpenseController`, `SettlementController`, `NotificationController`) blindly trust `@RequestHeader(SplitLedgerHeaders.USER_ID)` (`X-User-Id`).
- **Files:** `auth-user-service/src/main/java/com/splitledger/auth/config/SecurityConfig.java`, `auth-user-service/src/main/java/com/splitledger/auth/controller/UserGroupController.java`, `expense-ledger-service/src/main/java/com/splitledger/ledger/controller/ExpenseController.java`, `settlement-wallet-service/src/main/java/com/splitledger/settlement/controller/SettlementController.java`, `notification-analytics-service/src/main/java/com/splitledger/notify/controller/NotificationController.java`, `render.yaml`, `compose.yaml`
- **Impact:** In `render.yaml`, every backend service is deployed as a publicly reachable `type: web` service (`https://splitledger-auth.onrender.com`, `https://splitledger-ledger.onrender.com`, `https://splitledger-settlement.onrender.com`, `https://splitledger-notify.onrender.com`), and `compose.yaml` publishes ports `9081`–`9084` directly on the host. Any client bypassing `api-gateway` can spoof `X-User-Id` to read data, create expenses, or initiate/verify settlements as any user.
- **Fix:** Validate JWTs at each downstream service (or require a shared signed internal gateway token / private network isolation) and restrict direct public ingress to downstream services in `render.yaml` and `compose.yaml`.

### JWT Access-Token Blacklist Ignored at Gateway & Incomplete Logout
- **Issue:** `JwtService.blacklistAccessToken` writes `"auth:blacklist:" + claims.getId()` to Redis on `POST /api/v1/auth/logout`, but `JwtAuthGlobalFilter` never queries Redis for blacklisted `jti` values—even though `api-gateway/pom.xml` declares `spring-boot-starter-data-redis-reactive`. Additionally, logout does not revoke active refresh tokens (`auth:refresh:{userId}:{tokenId}`), and `blacklistAccessToken` throws an unhandled exception if given an expired or malformed token.
- **Files:** `auth-user-service/src/main/java/com/splitledger/auth/service/JwtService.java`, `auth-user-service/src/main/java/com/splitledger/auth/controller/AuthController.java`, `api-gateway/src/main/java/com/splitledger/gateway/security/JwtAuthGlobalFilter.java`, `api-gateway/pom.xml`
- **Impact:** Logged-out access tokens remain valid until their 15-minute expiration (`access-expiration-ms: 900000`), and stolen refresh tokens remain usable after logout.
- **Fix:** Check `auth:blacklist:{jti}` in `JwtAuthGlobalFilter` via `ReactiveStringRedisTemplate`, revoke user refresh tokens on logout, and catch `JwtException` in `blacklistAccessToken`.

### IDOR & Missing Group Membership Authorization
- **Issue:** Multiple authenticated endpoints accept resource IDs (`userId`, `groupId`) without checking caller ownership or group membership:
  - `GET /api/v1/users/{userId}` returns PII (`fullName`, `email`, `upiId`, `avatarUrl`, `phoneNumber`) for any user ID.
  - `GET /api/v1/groups/{groupId}` returns group details, `inviteCode`, and all members' PII without verifying `X-User-Id` is a member.
  - `POST /api/v1/expenses` does not verify that `X-User-Id`, `req.paidByUserId()`, or split `userId`s belong to `req.groupId()`; `GET /api/v1/expenses/group/{groupId}` and `/balances` do not verify group membership.
  - `GET /api/v1/settlements/group/{groupId}`, `/balances`, and `/simplified` lack group membership checks.
  - `GET /api/v1/settlements/users/{userId}/deletion-eligibility` is an internal endpoint routed publicly via `Path=/api/v1/settlements/**` in `api-gateway/src/main/resources/application.yml`, exposing any user's `totalOwed`, `totalToReceive`, and `openSettlements` to any authenticated user.
- **Files:** `auth-user-service/src/main/java/com/splitledger/auth/controller/UserGroupController.java`, `expense-ledger-service/src/main/java/com/splitledger/ledger/controller/ExpenseController.java`, `settlement-wallet-service/src/main/java/com/splitledger/settlement/controller/SettlementController.java`, `api-gateway/src/main/resources/application.yml`
- **Impact:** Any authenticated user can enumerate other users' PII, group invite codes, expenses, and financial balances, or inject expenses into arbitrary groups.
- **Fix:** Enforce group membership checks on all group-scoped endpoints, restrict `deletion-eligibility` to internal calls or caller-owned `userId`, and mask/scope user lookup fields.

### Unverified `payeeUpiId` in Settlement Initiation & Global Idempotency Key Collision
- **Issue:** `SettlementService.initiateSettlement` accepts `payeeUpiId` and `payeeName` directly from the client request to construct `upi://pay?pa=...` deep links without validating against the payee's registered profile or group membership. Additionally, `settlements.idempotency_key` is globally unique across the table (`UNIQUE KEY uk_settlement_idempotency (idempotency_key)`), and `findByIdempotencyKey` returns the matched settlement without verifying `payerId` or payload equivalence.
- **Files:** `settlement-wallet-service/src/main/java/com/splitledger/settlement/service/SettlementService.java`, `settlement-wallet-service/src/main/resources/db/migration/V1__create_settlement_tables.sql`
- **Impact:** A client can generate a UPI payment deep link pointing to an arbitrary VPA, or collide on another user's `Idempotency-Key` and read their `SettlementResponse`.
- **Fix:** Resolve `payeeUpiId` and `payeeName` from `auth-user-service` (or verify membership/match) on the server, and scope idempotency keys to `(payer_id, idempotency_key)` with request payload validation.

### JWT Query-Parameter Leakage, Ephemeral Keys, & Unbounded Public-Key Cache
- **Issue:** `JwtAuthGlobalFilter` accepts JWTs in the `?token=` query parameter for `/api/v1/notifications/stream`. It also fetches the RSA public key once from `/api/v1/auth/public-key` and caches it forever in `AtomicReference<PublicKey> keyCache` with no TTL or `kid` rotation. Meanwhile, `JwtService.loadOrGenerateKeyPair` falls back to generating an ephemeral RS256 keypair if `splitledger.jwt.private-key` or `public-key` is blank.
- **Files:** `api-gateway/src/main/java/com/splitledger/gateway/security/JwtAuthGlobalFilter.java`, `auth-user-service/src/main/java/com/splitledger/auth/service/JwtService.java`
- **Impact:** Access tokens in query strings are recorded in HTTP access logs (`Caddyfile`, proxies, browsers). If `auth-user-service` restarts with an ephemeral keypair (or rotates keys), `api-gateway` rejects all requests with `401 Unauthorized` until restarted.
- **Fix:** Use short-lived one-time SSE ticket tokens or `fetch`-based `Authorization` headers instead of raw JWT query params; fail fast on missing JWT keys in non-dev profiles; add `kid`/TTL-based key refresh in `JwtAuthGlobalFilter`.

### Plaintext OTP Logging, Email Enumeration, & Google `email_verified` Check
- **Issue:** `OtpMailService.sendSignupOtp` logs the plaintext OTP at `WARN` level whenever `spring.mail.username` is blank, with no environment/profile restriction. `AuthService.initiateRegistration` and `initiatePasswordReset` return distinct errors revealing whether an email is registered, and `initiatePasswordReset` reuses `sendSignupOtp`. `AuthService.loginWithGoogle` links accounts and sets `verified = true` by email without checking `payload.getEmailVerified()`.
- **Files:** `auth-user-service/src/main/java/com/splitledger/auth/service/OtpMailService.java`, `auth-user-service/src/main/java/com/splitledger/auth/service/AuthService.java`
- **Impact:** Missing mail config in staging/production leaks live OTPs to `logs/auth.log` / stdout; attackers can enumerate registered emails; unverified Google email claims could link to existing accounts.
- **Fix:** Gate dev OTP logging strictly to local dev, unify registration/reset responses or mitigate enumeration, add a dedicated password-reset email template, and assert `Boolean.TRUE.equals(payload.getEmailVerified())`.

### Permissive CORS, Unauthenticated Actuator, & Secrets/Defaults Hygiene
- **Issue:**
  - `api-gateway/src/main/resources/application.yml` configures global wildcard CORS (`allowedOriginPatterns: "*"`, `allowedMethods: "*"`, `allowedHeaders: "*"`).
  - `JwtAuthGlobalFilter` skips authentication for `/actuator/**`.
  - `KafkaTopicConfig` in `settlement-wallet-service` and `notification-analytics-service` calls `deserializer.addTrustedPackages("com.splitledger.events", "*")`, negating deserialization package allowlisting.
  - `notification-analytics-service/src/main/resources/application.yml` defaults `app.support-email` to a personal email (`techpraveen999+support@gmail.com`).
  - `.env` exists in the workspace root (excluded by `.gitignore`, not tracked by git), while `.env.example` omits required security variables (`JWT_PRIVATE_KEY`, `JWT_PUBLIC_KEY`, `GOOGLE_CLIENT_ID`). Hardcoded dev DB credentials (`splitledger` / `splitledger_pass`, `rootpassword`) appear in `compose.yaml` and all `application-dev.yml` files.
- **Files:** `api-gateway/src/main/resources/application.yml`, `api-gateway/src/main/java/com/splitledger/gateway/security/JwtAuthGlobalFilter.java`, `settlement-wallet-service/src/main/java/com/splitledger/settlement/config/KafkaTopicConfig.java`, `notification-analytics-service/src/main/java/com/splitledger/notify/config/KafkaTopicConfig.java`, `notification-analytics-service/src/main/resources/application.yml`, `compose.yaml`, `.env`, `.env.example`
- **Fix:** Restrict CORS origins to `APP_FRONTEND_URL`, expose only `/actuator/health`, remove `"*"` from `addTrustedPackages`, replace the personal default support email, and document all required env vars in `.env.example`.

---

## Reliability & Error Handling

### Distributed Lock Released Before `@Transactional` Commit
- **Issue:** `SettlementService.claimPayment` and `verifySettlement` are annotated with `@Transactional`, acquire a Redisson `RLock` (`"lock:settlement:" + settlementId`) inside the method body, and release it in a `finally` block before the Spring transaction proxy commits to MySQL. `Settlement` also lacks an `@Version` optimistic locking column.
- **Files:** `settlement-wallet-service/src/main/java/com/splitledger/settlement/service/SettlementService.java`, `settlement-wallet-service/src/main/java/com/splitledger/settlement/entity/Settlement.java`
- **Impact:** A second concurrent request can acquire the Redisson lock in the window between `lock.unlock()` and MySQL commit, reading stale `Settlement.status` and causing double verification or lost state updates.
- **Fix:** Acquire and release `RLock` outside the `@Transactional` boundary (e.g., in a facade/non-transactional wrapper or using `TransactionTemplate`) and add `@Version` to `Settlement`.

### Fire-and-Forget Kafka Publishing Inside DB Transactions (No Outbox)
- **Issue:** `ExpenseLedgerService.createExpense` and `SettlementService` (`initiateSettlement`, `claimPayment`, `verifySettlement`) save to MySQL and call `kafkaTemplate.send(...)` asynchronously inside `@Transactional` without awaiting broker acknowledgement or using a transactional outbox.
- **Files:** `expense-ledger-service/src/main/java/com/splitledger/ledger/service/ExpenseLedgerService.java`, `settlement-wallet-service/src/main/java/com/splitledger/settlement/service/SettlementService.java`
- **Impact:** If Kafka is unavailable or rejects a message, the MySQL transaction still commits, leaving `settlement-wallet-service` balances and `notification-analytics-service` notifications permanently out of sync with `expense-ledger-service`.
- **Fix:** Implement a transactional outbox table per producer service or use `TransactionSynchronizationManager` / synchronous acks with retry/compensation.

### Missing Kafka Consumer Error Handling & Dead-Letter Topics (DLT)
- **Issue:** `common-events/src/main/java/com/splitledger/events/KafkaTopics.java` defines `EXPENSE_EVENTS_DLT` (`expense.events.dlt`) and `SETTLEMENT_EVENTS_DLT` (`settlement.events.dlt`), but neither `settlement-wallet-service` nor `notification-analytics-service` configures a `DefaultErrorHandler` or `DeadLetterPublishingRecoverer` on `ConcurrentKafkaListenerContainerFactory`.
- **Files:** `common-events/src/main/java/com/splitledger/events/KafkaTopics.java`, `settlement-wallet-service/src/main/java/com/splitledger/settlement/config/KafkaTopicConfig.java`, `notification-analytics-service/src/main/java/com/splitledger/notify/config/KafkaTopicConfig.java`
- **Impact:** Any deserialization error (`JsonDeserializer`), `UUID.fromString` failure, or DB constraint exception stalls the consumer partition in an endless retry loop.
- **Fix:** Configure `ErrorHandlingDeserializer` and a `DefaultErrorHandler` backed by `DeadLetterPublishingRecoverer` targeting the `.dlt` topics.

### Non-Idempotent Notification Consumers, Long-Running DB Transactions, & `VARCHAR(500)` Truncation
- **Issue:**
  - `NotificationDispatchService.onSettlementEvent` and `onExpenseEvent` ignore `event.eventId()`, so Kafka redeliveries create duplicate `AppNotification` rows and duplicate emails.
  - Both `@KafkaListener` methods are `@Transactional` while making multiple synchronous HTTP calls (`fetchGroupName`, `fetchUser`, `fetchSettlementUtr`) and synchronous SMTP `mailSender.send(...)`, holding Hikari connections (pool max `5` in `application-dev.yml`) open over external I/O.
  - `notifications.message` is `VARCHAR(500)` (`V1__create_notification_tables.sql`), while interpolated fields (`groupName` + `fullName` + `title` + `utrReference`) can exceed 500 characters.
- **Files:** `notification-analytics-service/src/main/java/com/splitledger/notify/service/NotificationDispatchService.java`, `notification-analytics-service/src/main/resources/db/migration/V1__create_notification_tables.sql`, `notification-analytics-service/src/main/resources/application-dev.yml`
- **Impact:** Duplicate alerts/emails on consumer rebalance, Hikari pool exhaustion under load, and `DataTruncation` exceptions crashing the Kafka listener on long expense titles or group names.
- **Fix:** Deduplicate processed events by `eventId`, perform HTTP/SMTP calls outside `@Transactional`, and truncate or widen `notifications.message`.

### Missing Timeouts on `RestClient` & Unhandled Exceptions
- **Issue:** `NotificationAnalyticsServiceApplication.restClient()` and `UserGroupService.deleteAccountPermanently` instantiate `RestClient.create()` without connect/read timeouts. `JwtAuthGlobalFilter.key()` propagates unhandled `WebClient` exceptions as HTTP 500 if `auth-user-service` is down. `SettlementController` lacks `@ExceptionHandler(IllegalStateException.class)` (unlike `UserGroupController`), turning Redisson lock timeouts into HTTP 500. `AuthService.verifyRegistration` and `resetPassword` increment Redis `attempts` non-atomically.
- **Files:** `notification-analytics-service/src/main/java/com/splitledger/notify/NotificationAnalyticsServiceApplication.java`, `auth-user-service/src/main/java/com/splitledger/auth/service/UserGroupService.java`, `api-gateway/src/main/java/com/splitledger/gateway/security/JwtAuthGlobalFilter.java`, `settlement-wallet-service/src/main/java/com/splitledger/settlement/controller/SettlementController.java`, `auth-user-service/src/main/java/com/splitledger/auth/service/AuthService.java`
- **Fix:** Configure `ClientHttpRequestFactory` timeouts on `RestClient`, map `IllegalStateException` to `409`/`503` via shared `@RestControllerAdvice`, and use atomic Lua/Redis scripts for OTP attempt verification.

### Cross-Service Orphaned Data on Account Deletion
- **Issue:** `UserGroupService.deleteAccountPermanently` checks settlement eligibility via HTTP against `settlement-wallet-service` and deletes the user in `splitledger_auth_db`, but does not propagate deletion/anonymization to `expense-ledger-service`, `settlement-wallet-service`, or `notification-analytics-service` (and is subject to a TOCTOU race if an expense/settlement is created concurrently).
- **Files:** `auth-user-service/src/main/java/com/splitledger/auth/service/UserGroupService.java`
- **Impact:** Historical expenses, ledger entries, and support tickets retain dangling `userId` references; subsequent lookups in `UserGroupService.getGroupDetails` or `NotificationDispatchService.fetchUser` degrade or fail.
- **Fix:** Implement soft-delete/anonymization with a user-deleted domain event instead of hard-deleting `users` rows referenced across services.

---

## Architecture & Scaling Risks

### Single-Instance In-Memory SSE Registry (`SseRegistryService`)
- **Issue:** `SseRegistryService` stores active `SseEmitter` instances in a process-local `ConcurrentHashMap<String, CopyOnWriteArrayList<SseEmitter>>` with `new SseEmitter(0L)` (no timeout, no max-emitters-per-user cap, no periodic heartbeat). `pushSync` only catches `IOException`, leaving `IllegalStateException` (from already-completed emitters) unhandled.
- **Files:** `notification-analytics-service/src/main/java/com/splitledger/notify/service/SseRegistryService.java`
- **Impact:** `notification-analytics-service` cannot scale horizontally across multiple replicas (events pushed on one instance won't reach SSE clients connected to another), reverse proxies (`Caddyfile`, Render) drop idle connections without keepalives, and a single stale emitter throwing `IllegalStateException` aborts `pushSync` for remaining recipients.
- **Fix:** Fan out sync events via Redis Pub/Sub across instances, emit periodic SSE heartbeat comments, cap emitters per user, and catch `Exception` in `pushSync`.

### Hardcoded Service URL in Business Logic
- **Issue:** `NotificationDispatchService.fetchSettlementUtr` hardcodes `http://settlement-wallet-service:9083/api/v1/settlements/group/{groupId}` instead of using a configurable property. Similarly, `UserGroupService` defaults `app.services.settlement-url` to `http://settlement-wallet-service:9083`, which is absent from `auth-user-service/src/main/resources/application.yml`.
- **Files:** `notification-analytics-service/src/main/java/com/splitledger/notify/service/NotificationDispatchService.java`, `auth-user-service/src/main/java/com/splitledger/auth/service/UserGroupService.java`, `auth-user-service/src/main/resources/application.yml`
- **Impact:** `fetchSettlementUtr` fails in local dev (where the service runs on `localhost:9083`) and in Render PaaS (`https://splitledger-settlement.onrender.com`), silently omitting UTR references from notification emails/messages.
- **Fix:** Externalize `app.services.settlement-url` in both `application.yml` files and wire it in `compose.yaml` and `render.yaml` (or include `utrReference` in `SettlementEvent`).

### Unbounded Queries, N+1 Patterns, Missing Indexes, & Unbounded Avatar Blobs
- **Issue:**
  - `UserGroupService.getUserGroups` calls `getGroupDetails` per group, which loops over members calling `userRepository.findById(...)` individually (N+1 queries).
  - `ExpenseRepository.findByGroupIdOrderByCreatedAtDesc`, `SettlementRepository.findByGroupIdOrderByCreatedAtDesc`, `GroupLedgerEntryRepository.findByGroupId`, and `AppNotificationRepository.findByUserIdOrderByCreatedAtDesc` return unpaginated full-history lists and recompute balances/debts in memory.
  - `group_ledger_entries.user_id` has no index (`V1__create_settlement_tables.sql` indexes only `group_id`), causing full table scans in `SettlementService.checkUserDeletionEligibility` (`findByUserId`).
  - `NotificationDispatchService.getUserNotifications` invokes synchronous HTTP `fetchGroupName` inside a `@Transactional(readOnly = true)` loop whenever `groupName` is missing.
  - `users.avatar_url` is `MEDIUMTEXT` (`V2__add_user_avatar_url.sql`) and `GroupDtos.UpdateProfileRequest.avatarUrl` has no `@Size` constraint.
- **Files:** `auth-user-service/src/main/java/com/splitledger/auth/service/UserGroupService.java`, `auth-user-service/src/main/java/com/splitledger/auth/dto/GroupDtos.java`, `auth-user-service/src/main/resources/db/migration/V2__add_user_avatar_url.sql`, `expense-ledger-service/src/main/java/com/splitledger/ledger/repository/ExpenseRepository.java`, `settlement-wallet-service/src/main/resources/db/migration/V1__create_settlement_tables.sql`, `notification-analytics-service/src/main/java/com/splitledger/notify/service/NotificationDispatchService.java`
- **Impact:** Latency, memory usage, and DB CPU degrade linearly with user/group history and large base64 avatars.
- **Fix:** Add pagination to list endpoints, batch user lookups (`findAllById`), add `INDEX idx_gle_user (user_id)` via Flyway migration, maintain materialized group balances, and enforce size/URL validation on `avatarUrl`.

### Missing Idempotency on Expense Creation & Missing Expense Lifecycle Endpoints
- **Issue:** `ExpenseController.create` ignores `SplitLedgerHeaders.IDEMPOTENCY_KEY`, and `ExpenseController` has no update, delete, or void endpoints. `ExpenseLedgerService.resolveSplits` also does not deduplicate user IDs in `equalSplitUserIds` or `customSplits`.
- **Files:** `expense-ledger-service/src/main/java/com/splitledger/ledger/controller/ExpenseController.java`, `expense-ledger-service/src/main/java/com/splitledger/ledger/service/ExpenseLedgerService.java`
- **Impact:** Client retries create duplicate expenses with no API mechanism to edit or cancel an erroneous entry.
- **Fix:** Support `Idempotency-Key` on `POST /api/v1/expenses`, validate unique split recipients, and add compensating/void expense workflows.

---

## Testing & Verification Gaps

### Complete Absence of Automated Tests Across All Modules
- **Issue:** None of the six Maven modules (`common-events`, `api-gateway`, `auth-user-service`, `expense-ledger-service`, `settlement-wallet-service`, `notification-analytics-service`) contain a `src/test/` directory or any unit/integration tests. `Dockerfile.paas` builds with `-DskipTests`.
- **Files:** `pom.xml`, `Dockerfile.paas`
- **Impact:** High-risk financial and security logic—split remainder allocation (`ExpenseLedgerService.resolveSplits`), greedy debt simplification (`SettlementService.getSimplifiedGroupDebts`), settlement state machine transitions and locking, JWT issuance/verification, and Kafka serialization/deserialization—is completely unverified against regressions.
- **Priority:** High.
- **Fix:** Add JUnit 5 + Spring Boot Test + Testcontainers (MySQL, Redis, Kafka) suites covering financial math, state transitions, auth/authorization boundaries, and event contracts, and remove `-DskipTests` from CI/CD builds.

---

## Configuration & Deployment Concerns

### Custom `KafkaTopicConfig` Overrides Silently Drop SASL_SSL Properties
- **Issue:** `KafkaTopicConfig` in `expense-ledger-service`, `settlement-wallet-service`, and `notification-analytics-service` defines custom `ProducerFactory` (and `ConsumerFactory` in the latter two) beans initialized only with `BOOTSTRAP_SERVERS_CONFIG` and `AUTO_OFFSET_RESET_CONFIG`.
- **Files:** `expense-ledger-service/src/main/java/com/splitledger/ledger/config/KafkaTopicConfig.java`, `settlement-wallet-service/src/main/java/com/splitledger/settlement/config/KafkaTopicConfig.java`, `notification-analytics-service/src/main/java/com/splitledger/notify/config/KafkaTopicConfig.java`, `render.yaml`
- **Impact:** Spring Boot's auto-configured `KafkaProperties` are bypassed, silently dropping `SPRING_KAFKA_PROPERTIES_SECURITY_PROTOCOL=SASL_SSL`, `SPRING_KAFKA_PROPERTIES_SASL_MECHANISM=PLAIN`, and `SPRING_KAFKA_PROPERTIES_SASL_JAAS_CONFIG` configured in `render.yaml`. Managed Kafka connections in production fail authentication.
- **Fix:** Remove manual `ProducerFactory`/`ConsumerFactory` beans and rely on Spring Boot auto-configuration, or merge `KafkaProperties.buildProducerProperties()` / `buildConsumerProperties()`.

### Hardcoded `spring.profiles.active: dev` & Config Split Across `application-dev.yml`
- **Issue:** All four backend services hardcode `spring.profiles.active: dev` in `application.yml`. Meanwhile, `spring.mail.*` settings and `spring.kafka.producer` / `spring.kafka.consumer` settings (`JsonSerializer`, `JsonDeserializer`, `spring.json.trusted.packages`) are defined only in `application-dev.yml`, alongside `localhost` and dev DB credentials.
- **Files:** `auth-user-service/src/main/resources/application.yml`, `auth-user-service/src/main/resources/application-dev.yml`, `expense-ledger-service/src/main/resources/application.yml`, `expense-ledger-service/src/main/resources/application-dev.yml`, `settlement-wallet-service/src/main/resources/application.yml`, `settlement-wallet-service/src/main/resources/application-dev.yml`, `notification-analytics-service/src/main/resources/application.yml`, `notification-analytics-service/src/main/resources/application-dev.yml`
- **Impact:** Running in production without overriding `SPRING_PROFILES_ACTIVE` activates `dev` defaults (`localhost` Redis/Kafka/MySQL fallbacks, `useSSL=false`, pool size `5`); setting `SPRING_PROFILES_ACTIVE=prod` drops mail SMTP and Kafka config.
- **Fix:** Move shared mail/Kafka/Hikari config into `application.yml` with environment-variable placeholders, remove hardcoded `spring.profiles.active: dev`, and provide `application-prod.yml`.

### `compose.yaml` & `render.yaml` Environment-Variable Drift
- **Issue:**
  - `compose.yaml` passes `GOOGLE_CLIENT_ID: ${GOOGLE_CLIENT_ID}` to the `mysql` service, omits `SPLITLEDGER_JWT_PUBLIC_KEY` on `api-gateway`, and omits `APP_SERVICES_SETTLEMENT_URL` on `auth-user-service` and `notification-analytics-service`.
  - `render.yaml` omits `AUTH_SERVICE_URL`, `SPLITLEDGER_JWT_PUBLIC_KEY`, `APP_FRONTEND_URL`, and `APP_SUPPORT_EMAIL` on `splitledger-notify`, and omits `APP_SERVICES_SETTLEMENT_URL` on `splitledger-auth`, while passing `SPLITLEDGER_JWT_PUBLIC_KEY` to `splitledger-gateway`, `splitledger-ledger`, and `splitledger-settlement` where no property reads it.
  - `render.yaml` uses `plan: free` for all 5 web services; Render free-tier sleep/cold starts break long-lived SSE streams, gateway public-key fetches, and Kafka consumer-group stability.
- **Files:** `compose.yaml`, `render.yaml`
- **Fix:** Align environment variables between `render.yaml`, `compose.yaml`, and service `application.yml` files, and ensure `splitledger-notify` receives `AUTH_SERVICE_URL` and `SETTLEMENT_SERVICE_URL`.

### Dockerfile & Timezone/Server Config Inconsistencies
- **Issue:**
  - `Dockerfile.service` copies pre-built host JARs (`COPY ${SERVICE_NAME}/target/${SERVICE_NAME}-1.0.0-SNAPSHOT.jar`) and invokes `ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar /app/app.jar"]` without `exec`, preventing clean SIGTERM forwarding.
  - `api-gateway/src/main/resources/application.yml` sets `server.tomcat.max-locale-count: 50` despite running on WebFlux/Netty.
  - `AuthUserServiceApplication` lacks the `@PostConstruct` `TimeZone.setDefault(...)` present in the other three applications, and `auth-user-service/src/main/resources/application-dev.yml` sets `serverTimezone=UTC` while the other services and `compose.yaml` use `Asia/Kolkata`. Entities also mix `LocalDateTime.now()` (`User`, `Expense`, `Settlement`, `GroupLedgerEntry`, `AppNotification`, `SupportTicket`) and `Instant.now()` (`ExpenseGroup`, `UserDevice`).
- **Files:** `Dockerfile.service`, `Dockerfile.paas`, `api-gateway/src/main/resources/application.yml`, `auth-user-service/src/main/java/com/splitledger/auth/AuthUserServiceApplication.java`, `auth-user-service/src/main/resources/application-dev.yml`
- **Fix:** Use `exec java` in `Dockerfile.service`, standardize all JVM/JDBC timezones and entity timestamps to `UTC`/`Instant`, and remove Tomcat-specific config from `api-gateway`.

---

## Technical Debt & TODOs

### Dead Code, Unused Dependencies, & Raw Types
- **Issue:** No `TODO`/`FIXME` comments exist in the repository, but several unused artifacts and code-quality issues are present:
  - `api-gateway/pom.xml` includes `spring-boot-starter-data-redis-reactive` with no Redis usage.
  - `notification-analytics-service/src/main/java/com/splitledger/notify/config/KafkaTopicConfig.java` defines `ProducerFactory` and `KafkaTemplate` beans even though the service never publishes Kafka events.
  - `expense-ledger-service/src/main/java/com/splitledger/ledger/config/KafkaTopicConfig.java` has unused imports (`NewTopic`, `TopicBuilder`).
  - `auth-user-service` contains `UserDevice`, `DevicePlatform`, `UserDeviceRepository`, and table `user_devices` (`V1__create_auth_tables.sql`) with no referencing endpoints or push-notification logic.
  - `SettlementService.getSimplifiedGroupDebts` uses raw `List`/`Map` types with `@SuppressWarnings({"unchecked", "rawtypes"})`.
  - `collect_debug.sh` (which also searches for non-existent frontend `.ts`/`.tsx` files) and `logs/*.log` are left in the workspace root alongside IDE metadata (`.project`, `.settings/`).
- **Files:** `api-gateway/pom.xml`, `notification-analytics-service/src/main/java/com/splitledger/notify/config/KafkaTopicConfig.java`, `expense-ledger-service/src/main/java/com/splitledger/ledger/config/KafkaTopicConfig.java`, `auth-user-service/src/main/java/com/splitledger/auth/entity/UserDevice.java`, `settlement-wallet-service/src/main/java/com/splitledger/settlement/service/SettlementService.java`, `collect_debug.sh`, `logs/`
- **Fix:** Remove unused beans/dependencies/scripts, parameterize `getSimplifiedGroupDebts` with generics, and either implement device push registration or drop `user_devices`.

---

*Concerns audit: 2026-12-27*
