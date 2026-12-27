# Roadmap: SplitLedger Backend

## Milestones

- ✅ **`v1.0` Brownfield Baseline** — Existing 6-module microservices platform (auth/users/groups, expense ledger, UPI settlements, Kafka events, SMTP/SSE notifications, Docker Compose & Render Blueprint). Documented in [`.planning/codebase/`](codebase/ARCHITECTURE.md).
- 🚧 **`v1.1` Security Hardening, Reliability & Production Readiness** — Phases 1–5 (planned below).

---

## Phases (`v1.1`)

- [ ] **Phase 1: Automated Test Foundation & Build Verification** — Establish JUnit 5, Mockito, Reactor Test, and Testcontainers test suites across all modules.
- [ ] **Phase 2: Security & Authorization Hardening** — Close spoofable gateway headers, IDORs, Redis JWT blacklist bypass, SSE token leakage, and OAuth/OTP/CORS gaps.
- [ ] **Phase 3: Transaction, Locking & Kafka Reliability** — Fix Redisson lock boundaries, add transactional outbox/post-commit publishing, wire DLT recovery, and harden notification I/O.
- [ ] **Phase 4: Configuration, PaaS Deployment & SSE Scaling** — Fix `SASL_SSL` Kafka config override, un-hardcode `dev` profile & URLs, align Compose/Render manifests, and scale SSE via Redis Pub/Sub.
- [ ] **Phase 5: API Completeness, Query Performance & Debt Cleanup** — Add expense idempotency & voiding, paginate & index hot queries, propagate user anonymization, and clean dead code.

---

## Phase Details

### Phase 1: Automated Test Foundation & Build Verification
**Goal:** Establish a reliable automated test suite covering financial math, auth/JWT security, and Kafka/DB integration before modifying critical runtime paths.  
**Depends on:** `v1.0` Brownfield Baseline  
**Requirements:** `TST-01`, `TST-02`, `TST-03`, `TST-04`  
**Success Criteria:**
1. `mvn test -B` compiles and runs unit and slice/integration tests across `common-events`, `api-gateway`, `auth-user-service`, `expense-ledger-service`, `settlement-wallet-service`, and `notification-analytics-service`.
2. Unit tests verify equal/custom split rounding (`ExpenseLedgerService`), greedy debt simplification and settlement state transitions (`SettlementService`), OTP rate/attempt guards (`AuthService`), and RS256 token issuance/rotation (`JwtService`).
3. Integration tests verify `JwtAuthGlobalFilter` header sanitization, Flyway migrations on MySQL, and Kafka event serialization/idempotency.
4. Build configuration supports running tests in CI/Docker without silently bypassing failures.

### Phase 2: Security & Authorization Hardening
**Goal:** Enforce zero-trust service boundaries, proper resource authorization, complete token revocation, and hardened auth/edge defaults.  
**Depends on:** Phase 1  
**Requirements:** `SEC-01`, `SEC-02`, `SEC-03`, `SEC-04`, `SEC-05`, `SEC-06`  
**Success Criteria:**
1. Downstream services reject forged `X-User-Id` requests that do not originate from verified JWT/gateway auth, and `deletion-eligibility` is inaccessible to arbitrary external callers.
2. Logged-out access JTIs are rejected at `api-gateway` via Redis (`auth:blacklist:{jti}`) and active refresh tokens are revoked on logout.
3. Group-scoped and user-scoped endpoints verify caller membership/ownership; `SettlementService` resolves `payeeUpiId` server-side and scopes `Idempotency-Key` per payer.
4. SSE stream auth avoids long-lived JWTs in URL query params, RSA keys fail fast outside local dev with key refresh support, Google OAuth checks `email_verified`, OTP logging is restricted to dev, and CORS/Actuator/Kafka trusted packages are locked down.

### Phase 3: Transaction, Locking & Kafka Reliability
**Goal:** Eliminate concurrency races, silent event loss, poison-pill consumer loops, and long-held DB transactions across services.  
**Depends on:** Phase 1  
**Requirements:** `REL-01`, `REL-02`, `REL-03`, `REL-04`, `REL-05`  
**Success Criteria:**
1. `SettlementService` holds Redisson `RLock` across the full DB transaction boundary (`@Transactional` commits before `lock.unlock()`) and `Settlement` enforces `@Version` optimistic locking.
2. Expense and settlement events are published reliably without committing DB state while silently dropping Kafka messages.
3. Poisoned Kafka messages route to `expense.events.dlt` / `settlement.events.dlt` via `DefaultErrorHandler` + `DeadLetterPublishingRecoverer`.
4. `NotificationDispatchService` deduplicates by `eventId`, executes REST/SMTP I/O outside DB transactions, safely handles >500-char messages, `RestClient` uses timeouts, and `@RestControllerAdvice` maps exceptions consistently (including `409` for lock contention).

### Phase 4: Configuration, PaaS Deployment & SSE Scaling
**Goal:** Make configuration profile-safe across local Docker and Render PaaS, fix SASL_SSL Kafka wiring, and allow horizontal scaling of real-time SSE notifications.  
**Depends on:** Phase 2, Phase 3  
**Requirements:** `OPS-01`, `OPS-02`, `OPS-03`, `OPS-04`, `OPS-05`  
**Success Criteria:**
1. `KafkaTopicConfig` no longer strips Spring Boot `KafkaProperties` (`SASL_SSL` / `PLAIN` works out of the box on Render).
2. `spring.profiles.active: dev` is removed from base `application.yml` files, shared settings are consolidated cleanly, and `app.services.settlement-url` is externalized across `compose.yaml`, `render.yaml`, and `.env.example`.
3. `SseRegistryService` fans out `sync` events across replicas via Redis Pub/Sub with keepalive heartbeats and bounded emitters per user.
4. Timestamps (`Instant`/`UTC`), `Dockerfile.service` (`exec java`), and `api-gateway` Netty config are standardized.

### Phase 5: API Completeness, Query Performance & Debt Cleanup
**Goal:** Close functional gaps on expense lifecycle, optimize database query paths, make user deletion safe across services, and remove dead code.  
**Depends on:** Phase 3, Phase 4  
**Requirements:** `API-01`, `API-02`, `API-03`  
**Success Criteria:**
1. `POST /api/v1/expenses` supports `Idempotency-Key`, deduplicates split recipients, and supports compensating/void expense correction.
2. Expense, settlement, and notification list endpoints are paginated; `UserGroupService` batches member lookups; `group_ledger_entries(user_id)` has a Flyway index; and `avatarUrl` validates payload size/format.
3. Account deletion anonymizes/soft-deletes without breaking historical group/expense/notification lookups, and unused beans, raw collection types, and dead artifacts are cleaned up.

---

## Progress

| Phase | Plans Complete | Status | Completed |
|-------|----------------|--------|-----------|
| 1. Automated Test Foundation & Build Verification | 0/? | Not started | - |
| 2. Security & Authorization Hardening | 0/? | Not started | - |
| 3. Transaction, Locking & Kafka Reliability | 0/? | Not started | - |
| 4. Configuration, PaaS Deployment & SSE Scaling | 0/? | Not started | - |
| 5. API Completeness, Query Performance & Debt Cleanup | 0/? | Not started | - |
