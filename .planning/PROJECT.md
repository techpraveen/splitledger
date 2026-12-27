# SplitLedger Backend

## What This Is

SplitLedger (`com.splitledger:splitledger-parent`, `1.0.0-SNAPSHOT`) is a multi-module Java 21 / Spring Boot 4.2.0 microservices backend for shared group expense tracking, minimum-transfer debt simplification, peer-to-peer UPI settlement workflows, and real-time notifications.

It is an existing brownfield codebase organized into six Maven modules:
- `common-events` — Shared immutable event records (`ExpenseEvent`, `SettlementEvent`, `SplitSharePayload`), Kafka topic constants (`KafkaTopics`), and internal HTTP header constants (`SplitLedgerHeaders`).
- `api-gateway` (`:8080`) — Spring Cloud Gateway Server WebFlux edge proxy handling CORS, RS256 JWT validation (`JwtAuthGlobalFilter`), and identity header propagation (`X-User-Id`, `X-User-Email`).
- `auth-user-service` (`:9081`, `splitledger_auth_db`) — Email OTP signup and password reset, password & Google OAuth2 login, RS256 JWT and Redis-backed refresh token lifecycle, user profiles/UPI/avatars, group management with invite codes, and debt-checked account deletion.
- `expense-ledger-service` (`:9082`, `splitledger_ledger_db`) — Equal and custom expense splitting, group expense history and raw balance queries, and `expense.events` Kafka publishing.
- `settlement-wallet-service` (`:9083`, `splitledger_settlement_db`) — Kafka expense projection into `group_ledger_entries`, UPI settlement state machine (`PENDING` → `CONFIRMATION_PENDING` → `COMPLETED` / `REJECTED`), Redisson distributed locking, `Idempotency-Key` support, greedy debt simplification, and deletion eligibility checks.
- `notification-analytics-service` (`:9084`, `splitledger_analytics_db`) — Kafka event consumption (`expense.events`, `settlement.events`), synchronous REST enrichment, persisted `AppNotification` and `SupportTicket` records, Gmail SMTP alerts, and live Server-Sent Events (`SseRegistryService`).

## Core Value

Provide accurate, consistent shared-expense accounting and frictionless UPI settlement coordination with real-time client synchronization across groups.

## Current State & Context

- **Architecture:** Reactive WebFlux edge gateway (`api-gateway`) behind Caddy (`Caddyfile`), routing to four Java 21 virtual-thread Spring MVC microservices with database-per-service MySQL 8.0 schemas managed by Flyway (`ddl-auto: validate`).
- **Messaging & State:** Apache Kafka 3.8.0 (`expense.events`, `settlement.events`) for asynchronous balance projection and notification fanout; Redis 7.4 for OTP/refresh/blacklist keys (`auth-user-service`) and Redisson distributed locks (`settlement-wallet-service`).
- **Deployment Targets:** Local Docker Compose (`compose.yaml`) and Render PaaS Blueprint (`render.yaml`, `Dockerfile.paas`).
- **Codebase Mapping:** Full technical inventory captured in [`.planning/codebase/`](codebase/ARCHITECTURE.md):
  - [STACK.md](codebase/STACK.md) & [INTEGRATIONS.md](codebase/INTEGRATIONS.md)
  - [ARCHITECTURE.md](codebase/ARCHITECTURE.md) & [STRUCTURE.md](codebase/STRUCTURE.md)
  - [CONVENTIONS.md](codebase/CONVENTIONS.md) & [TESTING.md](codebase/TESTING.md)
  - [CONCERNS.md](codebase/CONCERNS.md)

## Constraints & Known Gaps

- **Zero Automated Tests:** None of the six Maven modules have `src/test/` directories or test framework dependencies; `Dockerfile.paas` builds with `-DskipTests`.
- **Security Boundaries:** Downstream services use `permitAll()` / trust `X-User-Id` directly, lack group-membership/IDOR checks on several endpoints, and `JwtAuthGlobalFilter` does not enforce the Redis JTI blacklist written on logout.
- **Distributed Reliability:** `SettlementService` releases Redisson locks before `@Transactional` commits, Kafka producers lack a transactional outbox, and Kafka consumers lack DLT/`DefaultErrorHandler` recovery and `eventId` deduplication.
- **Deployment Parity:** Custom `KafkaTopicConfig` beans override Spring Boot `KafkaProperties` (dropping `SASL_SSL` config in `render.yaml`), `spring.profiles.active: dev` is hardcoded in service `application.yml` files, `NotificationDispatchService` hardcodes a Docker settlement URL, and `SseRegistryService` is single-instance in-memory.

## Key Decisions

| Decision | Rationale | Outcome |
|----------|-----------|---------|
| Brownfield onboarding skipped document ingestion (`/gsd-ingest-docs`) | User elected to proceed directly from Codebase Map to planning setup | Planning baseline derived directly from `.planning/codebase/` analysis (2026-12-27) |
| Prioritize test foundation before hardening changes (`v1.1` Phase 1) | Core financial, auth, and Kafka paths currently have 0% automated test coverage | Establish JUnit 5 + Testcontainers harness before refactoring locks, auth, and Kafka configs |

---
*Initialized via `/gsd-onboard` on 2026-12-27*
