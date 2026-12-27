# Codebase Structure

**Analysis Date:** 2026-12-27

## Repository Layout

```text
splitledger/
├── pom.xml                               # Multi-module Maven parent POM (Java 21, Spring Boot 4.2.0, Spring Cloud 2026.0.0)
├── compose.yaml                          # Local Docker Compose stack (MySQL, Redis, Kafka, Kafka UI, 5 services, Caddy)
├── render.yaml                           # Render PaaS multi-service deployment blueprint
├── Caddyfile                             # Reverse proxy routing /api/* and /actuator/health to api-gateway:8080
├── Dockerfile.service                    # Local Compose Dockerfile (copies prebuilt target/<service>-1.0.0-SNAPSHOT.jar)
├── Dockerfile.paas                       # Multi-stage Maven + JRE 21 Alpine Dockerfile for PaaS (uses SERVICE_MODULE arg)
├── collect_debug.sh                      # Diagnostic script printing project tree, security filters, and SSE handlers
├── .env                                  # Local environment variables (present, not committed / sensitive)
├── .env.example                          # Environment variable template
├── .gitignore                            # Git ignore rules
├── docker/
│   └── init-databases.sql                # MySQL initialization creating 4 service databases & granting privileges
├── logs/                                 # Runtime service log files (auth.log, gateway.log, ledger.log, notify.log, settlement.log)
├── common-events/                        # Shared event contracts, topic constants, and HTTP header constants
├── api-gateway/                          # Spring Cloud Gateway (WebFlux) edge router and JWT authentication filter
├── auth-user-service/                    # Authentication, user profiles, and expense group management service
├── expense-ledger-service/               # Expense recording, split calculation, and expense event producer service
├── settlement-wallet-service/            # UPI settlement workflow, Redisson locking, ledger projection, and debt simplification
└── notification-analytics-service/       # Kafka event consumer, in-app notifications, SMTP mailer, SSE stream, and support tickets
```

---

## Module Breakdown

### 1. `common-events` (`com.splitledger.events`)
Shared Maven library imported by the four domain microservices (`auth-user-service`, `expense-ledger-service`, `settlement-wallet-service`, `notification-analytics-service`).
- `common-events/pom.xml` — Depends on `spring-boot-starter-validation` and `spring-boot-starter-json`.
- `common-events/src/main/java/com/splitledger/events/`:
  - `ExpenseEvent.java` — Kafka payload record for `expense.events` (`eventId`, `eventType`, `occurredAt`, `groupId`, `expenseId`, `paidByUserId`, `title`, `category`, `totalAmount`, `currency`, `splits`).
  - `SplitSharePayload.java` — Nested record (`userId`, `owedAmount`).
  - `SettlementEvent.java` — Kafka payload record for `settlement.events` (`eventId`, `eventType`, `occurredAt`, `settlementId`, `groupId`, `payerId`, `payeeId`, `amount`, `currency`).
  - `KafkaTopics.java` — Topic and consumer-group constants (`EXPENSE_EVENTS`, `SETTLEMENT_EVENTS`, `EXPENSE_EVENTS_DLT`, `SETTLEMENT_EVENTS_DLT`, `SETTLEMENT_BALANCE_CG`, `ANALYTICS_NOTIFY_CG`).
  - `SplitLedgerHeaders.java` — Internal header constants (`X-User-Id`, `X-User-Email`, `Idempotency-Key`).

### 2. `api-gateway` (`com.splitledger.gateway`)
Spring Cloud Gateway Server WebFlux edge proxy on port `8080`.
- `api-gateway/pom.xml` — Gateway WebFlux, Reactive Redis, Actuator, JJWT (`0.13.0`).
- `api-gateway/src/main/java/com/splitledger/gateway/ApiGatewayApplication.java` — Spring Boot main class.
- `api-gateway/src/main/java/com/splitledger/gateway/security/JwtAuthGlobalFilter.java` — Global WebFlux filter validating RS256 JWTs and propagating `X-User-Id` / `X-User-Email`.
- `api-gateway/src/main/resources/application.yml` — Route definitions (`auth-public-route`, `user-group-route`, `expense-ledger-route`, `settlement-wallet-route`, `notification-support-route`), global CORS, and `app.services.auth-url`.

