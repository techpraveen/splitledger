# Onboarding Summary

**Date:** 2026-12-27  
**Project:** SplitLedger Backend (`/home/praveen/Project-switch-2027/Backend/splitledger`)  
**Scope:** Brownfield codebase mapping + `.planning/` project initialization (document ingestion skipped)

---

## Onboarding Steps

| Step | Status | Outcome |
|------|--------|---------|
| 1. Codebase Map | Completed | Generated 7 documents under [`.planning/codebase/`](../codebase/ARCHITECTURE.md) |
| 2. Document Ingest | Skipped | Skipped per user instruction |
| 3. Planning Setup | Completed | Generated `PROJECT.md`, `REQUIREMENTS.md`, `ROADMAP.md`, `STATE.md`, and `config.json` |
| 4. Onboarding Summary | Completed | Created this index |

---

## Generated Artifacts

### Codebase Map (`.planning/codebase/`)
- [STACK.md](../codebase/STACK.md) — Java 21, Spring Boot 4.2.0, Spring Cloud 2026.0.0, Maven reactor modules, Docker/Render setup
- [INTEGRATIONS.md](../codebase/INTEGRATIONS.md) — MySQL 8.0 schemas, Redis/Redisson, Kafka topics, RS256 JWT + Google OAuth2, Gmail SMTP, UPI links
- [ARCHITECTURE.md](../codebase/ARCHITECTURE.md) — Edge gateway + 4 database-per-service microservices + Kafka/SSE flows
- [STRUCTURE.md](../codebase/STRUCTURE.md) — Directory layout, packages, entry points, and configuration files
- [CONVENTIONS.md](../codebase/CONVENTIONS.md) — Layering, `*Dtos` records, JPA UUID entities, Flyway `validate`, error handling
- [TESTING.md](../codebase/TESTING.md) — Baseline inventory (`0` tests across all 6 modules) and priority test seams
- [CONCERNS.md](../codebase/CONCERNS.md) — Security, locking, Kafka/outbox, deployment parity, and performance risks

### Core Planning Files (`.planning/`)
- [PROJECT.md](../PROJECT.md) — Project overview, brownfield architecture summary, constraints, and decisions
- [REQUIREMENTS.md](../REQUIREMENTS.md) — Delivered `v1.0` baseline + 23 scoped `v1.1` hardening/testing/API requirements (`TST`, `SEC`, `REL`, `OPS`, `API`)
- [ROADMAP.md](../ROADMAP.md) — 5-phase `v1.1` roadmap from Test Foundation through API/Performance cleanup
- [STATE.md](../STATE.md) — Current milestone/phase state and next action pointer
- [config.json](../config.json) — GSD workflow preferences

---

## Key Takeaways

1. **Architecture:** 6 Maven modules (`common-events`, `api-gateway`, `auth-user-service`, `expense-ledger-service`, `settlement-wallet-service`, `notification-analytics-service`) using Java 21 virtual threads, database-per-service MySQL 8.0 + Flyway, Redis/Redisson, Apache Kafka, and SSE push sync.
2. **Primary Risks Found:**
   - `0%` automated test coverage across all modules (`mvn test -B` runs 0 tests).
   - Downstream services trust unauthenticated `X-User-Id` headers, `JwtAuthGlobalFilter` ignores Redis-blacklisted JTIs, and several group/user endpoints lack membership/ownership checks.
   - Redisson distributed locks in `SettlementService` release before `@Transactional` commits, Kafka producers have no transactional outbox, and custom `KafkaTopicConfig` overrides strip `SASL_SSL` config needed for Render.
3. **Recommended Sequencing:** Start with **Phase 1 (Automated Test Foundation)** before modifying auth boundaries, locking semantics, and Kafka configuration in Phases 2–4.

---

## Next Command

Run `/gsd-discuss-phase 1` to clarify Phase 1 testing choices (e.g., Testcontainers vs H2/mocks) or `/gsd-plan-phase 1` to generate the Phase 1 execution plan.
