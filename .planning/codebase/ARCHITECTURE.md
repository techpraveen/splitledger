<!-- refreshed: 2026-12-27 -->
# Architecture

**Analysis Date:** 2026-12-27

## High-Level Architecture

SplitLedger is a Java 21 / Spring Boot 4.2.0 microservices backend organized as a multi-module Maven project (`pom.xml`). It follows an edge-gateway + database-per-service + event-driven choreography architecture combining synchronous HTTP routing/RPC with asynchronous Apache Kafka domain events and Server-Sent Events (SSE) push sync.

```text
                    Clients (Web / Mobile)
                              │
                              ▼
             ┌────────────────────────────────┐
             │      Caddy Reverse Proxy       │
             │   `Caddyfile` (:80 / :443)     │
             └────────────────┬───────────────┘
                              │ /api/*, /actuator/health
                              ▼
             ┌────────────────────────────────┐
             │          API Gateway           │
             │ `api-gateway` (:8080, WebFlux) │
             │    `JwtAuthGlobalFilter`       │
             └─┬──────┬──────────┬──────────┬─┘
               │      │          │          │
     ┌─────────┘      │          │          └─────────┐
     ▼                ▼          ▼                    ▼
┌──────────┐    ┌──────────┐ ┌───────────┐     ┌─────────────┐
│auth-user │    │ expense- │ │settlement-│     │notification-│
│-service  │    │ ledger-  │ │  wallet-  │     │ analytics-  │
│ (:9081)  │    │ service  │ │  service  │     │  service    │
│          │    │ (:9082)  │ │  (:9083)  │     │   (:9084)   │
└─┬───┬──▲─┘    └────┬─────┘ └─┬───▲───┬─┘     └──┬───▲────▲─┘
  │   │  │           │         │   │   │          │   │    │
  │   │  └───────────┼─────────┼───┼───┼──────────┼───┘    │ (REST: /users/{id}, /groups/{id})
  │   │              │         │   │   │          │        │ (REST: /settlements/group/{groupId})
  │   └──────────────┼─────────┼───┼──────────────┘        │
  │    (REST: deletion-eligibility)│                       │
  ▼                  ▼         ▼   │                       │
[MySQL:            [MySQL:   [MySQL:                       │
 auth_db]          ledger_db] settlement_db]               │
[Redis]                      [Redis / Redisson]            │
                     │             │                       │
                     └──────┬──────┘                       │
                            ▼                              │
               ┌────────────────────────┐                  │
               │     Apache Kafka       │──────────────────┘
               │   `expense.events`     │
               │  `settlement.events`   │
               └────────────────────────┘
                            │
                            ▼
                [MySQL: analytics_db] + SMTP + SSE (`SseRegistryService`)
```

**Key Architectural Characteristics:**
- **Reactive Edge Gateway, Imperative Domain Services:** `api-gateway` runs on Spring Cloud Gateway Server WebFlux (`spring-cloud-starter-gateway-server-webflux`), while all four domain services use Spring MVC (`spring-boot-starter-web`) with Java 21 virtual threads enabled (`spring.threads.virtual.enabled: true`).
- **Shared Event Contract Module:** `common-events` defines immutable Java `record` event payloads (`ExpenseEvent`, `SettlementEvent`, `SplitSharePayload`), topic constants (`KafkaTopics`), and custom internal HTTP headers (`SplitLedgerHeaders`).
- **Database-per-Service Isolation:** Each domain microservice connects to its own MySQL 8.0 schema (`splitledger_auth_db`, `splitledger_ledger_db`, `splitledger_settlement_db`, `splitledger_analytics_db`) managed via Flyway migrations (`spring.jpa.hibernate.ddl-auto: validate`).
- **Dual Communication Model:** Synchronous REST via `RestClient` for point queries and pre-deletion validation; asynchronous Kafka messaging for cross-service ledger projections, notifications, and real-time UI sync triggers.

---

## Service Responsibilities