### 3. `auth-user-service` (`com.splitledger.auth`)
Identity, auth, user profile, and group membership service on port `9081`, owning `splitledger_auth_db`.
- `auth-user-service/pom.xml` — Web, JPA, Validation, Actuator, MySQL, Flyway, Data Redis, Security, Mail, JJWT, `google-api-client`.
- `auth-user-service/src/main/java/com/splitledger/auth/`:
  - `AuthUserServiceApplication.java` — Spring Boot main class.
  - `config/SecurityConfig.java` — `BCryptPasswordEncoder` bean and stateless `SecurityFilterChain`.
  - `controller/AuthController.java` — `/api/v1/auth/*` endpoints (`register/initiate`, `register/verify`, `login`, `google`, `refresh`, `logout`, `forgot-password/initiate`, `forgot-password/reset`, `public-key`).
  - `controller/UserGroupController.java` — `/api/v1/users/*` and `/api/v1/groups/*` endpoints (`me`, `{userId}`, `me/upi`, group creation, join by invite code, list/details).
  - `dto/AuthDtos.java`, `dto/GroupDtos.java` — Request/response record DTOs.
  - `entity/` — `User.java`, `ExpenseGroup.java`, `GroupMember.java`, `GroupMemberId.java`, `GroupRole.java`, `GroupType.java`, `UserDevice.java`, `DevicePlatform.java`.
  - `repository/` — `UserRepository.java`, `ExpenseGroupRepository.java`, `GroupMemberRepository.java`, `UserDeviceRepository.java`.
  - `service/` — `AuthService.java`, `JwtService.java`, `OtpMailService.java`, `UserGroupService.java`.
- `auth-user-service/src/main/resources/`:
  - `application.yml`, `application-dev.yml`
  - `db/migration/V1__create_auth_tables.sql`, `db/migration/V2__add_user_avatar_url.sql`

### 4. `expense-ledger-service` (`com.splitledger.ledger`)
Expense creation and split ledger service on port `9082`, owning `splitledger_ledger_db`.
- `expense-ledger-service/pom.xml` — Web, JPA, Validation, Actuator, MySQL, Flyway, Spring Kafka.
- `expense-ledger-service/src/main/java/com/splitledger/ledger/`:
  - `ExpenseLedgerServiceApplication.java` — Main class with `@PostConstruct` timezone initialization.
  - `config/KafkaTopicConfig.java` — `ProducerFactory<String, Object>` and `KafkaTemplate<String, Object>`.
  - `controller/ExpenseController.java` — `/api/v1/expenses` endpoints (`POST /`, `GET /group/{groupId}`, `GET /group/{groupId}/balances`).
  - `dto/LedgerDtos.java` — Expense and balance DTO records.
  - `entity/` — `Expense.java`, `ExpenseSplit.java`.
  - `repository/ExpenseRepository.java` — Expense queries by `groupId`.
  - `service/ExpenseLedgerService.java` — Split resolution (equal/custom), persistence, raw balance computation, `expense.events` publishing.
- `expense-ledger-service/src/main/resources/`:
  - `application.yml`, `application-dev.yml`
  - `db/migration/V1__create_ledger_tables.sql`

