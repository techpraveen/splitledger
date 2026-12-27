# Requirements: SplitLedger Backend

**Defined:** 2026-12-27  
**Baseline Source:** [`.planning/codebase/`](codebase/CONCERNS.md)

---

## Delivered Baseline (`v1.0` Brownfield Capabilities)

Existing capabilities verified in the codebase (maintained as regression invariants):

- **AUTH-01 `[DELIVERED]`:** Email registration with 6-digit OTP verification and Redis rate limiting (`AuthController`, `AuthService`).
- **AUTH-02 `[DELIVERED]`:** Email/password login, Google OAuth2 ID token sign-in, and OTP-based password reset (`AuthService`).
- **AUTH-03 `[DELIVERED]`:** Asymmetric RS256 JWT issuance, 7-day Redis-backed refresh token rotation, and gateway verification (`JwtService`, `JwtAuthGlobalFilter`).
- **GRP-01 `[DELIVERED]`:** User profile management (full name, UPI ID, avatar) and debt-checked account deletion (`UserGroupController`, `UserGroupService`).
- **GRP-02 `[DELIVERED]`:** Expense group creation, unique invite-code joining, and member listing (`UserGroupService`).
- **EXP-01 `[DELIVERED]`:** Expense recording with equal splits (remainder to first member) and custom splits, plus `expense.events` publishing (`ExpenseLedgerService`).
- **SET-01 `[DELIVERED]`:** Event-driven `GroupLedgerEntry` balance projection from `expense.events` (`ExpenseEventConsumer`).
- **SET-02 `[DELIVERED]`:** UPI settlement initiation with `upi://pay` deep link generation, payment claim with UTR, and payee verification/rejection (`SettlementService`).
- **SET-03 `[DELIVERED]`:** Greedy minimum-transfer debt simplification (`SettlementService.getSimplifiedGroupDebts`).
- **NTF-01 `[DELIVERED]`:** Kafka-driven in-app notifications, Gmail SMTP alerts, real-time SSE `sync` stream (`SseRegistryService`), and support ticket creation (`NotificationController`, `NotificationDispatchService`).

---

## `v1.1` Hardening, Testing & Production Readiness Requirements

### Automated Testing & CI (`TST`)

- [ ] **TST-01**: Parent and service POMs include `spring-boot-starter-test`, Reactor Test (`api-gateway`), and Spring Kafka Test / Testcontainers dependencies, with `mvn test -B` executing tests across modules.
- [ ] **TST-02**: Unit tests verify core financial and auth logic: `ExpenseLedgerService.resolveSplits` (equal remainder & custom validation), `SettlementService.getSimplifiedGroupDebts` & state transitions, `AuthService` OTP rate/attempt guards, and `JwtService` token signing/rotation.
- [ ] **TST-03**: Integration tests verify `JwtAuthGlobalFilter`, Flyway + MySQL schema validation, Redis token/lock behavior, and `ExpenseEventConsumer` / `NotificationDispatchService` Kafka deserialization and idempotency.
- [ ] **TST-04**: Container/CI build pipeline (`Dockerfile.paas` or CI workflow) runs automated tests instead of unconditionally skipping them with `-DskipTests`.

### Security & Auth Boundaries (`SEC`)

- [ ] **SEC-01**: Downstream services (`auth-user-service`, `expense-ledger-service`, `settlement-wallet-service`, `notification-analytics-service`) verify gateway origin or JWTs directly rather than trusting raw client-spoofable `X-User-Id` headers, and internal-only routes (such as `deletion-eligibility`) are not exposed to arbitrary authenticated callers.
- [ ] **SEC-02**: `JwtAuthGlobalFilter` enforces Redis `auth:blacklist:{jti}` checks via reactive Redis, `POST /api/v1/auth/logout` revokes active user refresh tokens in addition to blacklisting the access JTI, and `JwtService.blacklistAccessToken` handles invalid/expired tokens gracefully.
- [ ] **SEC-03**: Group-scoped and user-scoped endpoints (`UserGroupController`, `ExpenseController`, `SettlementController`) enforce caller ownership and group membership checks; `SettlementService.initiateSettlement` validates/resolves `payeeUpiId` from `auth-user-service` and scopes `Idempotency-Key` uniqueness to `(payer_id, idempotency_key)`.
- [ ] **SEC-04**: SSE authentication replaces raw access-token `?token=` query parameters with short-lived single-use SSE tickets (or header-based auth); `JwtService` fails fast when RSA keys are missing outside local dev, and `JwtAuthGlobalFilter` supports TTL/`kid`-based public key refresh.
- [ ] **SEC-05**: `OtpMailService` restricts plaintext OTP logging strictly to local dev, `AuthService.loginWithGoogle` requires `Boolean.TRUE.equals(payload.getEmailVerified())`, password reset uses a dedicated email template, and auth responses avoid user-enumeration leaks where feasible.
- [ ] **SEC-06**: Gateway CORS origins are restricted via configuration (`APP_FRONTEND_URL`), `/actuator/**` restricts unauthenticated exposure to health checks, `KafkaTopicConfig` removes `"*"` from `addTrustedPackages`, and default support email is replaced with a non-personal configurable value.