| Module / Service | Port | Responsibility | Primary Entry Point |
|------------------|------|----------------|---------------------|
| `common-events` | N/A (library) | Shared Kafka event records, topic names, and HTTP header constants | `common-events/src/main/java/com/splitledger/events/KafkaTopics.java` |
| `api-gateway` | `8080` | Edge routing, global CORS, RS256 JWT validation, identity header propagation | `api-gateway/src/main/java/com/splitledger/gateway/ApiGatewayApplication.java` |
| `auth-user-service` | `9081` | Registration OTP flow, password/Google OAuth2 login, RS256 JWT/refresh token lifecycle, user profiles, group & membership management | `auth-user-service/src/main/java/com/splitledger/auth/AuthUserServiceApplication.java` |
| `expense-ledger-service` | `9082` | Expense creation (equal or custom splits), per-group expense listing, raw expense balance aggregation, `expense.events` publishing | `expense-ledger-service/src/main/java/com/splitledger/ledger/ExpenseLedgerServiceApplication.java` |
| `settlement-wallet-service` | `9083` | UPI settlement lifecycle (`PENDING` → `CONFIRMATION_PENDING` → `COMPLETED` / `REJECTED`), UPI deep-link generation, Redisson distributed locking, group ledger projection, greedy debt simplification, deletion eligibility checks | `settlement-wallet-service/src/main/java/com/splitledger/settlement/SettlementWalletServiceApplication.java` |
| `notification-analytics-service` | `9084` | Consuming Kafka expense/settlement events, persisting in-app notifications, dispatching SMTP emails, pushing live SSE `sync` events, managing support tickets | `notification-analytics-service/src/main/java/com/splitledger/notify/NotificationAnalyticsServiceApplication.java` |

---

## Synchronous & Event-Driven Flows

### 1. Edge Routing & Authentication Flow
1. External traffic enters `Caddyfile` (`handle /api/*` and `/actuator/health`) and is proxied to `api-gateway:8080`.
2. `api-gateway/src/main/resources/application.yml` routes requests by path prefix:
   - `/api/v1/auth/**` → `AUTH_SERVICE_URL` (`http://localhost:9081`)
   - `/api/v1/users/**`, `/api/v1/groups/**` → `AUTH_SERVICE_URL`
   - `/api/v1/expenses/**` → `LEDGER_SERVICE_URL` (`http://localhost:9082`)
   - `/api/v1/settlements/**` → `SETTLEMENT_SERVICE_URL` (`http://localhost:9083`)
   - `/api/v1/notifications/**`, `/api/v1/support/**` → `NOTIFY_SERVICE_URL` (`http://localhost:9084`)
3. `JwtAuthGlobalFilter` (`api-gateway/src/main/java/com/splitledger/gateway/security/JwtAuthGlobalFilter.java`, order `-100`) intercepts requests:
   - Bypasses `OPTIONS`, `/api/v1/auth/**`, and `/actuator/**`.
   - Extracts bearer JWT from `Authorization: Bearer <token>`, or from `?token=` query parameter specifically for `/api/v1/notifications/stream` (to support browser `EventSource`).
   - Lazily fetches and caches the RS256 public key from `auth-user-service` (`GET /api/v1/auth/public-key`) in an `AtomicReference<PublicKey>`.
   - Validates signature/claims via JJWT, strips any client-supplied `X-User-Id` and `X-User-Email` headers, and injects trusted `X-User-Id` (`sub`) and `X-User-Email` (`email`) headers downstream.

### 2. Auth, OTP & Token Lifecycle Flow (`auth-user-service`)
- **Email Registration:** `POST /api/v1/auth/register/initiate` (`AuthController`, `AuthService`) rate-limits in Redis (`otp:rate:<email>`, 3 requests / 15 min), stores hashed OTP + BCrypt password + pending user fields in a Redis hash (`reg:pending:<email>`, 10 min TTL), and sends email via `OtpMailService`. `POST /api/v1/auth/register/verify` checks up to 5 attempts, persists `User`, and issues access + refresh tokens.
- **Password Reset:** `POST /api/v1/auth/forgot-password/initiate` and `/reset` follow the same Redis rate-limit and pending-hash pattern (`pwdreset:rate:<email>`, `pwdreset:pending:<email>`).
- **Google Sign-In:** `POST /api/v1/auth/google` verifies Google ID tokens via `GoogleIdTokenVerifier`, links/creates `User` by `googleSub` or `email`, and issues tokens.
- **Token Management (`JwtService`):** Access tokens are RS256-signed JWTs (`15 min` default). Refresh tokens (`7 days` default) are opaque `<userId>.<tokenId>.<secret>` strings whose SHA-256 hash is stored in Redis (`auth:refresh:<userId>:<tokenId>`) and rotated atomically via `getAndDelete`. Logout (`POST /api/v1/auth/logout`) writes `auth:blacklist:<jti>` to Redis with remaining token TTL.

