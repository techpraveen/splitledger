# Testing Patterns

**Analysis Date:** 2026-12-27

## Test Frameworks & Dependencies

- **Build & Test Runner:** Apache Maven `3.8.7` on Java `21` (`pom.xml` sets `<java.version>21</java.version>`), inheriting `maven-surefire-plugin:3.6.1` from `org.springframework.boot:spring-boot-starter-parent:4.2.0`.
- **Test Dependencies Declared:** **None.** Neither the parent `pom.xml` nor any of the six module POMs (`common-events/pom.xml`, `api-gateway/pom.xml`, `auth-user-service/pom.xml`, `expense-ledger-service/pom.xml`, `settlement-wallet-service/pom.xml`, `notification-analytics-service/pom.xml`) declare `spring-boot-starter-test`, JUnit 5 (`junit-jupiter`), Mockito, AssertJ, Reactor Test, Spring Kafka Test, or Testcontainers.
- **CI / Docker Build Behavior:** `Dockerfile.paas` builds service jars with `mvn clean package -pl common-events,${SERVICE_MODULE} -am -DskipTests -B`. No test-specific Maven profile or coverage plugin (e.g., JaCoCo) is configured.

## Existing Test Inventory

- **Total test files:** `0` across the entire repository.
- **Module inventory:**
  - `common-events`: No `src/test` directory (0 tests).
  - `api-gateway`: No `src/test` directory (0 tests).
  - `auth-user-service`: No `src/test` directory (0 tests).
  - `expense-ledger-service`: No `src/test` directory (0 tests).
  - `settlement-wallet-service`: No `src/test` directory (0 tests).
  - `notification-analytics-service`: No `src/test` directory (0 tests).

## Test Structure & Patterns

No test suites or test helpers currently exist in the codebase. When adding tests, align with the Maven module layout and the dependency-injection seams already present in the services:

- **Standard Test Locations:** Place tests under `<module>/src/test/java/com/splitledger/<package>/...` mirroring `src/main/java` (e.g., `expense-ledger-service/src/test/java/com/splitledger/ledger/service/ExpenseLedgerServiceTest.java`) and test-only configs under `<module>/src/test/resources/`.
- **Prerequisite Dependencies:** Add `org.springframework.boot:spring-boot-starter-test` (`<scope>test</scope>`) in root `pom.xml` (or individual service POMs), `io.projectreactor:reactor-test` in `api-gateway/pom.xml`, and `org.springframework.kafka:spring-kafka-test` / Testcontainers where integration tests exercise Kafka, MySQL, or Redis.
- **Unit Test Seams (Observed in Production Code):**
  - Services using `@RequiredArgsConstructor` with `final` fields (`UserGroupService`, `ExpenseLedgerService`, `SettlementService`, `NotificationDispatchService`, `OtpMailService`) and explicit constructor injection (`AuthService`, `JwtService`, `JwtAuthGlobalFilter`) can be instantiated directly in plain JUnit 5 + Mockito unit tests without starting a Spring context.
  - Note two static/inline client instantiations that affect testability: `UserGroupService.deleteAccountPermanently` (`auth-user-service/src/main/java/com/splitledger/auth/service/UserGroupService.java`) calls `RestClient.create()` inline instead of injecting a `RestClient` bean, and `AuthService` (`auth-user-service/src/main/java/com/splitledger/auth/service/AuthService.java`) constructs `GoogleIdTokenVerifier` internally in its constructor.
- **Spring Context / Persistence Constraints for Integration Tests:**
  - All four JPA services (`auth-user-service`, `expense-ledger-service`, `settlement-wallet-service`, `notification-analytics-service`) configure `spring.profiles.active: dev`, `spring.jpa.hibernate.ddl-auto: validate`, and `spring.flyway.enabled: true` in `src/main/resources/application.yml`, with MySQL-specific DDL (e.g., `MEDIUMTEXT` in `User.java`, `V1__create_*.sql` Flyway migrations). Integration tests loading full Spring contexts should either use `@ActiveProfiles("test")` with Testcontainers MySQL (`mysql-connector-j`) or disable Flyway/MySQL-only config in `src/test/resources/application-test.yml`.

## Coverage & Gaps