### Reliability & Data Consistency (`REL`)

- [ ] **REL-01**: `SettlementService` acquires and releases Redisson `RLock` outside the `@Transactional` commit boundary (via wrapper or `TransactionTemplate`) and `Settlement` uses `@Version` optimistic locking.
- [ ] **REL-02**: `ExpenseLedgerService` and `SettlementService` guarantee atomic DB-to-Kafka event publishing (transactional outbox or post-commit synchronized publishing with retry/recovery).
- [ ] **REL-03**: `settlement-wallet-service` and `notification-analytics-service` configure `ErrorHandlingDeserializer` and `DefaultErrorHandler` with `DeadLetterPublishingRecoverer` routing poisoned records to `expense.events.dlt` and `settlement.events.dlt`.
- [ ] **REL-04**: `NotificationDispatchService` deduplicates Kafka events by `eventId`, moves synchronous REST and SMTP calls outside `@Transactional` boundaries, and prevents `VARCHAR(500)` `DataTruncation` errors on `notifications.message`.
- [ ] **REL-05**: `RestClient` beans configure explicit connect/read timeouts, a shared `@RestControllerAdvice` handles domain and concurrency exceptions uniformly (including `IllegalStateException` 409/503 in `SettlementController`), and OTP attempt increments are atomic.

### Configuration, PaaS Deployment & Scaling (`OPS`)

- [ ] **OPS-01**: `KafkaTopicConfig` across services preserves Spring Boot `KafkaProperties` (or removes redundant manual factories) so `SASL_SSL` / `PLAIN` configuration in `render.yaml` is honored.
- [ ] **OPS-02**: Shared mail, Kafka, and Hikari defaults live in `application.yml` with environment placeholders, hardcoded `spring.profiles.active: dev` is removed, and `application-prod.yml` is defined for production deployments.
- [ ] **OPS-03**: `app.services.settlement-url` is externalized in `notification-analytics-service` and `auth-user-service`, and environment variables are aligned across `compose.yaml`, `render.yaml`, and `.env.example`.
- [ ] **OPS-04**: `SseRegistryService` supports multi-instance fanout (Redis Pub/Sub), periodic SSE keepalive heartbeats, per-user emitter caps, and safe exception handling for completed emitters.
- [ ] **OPS-05**: Services standardize on `UTC` / `Instant` timestamps (including `AuthUserServiceApplication`), `Dockerfile.service` uses `exec java` for signal handling, and `api-gateway` removes Tomcat-specific YAML keys.

### API Completeness, Performance & Debt Cleanup (`API`)

- [ ] **API-01**: `POST /api/v1/expenses` supports `Idempotency-Key` deduplication, rejects duplicate split recipient IDs, and provides compensating/void expense handling.
- [ ] **API-02**: High-volume list endpoints (expenses, settlements, notifications) are paginated, `UserGroupService.getUserGroups` eliminates N+1 user queries, `group_ledger_entries(user_id)` is indexed via Flyway migration, and `avatarUrl` enforces size/format validation.
- [ ] **API-03**: Account deletion uses soft-delete/anonymization + cross-service user-deleted event propagation instead of leaving orphaned `userId` references, and unused beans/dependencies (`api-gateway` unused Redis dep or unused `KafkaTemplate` in notify, raw types in `getSimplifiedGroupDebts`, `user_devices` stub decision) are resolved.

---

## Traceability

| Requirement | Phase | Status |
|-------------|-------|--------|
| TST-01, TST-02, TST-03, TST-04 | Phase 1: Automated Test Foundation & Build Verification | Pending |
| SEC-01, SEC-02, SEC-03, SEC-04, SEC-05, SEC-06 | Phase 2: Security & Authorization Hardening | Pending |
| REL-01, REL-02, REL-03, REL-04, REL-05 | Phase 3: Transaction, Locking & Kafka Reliability | Pending |
| OPS-01, OPS-02, OPS-03, OPS-04, OPS-05 | Phase 4: Configuration, PaaS Deployment & SSE Scaling | Pending |
| API-01, API-02, API-03 | Phase 5: API Completeness, Query Performance & Debt Cleanup | Pending |

**Coverage:**
- `v1.1` requirements: 23 total
- Mapped to phases: 23
- Unmapped: 0

---
*Requirements generated from `.planning/codebase/` on 2026-12-27*