### 5. `settlement-wallet-service` (`com.splitledger.settlement`)
UPI settlement state machine, balance projection, and debt simplification service on port `9083`, owning `splitledger_settlement_db`.
- `settlement-wallet-service/pom.xml` — Web, JPA, Validation, Actuator, MySQL, Flyway, Spring Kafka, Data Redis, `redisson-spring-boot-starter` (`4.3.1`).
- `settlement-wallet-service/src/main/java/com/splitledger/settlement/`:
  - `SettlementWalletServiceApplication.java` — Main class with `@PostConstruct` timezone initialization.
  - `config/KafkaTopicConfig.java` — Kafka producer and consumer factories (`JacksonJsonDeserializer` trusting `com.splitledger.events`).
  - `controller/SettlementController.java` — `/api/v1/settlements/*` endpoints (initiate, `claim-payment`, `verify`, `group/{groupId}`, `balances`, `simplified`, `pending-verifications`, `users/{userId}/deletion-eligibility`).
  - `dto/SettlementDtos.java` — Settlement, balance, and simplified debt DTOs.
  - `entity/` — `Settlement.java`, `SettlementStatus.java`, `GroupLedgerEntry.java`.
  - `repository/` — `SettlementRepository.java`, `GroupLedgerEntryRepository.java`.
  - `service/ExpenseEventConsumer.java` — Kafka listener on `expense.events` (`settlement-balance-cg`).
  - `service/SettlementService.java` — Settlement lifecycle, Redisson locking, UPI deep-link builder, greedy debt simplification, deletion eligibility check, `settlement.events` publishing.
- `settlement-wallet-service/src/main/resources/`:
  - `application.yml`, `application-dev.yml`
  - `db/migration/V1__create_settlement_tables.sql`

### 6. `notification-analytics-service` (`com.splitledger.notify`)
Notification dispatch, real-time SSE streaming, email, and support ticket service on port `9084`, owning `splitledger_analytics_db`.
- `notification-analytics-service/pom.xml` — Web, JPA, Validation, Actuator, MySQL, Flyway, Spring Kafka, Mail.
- `notification-analytics-service/src/main/java/com/splitledger/notify/`:
  - `NotificationAnalyticsServiceApplication.java` — Main class with `@PostConstruct` timezone initialization and `RestClient` `@Bean`.
  - `config/KafkaTopicConfig.java` — Kafka producer and consumer factories.
  - `controller/NotificationController.java` — `/api/v1/notifications`, `/api/v1/notifications/stream` (SSE), `/api/v1/notifications/{id}/read`, and `/api/v1/support`.
  - `dto/NotifyDtos.java` — Notification, support request, and upstream `UserInfo`/`GroupInfo` DTOs.
  - `entity/` — `AppNotification.java`, `SupportTicket.java`.
  - `repository/` — `AppNotificationRepository.java`, `SupportTicketRepository.java`.
  - `service/NotificationDispatchService.java` — Kafka listeners (`settlement.events`, `expense.events`), REST enrichment, DB persistence, SMTP dispatch, support ticket handling.
  - `service/SseRegistryService.java` — In-memory `SseEmitter` registry pushing `connected` and `sync` events.
- `notification-analytics-service/src/main/resources/`:
  - `application.yml`, `application-dev.yml`
  - `db/migration/V1__create_notification_tables.sql`, `db/migration/V2__add_notification_group_context.sql`

---

## Key Packages & Entry Points

| Purpose | File Path |
|---------|-----------|
| Parent build & BOM | `pom.xml` |
| Shared event records & constants | `common-events/src/main/java/com/splitledger/events/*.java` |
| API Gateway entry point | `api-gateway/src/main/java/com/splitledger/gateway/ApiGatewayApplication.java` |
| Edge JWT filter | `api-gateway/src/main/java/com/splitledger/gateway/security/JwtAuthGlobalFilter.java` |
| Auth & User entry point | `auth-user-service/src/main/java/com/splitledger/auth/AuthUserServiceApplication.java` |
| Expense Ledger entry point | `expense-ledger-service/src/main/java/com/splitledger/ledger/ExpenseLedgerServiceApplication.java` |
| Settlement Wallet entry point | `settlement-wallet-service/src/main/java/com/splitledger/settlement/SettlementWalletServiceApplication.java` |
| Notification & SSE entry point | `notification-analytics-service/src/main/java/com/splitledger/notify/NotificationAnalyticsServiceApplication.java` |