Automated test coverage is currently **0%** across all modules. High-priority functional areas with non-trivial logic and zero test coverage include:

- **JWT & Gateway Security (`api-gateway`, `auth-user-service`):**
  - `api-gateway/src/main/java/com/splitledger/gateway/security/JwtAuthGlobalFilter.java`: public route bypass (`/api/v1/auth/**`, `/actuator/**`, `OPTIONS`), SSE `?token=` fallback on `/api/v1/notifications/stream`, RS256 verification, `keyCache` population, and stripping/injecting `X-User-Id` and `X-User-Email`.
  - `auth-user-service/src/main/java/com/splitledger/auth/service/JwtService.java`: RSA keypair loading/generation, RS256 token claims, Redis refresh-token rotation (`getAndDelete`), and access-token blacklisting TTL calculation.
- **Authentication & Account Lifecycle (`auth-user-service`):**
  - `auth-user-service/src/main/java/com/splitledger/auth/service/AuthService.java`: OTP rate limiting (`otp:rate:*`, max 3 per 15 min), attempt lockout (`attempts > 5`), phone normalization (`normalizeOptionalPhone`), Google ID token login/account linking, and password reset flows.
  - `auth-user-service/src/main/java/com/splitledger/auth/service/UserGroupService.java`: group ownership transfer or deletion during `deleteAccountPermanently`, UPI ID validation, and invite code generation/joining.
- **Expense Splitting & Ledger Calculations (`expense-ledger-service`):**
  - `expense-ledger-service/src/main/java/com/splitledger/ledger/service/ExpenseLedgerService.java`: equal-split `BigDecimal` division (`RoundingMode.DOWN`) with remainder added to index `0`, custom split sum validation against `totalAmount`, and `getGroupExpenseBalances` aggregation.
- **Settlement State Machine & Debt Simplification (`settlement-wallet-service`):**
  - `settlement-wallet-service/src/main/java/com/splitledger/settlement/service/SettlementService.java`: idempotency key deduplication (`initiateSettlement`), Redisson `RLock` contention and state transitions (`PENDING`/`REJECTED` -> `CONFIRMATION_PENDING` -> `COMPLETED`/`REJECTED`), greedy debt simplification (`getSimplifiedGroupDebts` with `0.01` epsilon), UPI deep link encoding (`buildUpiDeepLink`), and `checkUserDeletionEligibility`.
  - `settlement-wallet-service/src/main/java/com/splitledger/settlement/service/ExpenseEventConsumer.java`: Kafka `EXPENSE_CREATED` net delta calculation and `existsBySourceIdAndUserIdAndEntryType` deduplication.
- **Notifications & SSE Streaming (`notification-analytics-service`):**
  - `notification-analytics-service/src/main/java/com/splitledger/notify/service/NotificationDispatchService.java`: handling `SETTLEMENT_CLAIM_SUBMITTED`, `SETTLEMENT_COMPLETED`, `SETTLEMENT_REJECTED`, and `ExpenseEvent`, plus fallback behavior when `auth-user-service` or `settlement-wallet-service` HTTP calls fail.
  - `notification-analytics-service/src/main/java/com/splitledger/notify/service/SseRegistryService.java`: concurrent `SseEmitter` registration, dead-emitter removal on `IOException`, and `sync` event fan-out.

## How to Run Tests

Run Maven test lifecycle commands from the repository root (`/home/praveen/Project-switch-2027/Backend/splitledger`):

```bash
# Run test phase across all 7 reactor modules
mvn test -B

# Run tests for a single service and its shared dependency (common-events)
mvn test -pl expense-ledger-service -am -B

# Run a specific test class once tests are added
mvn test -pl settlement-wallet-service -Dtest=SettlementServiceTest
```

**Observed Baseline (`mvn test -B`):**
- Executes `maven-resources-plugin:3.5.0:testResources`, `maven-compiler-plugin:3.16.0:testCompile`, and `maven-surefire-plugin:3.6.1:test` across all modules (`common-events`, `api-gateway`, `auth-user-service`, `expense-ledger-service`, `settlement-wallet-service`, `notification-analytics-service`).
- Reports `No sources to compile` in `default-testCompile` for every module and finishes with `BUILD SUCCESS` and zero tests executed.

---

*Testing analysis: 2026-12-27*