### 3. Expense Creation & Event-Driven Balance Projection
1. Client sends `POST /api/v1/expenses` → routed to `ExpenseController.create()` (`expense-ledger-service`).
2. `ExpenseLedgerService.createExpense()` resolves `equalSplitUserIds` (distributing remainder paise/cents to the first user) or `customSplits`, verifies `splitSum == totalAmount`, and persists `Expense` + `ExpenseSplit` rows in `splitledger_ledger_db`.
3. `ExpenseLedgerService.publishExpenseCreatedEvent()` emits an `ExpenseEvent` (`eventType = "EXPENSE_CREATED"`) to Kafka topic `expense.events` (`KafkaTopics.EXPENSE_EVENTS`) keyed by `groupId`.
4. **Consumer 1 — Settlement Ledger (`settlement-wallet-service`):** `ExpenseEventConsumer.onExpenseCreated()` (`groupId = settlement-balance-cg`) computes per-user net deltas (`+totalAmount` for payer, `-owedAmount` for each split user) and idempotently inserts `GroupLedgerEntry` rows (`entryType = "EXPENSE"`, deduplicated by `(sourceId, userId, entryType)`).
5. **Consumer 2 — Notifications & SSE (`notification-analytics-service`):** `NotificationDispatchService.onExpenseEvent()` (`groupId = analytics-notify-cg`) fetches group name and payer profile synchronously from `auth-user-service`, persists `AppNotification` rows for each non-payer split member, and calls `SseRegistryService.pushSync()` to emit an SSE `sync` event to all affected users.

### 4. UPI Settlement & Verification Workflow
1. **Initiate:** `POST /api/v1/settlements` (`SettlementController.initiate()`) supports `Idempotency-Key` header deduplication (`uk_settlement_idempotency`), creates a `Settlement` in status `PENDING`, returns a `upi://pay?...` deep link (`buildUpiDeepLink`), and publishes `SettlementEvent` (`SETTLEMENT_INITIATED`) to `settlement.events` keyed by `groupId`.
2. **Claim Payment:** `POST /api/v1/settlements/{settlementId}/claim-payment` acquires a Redisson distributed lock (`lock:settlement:<settlementId>`), validates payer ownership and status (`PENDING` or `REJECTED`), transitions status to `CONFIRMATION_PENDING` with optional `utrReference`, and publishes `SETTLEMENT_CLAIM_SUBMITTED`.
3. **Verify / Reject:** `POST /api/v1/settlements/{settlementId}/verify` acquires `lock:settlement:<settlementId>`, validates payee ownership and `CONFIRMATION_PENDING` status:
   - On `approved = true`: transitions to `COMPLETED`, inserts two `GroupLedgerEntry` rows (`entryType = "SETTLEMENT"`, `+amount` for payer, `-amount` for payee), and publishes `SETTLEMENT_COMPLETED`.
   - On `approved = false`: requires `rejectionRemarks`, transitions to `REJECTED`, and publishes `SETTLEMENT_REJECTED`.
4. **Settlement Event Consumption (`notification-analytics-service`):** `NotificationDispatchService.onSettlementEvent()` listens on `settlement.events` (`analytics-notify-cg`), fetches user/group details from `auth-user-service` (and UTR from `settlement-wallet-service` on `SETTLEMENT_CLAIM_SUBMITTED`), stores `AppNotification`, sends SMTP emails via `JavaMailSender`, and pushes SSE `sync` events to both `payerId` and `payeeId`.
5. **Debt Simplification:** `GET /api/v1/settlements/group/{groupId}/simplified` (`SettlementService.getSimplifiedGroupDebts()`) aggregates `GroupLedgerEntry` balances and applies a greedy max-creditor / max-debtor matching algorithm to produce minimal `SimplifiedDebtItem` transfers.

### 5. Synchronous Cross-Service RPC Calls
- **Account Deletion Eligibility (`auth-user-service` → `settlement-wallet-service`):** `UserGroupService.deleteAccountPermanently()` calls `GET {settlementServiceUrl}/api/v1/settlements/users/{userId}/deletion-eligibility` via `RestClient` before transferring/deleting groups and deleting the `User` row.
- **Notification Enrichment (`notification-analytics-service` → `auth-user-service` & `settlement-wallet-service`):** `NotificationDispatchService` calls `GET {authServiceUrl}/api/v1/users/{id}`, `GET {authServiceUrl}/api/v1/groups/{id}`, and `GET http://settlement-wallet-service:9083/api/v1/settlements/group/{groupId}` via `RestClient`.

---

## Data Ownership & Persistence

Each service owns an isolated MySQL 8.0 database initialized in `docker/init-databases.sql` and evolved with Flyway (`src/main/resources/db/migration/`). UUID strings (`CHAR(36)`) are generated client-side in `@PrePersist` entity hooks.