**Consistent Per-Service Package Layout:**
Each domain microservice uses `com.splitledger.<service>` with subpackages:
- `config/` — Security or Kafka configuration
- `controller/` — `@RestController` HTTP endpoints and local `@ExceptionHandler` methods
- `dto/` — Java `record` request/response contracts grouped in a single `*Dtos.java` file
- `entity/` — JPA `@Entity` classes and domain enums
- `repository/` — Spring Data `JpaRepository` interfaces
- `service/` — `@Service` business logic and `@KafkaListener` consumers

**Where to Add New Code:**
- **New Kafka event or shared header:** Add a Java `record` or constant in `common-events/src/main/java/com/splitledger/events/`.
- **New gateway route or edge filter rule:** Update `api-gateway/src/main/resources/application.yml` and `api-gateway/src/main/java/com/splitledger/gateway/security/JwtAuthGlobalFilter.java`.
- **New domain endpoint:** Add DTOs to `<service>/src/main/java/com/splitledger/<pkg>/dto/*Dtos.java`, logic to `service/`, and controller mapping to `controller/`.
- **Schema change:** Add a sequential Flyway SQL script (`V<N>__<description>.sql`) under `<service>/src/main/resources/db/migration/` alongside JPA entity updates (`ddl-auto: validate` is enforced).
- **Automated tests:** No `src/test/` directories exist in any module currently; add unit/integration tests under `<module>/src/test/java/com/splitledger/<pkg>/`.

---

## Configuration & Deployment Files

| File | Purpose |
|------|---------|
| `compose.yaml` | Orchestrates `mysql` (`mysql:8.0`, host port `3308`), `redis` (`redis:7.4-alpine`, port `6379`), `kafka` (`apache/kafka:3.8.0` KRaft mode, ports `9092`/`29092`), `kafka-ui` (port `8090`), all 5 Spring Boot services (`9081`–`9084`, `8080`), and `caddy` (`caddy:2.8-alpine`, ports `80`/`443`). |
| `docker/init-databases.sql` | Creates `splitledger_auth_db`, `splitledger_ledger_db`, `splitledger_settlement_db`, and `splitledger_analytics_db` on MySQL initialization. |
| `Caddyfile` | Terminates HTTP/HTTPS for `${DOMAIN_NAME:localhost}`, enables gzip, and reverse-proxies `/api/*` and `/actuator/health` to `api-gateway:8080`. |
| `Dockerfile.service` | Packages prebuilt `<service>/target/<service>-1.0.0-SNAPSHOT.jar` for local `compose.yaml` builds (`-Xms128m -Xmx384m -XX:+UseG1GC`). |
| `Dockerfile.paas` | Multi-stage Docker build (`maven:3.9.9-eclipse-temurin-21` → `eclipse-temurin:21-jre-alpine`) building `common-events,${SERVICE_MODULE}` for PaaS deployment. |
| `render.yaml` | Defines Render web services (`splitledger-gateway`, `splitledger-auth`, `splitledger-ledger`, `splitledger-settlement`, `splitledger-notify`) with `SASL_SSL` Kafka and SSL Redis configuration. |
| `*/src/main/resources/application.yml` | Base Spring Boot configuration (server port, virtual threads, `open-in-view: false`, `ddl-auto: validate`, Flyway, active profile `dev`). |
| `*/src/main/resources/application-dev.yml` | Local development datasource (`localhost:3308`), Redis (`localhost:6379`), Kafka (`localhost:9092`), and Gmail SMTP settings (`auth-user-service`, `notification-analytics-service`). |

**Generated / Non-Source Directories:**
- `*/target/` — Maven build outputs (not committed).
- `logs/` — Local runtime log outputs (`auth.log`, `gateway.log`, `ledger.log`, `notify.log`, `settlement.log`).

---

*Structure analysis: 2026-12-27*