| Database | Owning Service | Tables (Flyway Migrations) | Key Constraints & Indexes |
|----------|----------------|----------------------------|---------------------------|
| `splitledger_auth_db` | `auth-user-service` | `users`, `expense_groups`, `group_members`, `user_devices` (`V1__create_auth_tables.sql`, `V2__add_user_avatar_url.sql`) | Unique `email`, `phone_number`, `google_sub`, `invite_code`; composite PK `(group_id, user_id)` on `group_members`; `avatar_url MEDIUMTEXT` |
| `splitledger_ledger_db` | `expense-ledger-service` | `expenses`, `expense_splits` (`V1__create_ledger_tables.sql`) | `fk_splits_expense` cascade delete; `DECIMAL(12,2)` amounts; indexes on `group_id`, `paid_by_user_id`, `expense_id`, `user_id` |
| `splitledger_settlement_db` | `settlement-wallet-service` | `settlements`, `group_ledger_entries` (`V1__create_settlement_tables.sql`) | `uk_settlement_idempotency` (`idempotency_key`); `uk_ledger_source_user` (`source_id`, `user_id`, `entry_type`) for idempotent Kafka/settlement projection |
| `splitledger_analytics_db` | `notification-analytics-service` | `notifications`, `support_tickets` (`V1__create_notification_tables.sql`, `V2__add_notification_group_context.sql`) | Composite index `idx_notifications_user (user_id, is_read, created_at)` |

**Redis Usage:**
- `auth-user-service` (`StringRedisTemplate`): OTP rate-limiting (`otp:rate:*`, `pwdreset:rate:*`), pending registration/reset hashes (`reg:pending:*`, `pwdreset:pending:*`), refresh token hashes (`auth:refresh:*`), and access token JTI blacklist (`auth:blacklist:*`).
- `settlement-wallet-service` (`RedissonClient`): Distributed mutexes (`lock:settlement:<settlementId>`) around payment claim and verification transitions.
- `api-gateway`: Includes `spring-boot-starter-data-redis-reactive` dependency in `api-gateway/pom.xml` (no explicit Redis usage in Java source).

---

## Cross-Cutting Concerns

- **Authentication & Authorization:**
  - Edge JWT verification happens in `JwtAuthGlobalFilter` (`api-gateway`) using RS256 public key fetched from `auth-user-service`.
  - Downstream domain services trust `X-User-Id` (`SplitLedgerHeaders.USER_ID`) injected by the gateway; `auth-user-service`'s `SecurityConfig` configures stateless sessions and `permitAll()` on all HTTP endpoints (relying on the gateway and explicit header checks).
  - **Architectural Note:** `JwtService.blacklistAccessToken()` writes revoked JTIs to Redis on logout (`auth:blacklist:<jti>`), and `JwtAuthGlobalFilter` in `api-gateway` does not check Redis for blacklisted JTIs. Also, `notification-analytics-service/src/main/java/com/splitledger/notify/service/NotificationDispatchService.java` hardcodes `http://settlement-wallet-service:9083` in `fetchSettlementUtr()` instead of using an externalized property like `authServiceUrl`.
- **Real-Time Sync (SSE):** `SseRegistryService` (`notification-analytics-service`) maintains an in-memory `ConcurrentHashMap<String, CopyOnWriteArrayList<SseEmitter>>` per user ID. `NotificationController.streamNotifications()` sets `Cache-Control: no-cache, no-transform` and `X-Accel-Buffering: no`. Because emitters are held in process memory, SSE state is single-instance unless paired with sticky sessions or a pub/sub fanout.
- **Kafka Serialization & Topic Contracts:**
  - Topics are defined in `KafkaTopics`: `expense.events`, `settlement.events`, `expense.events.dlt`, `settlement.events.dlt`, and consumer groups `settlement-balance-cg`, `analytics-notify-cg`.
  - Producers configure `StringSerializer` + `JacksonJsonSerializer`; consumers configure `StringDeserializer` + `JacksonJsonDeserializer` trusting `com.splitledger.events`. (Note: `KafkaTopicConfig` in `expense-ledger-service`, `settlement-wallet-service`, and `notification-analytics-service` defines `ProducerFactory`/`ConsumerFactory` beans without explicit `NewTopic` beans or DLT error handlers wired in code, even though `.dlt` constants exist in `KafkaTopics`.)
- **Idempotency & Concurrency:**
  - `SettlementService` uses `Idempotency-Key` DB uniqueness for settlement creation and Redisson `RLock` (`5s` wait, `10s` lease) for claim/verify state transitions.
  - `ExpenseEventConsumer` and `SettlementService.recordCompletedSettlementInLedger()` guard ledger projections with `existsBySourceIdAndUserIdAndEntryType` backed by `uk_ledger_source_user`.
- **Timezone Normalization:** `expense-ledger-service`, `settlement-wallet-service`, and `notification-analytics-service` set JVM `TimeZone.setDefault(...)` in `@PostConstruct` from `${app.timezone:Asia/Kolkata}`.
- **Health & Observability:** All 5 Spring Boot services include `spring-boot-starter-actuator` (`Caddyfile` explicitly proxies `/actuator/health` to `api-gateway:8080`).

---

*Architecture analysis: 2026-12-27*
