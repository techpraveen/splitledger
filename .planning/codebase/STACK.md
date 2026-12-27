# Technology Stack

**Analysis Date:** 2026-12-27

## Languages & Runtimes

**Primary:**
- **Java 21** (`<java.version>21</java.version>` in `pom.xml`) — Used across all 6 Maven modules (`common-events`, `api-gateway`, `auth-user-service`, `expense-ledger-service`, `settlement-wallet-service`, `notification-analytics-service`).
- **Virtual Threads** (`spring.threads.virtual.enabled: true`) — Enabled in `auth-user-service/src/main/resources/application.yml`, `expense-ledger-service/src/main/resources/application.yml`, `settlement-wallet-service/src/main/resources/application.yml`, and `notification-analytics-service/src/main/resources/application.yml`.

**Secondary:**
- **SQL (MySQL 8.0 / InnoDB)** — Flyway schema migrations under `*/src/main/resources/db/migration/*.sql` and database initialization in `docker/init-databases.sql`.
- **YAML** — Spring Boot configuration (`application.yml`, `application-dev.yml`), Docker Compose (`compose.yaml`), and Render Blueprint (`render.yaml`).
- **Bash** — Diagnostic inspection script (`collect_debug.sh`).

**JVM Runtime Images:**
- Build stage: `maven:3.9.9-eclipse-temurin-21` (`Dockerfile.paas`).
- Runtime stage: `eclipse-temurin:21-jre-alpine` (`Dockerfile.paas`, `Dockerfile.service`).

## Frameworks & Dependencies

**Parent & BOM Management (`pom.xml`):**
- **Spring Boot Parent:** `4.2.0` (`org.springframework.boot:spring-boot-starter-parent`)
- **Spring Cloud BOM:** `2026.0.0` (`org.springframework.cloud:spring-cloud-dependencies`)
- **Project Coordinates:** `com.splitledger:splitledger-parent:1.0.0-SNAPSHOT` (`packaging: pom`)

**Core Frameworks by Module:**

| Module | Artifact ID | Port | Core Frameworks & Starters |
|--------|-------------|------|----------------------------|
| Shared Events | `common-events` | N/A (library) | `spring-boot-starter-validation`, `spring-boot-starter-json` (`common-events/pom.xml`) |
| API Gateway | `api-gateway` | `8080` | `spring-cloud-starter-gateway-server-webflux`, `spring-boot-starter-data-redis-reactive`, `spring-boot-starter-actuator` (`api-gateway/pom.xml`) |
| Auth & Users | `auth-user-service` | `9081` | `spring-boot-starter-web`, `spring-boot-starter-data-jpa`, `spring-boot-starter-security`, `spring-boot-starter-data-redis`, `spring-boot-starter-mail`, `spring-boot-starter-flyway`, `spring-boot-starter-validation`, `spring-boot-starter-actuator` (`auth-user-service/pom.xml`) |
| Expense Ledger | `expense-ledger-service` | `9082` | `spring-boot-starter-web`, `spring-boot-starter-data-jpa`, `spring-kafka`, `spring-boot-starter-flyway`, `spring-boot-starter-validation`, `spring-boot-starter-actuator` (`expense-ledger-service/pom.xml`) |
| Settlement & Wallet | `settlement-wallet-service` | `9083` | `spring-boot-starter-web`, `spring-boot-starter-data-jpa`, `spring-kafka`, `spring-boot-starter-data-redis`, `spring-boot-starter-flyway`, `spring-boot-starter-validation`, `spring-boot-starter-actuator` (`settlement-wallet-service/pom.xml`) |
| Notifications & Analytics | `notification-analytics-service` | `9084` | `spring-boot-starter-web`, `spring-boot-starter-data-jpa`, `spring-kafka`, `spring-boot-starter-mail`, `spring-boot-starter-flyway`, `spring-boot-starter-validation`, `spring-boot-starter-actuator` (`notification-analytics-service/pom.xml`) |

**Key Third-Party Libraries:**
- **JJWT (`0.13.0`):** `io.jsonwebtoken:jjwt-api`, `jjwt-impl`, `jjwt-jackson` — RS256 JWT signing in `auth-user-service` (`JwtService.java`) and signature verification in `api-gateway` (`JwtAuthGlobalFilter.java`).
- **Redisson (`4.3.1`):** `org.redisson:redisson-spring-boot-starter` — Distributed `RLock` concurrency control in `settlement-wallet-service` (`SettlementService.java`).
- **Google API Client (`2.7.2`):** `com.google.api-client:google-api-client` — `GoogleIdTokenVerifier` for Google OAuth ID token validation in `auth-user-service` (`AuthService.java`).
- **MySQL Connector/J:** `com.mysql:mysql-connector-j` (runtime scope in all 4 domain services).
- **Flyway MySQL:** `org.flywaydb:flyway-mysql` (coupled with `spring-boot-starter-flyway` in all 4 domain services).
- **Lombok:** `org.projectlombok:lombok` (`optional: true` in `pom.xml`, wired into `maven-compiler-plugin` annotation processor paths).

## Build & Tooling

**Build System:**
- **Apache Maven** multi-module reactor (`pom.xml`); no Maven Wrapper (`mvnw`) is committed in the repository root.
- `spring-boot-maven-plugin` configured in all 5 runnable service modules (`api-gateway/pom.xml`, `auth-user-service/pom.xml`, `expense-ledger-service/pom.xml`, `settlement-wallet-service/pom.xml`, `notification-analytics-service/pom.xml`).
- `Dockerfile.paas` builds individual service JARs using `maven:3.9.9-eclipse-temurin-21` with `mvn clean package -pl common-events,${SERVICE_MODULE} -am -DskipTests -B`.

**IDE & Diagnostic Tooling:**
- Eclipse / Spring Tool Suite project metadata: `.project`, `.settings/`.
- Diagnostic script: `collect_debug.sh` (prints repository tree and inspects JWT/security/SSE source files).

**Testing:**
- Not detected — No `src/test/` directories or test framework dependencies (`spring-boot-starter-test`, JUnit) are declared in any `pom.xml`.

## Containerization & Deployment

**Dockerfiles:**
- `Dockerfile.paas` — Multi-stage build (`maven:3.9.9-eclipse-temurin-21` -> `eclipse-temurin:21-jre-alpine`) parameterized by `ARG SERVICE_MODULE`. Exposes `8080` and runs with `-XX:+UseContainerSupport -XX:MaxRAMPercentage=75.0 -Dserver.port=${PORT:-8080}`.
- `Dockerfile.service` — Runtime image (`eclipse-temurin:21-jre-alpine`) for local Compose builds parameterized by `ARG SERVICE_NAME`. Installs `tzdata` and `curl`, configures `TZ=Asia/Kolkata`, and launches `/app/app.jar` with `JAVA_OPTS="-Xms128m -Xmx384m -XX:+UseG1GC"`.

**Local Orchestration (`compose.yaml`):**
- **Infrastructure containers:**
  - `mysql:8.0` (`splitledger-mysql`, ports `3308:3306`, mounts `docker/init-databases.sql`)
  - `redis:7.4-alpine` (`splitledger-redis`, port `6379:6379`)
  - `apache/kafka:3.8.0` (`splitledger-kafka`, KRaft single-node broker+controller, ports `9092:9092` external, `29092` internal, `9093` controller)
  - `provectuslabs/kafka-ui:latest` (`splitledger-kafka-ui`, port `8090:8080`)
  - `caddy:2.8-alpine` (`splitledger-caddy`, ports `80:80`, `443:443`, mounts `Caddyfile`)
- **Application containers:** `auth-user-service` (`9081`), `expense-ledger-service` (`9082`), `settlement-wallet-service` (`9083`), `notification-analytics-service` (`9084`), `api-gateway` (`8080`).

**PaaS Deployment (`render.yaml`):**
- Render Blueprint defining 5 `web` Docker services (`splitledger-gateway`, `splitledger-auth`, `splitledger-ledger`, `splitledger-settlement`, `splitledger-notify`) on `plan: free` built from `Dockerfile.paas`.

## Environment & Configuration

**Profiles & Defaults:**
- All 4 domain services activate `spring.profiles.active: dev` by default in `src/main/resources/application.yml`, loading local MySQL (`localhost:3308`), Redis (`localhost:6379`), Kafka (`localhost:9092`), and Gmail SMTP defaults from `src/main/resources/application-dev.yml`.
- `api-gateway` uses a single `api-gateway/src/main/resources/application.yml` with env-var fallbacks pointing to `http://localhost:9081`–`9084`.
- Default JVM/application timezone is `Asia/Kolkata` (`APP_TIMEZONE`, initialized via `@PostConstruct` in `ExpenseLedgerServiceApplication.java`, `SettlementWalletServiceApplication.java`, and `NotificationAnalyticsServiceApplication.java`).
- Tomcat `server.tomcat.max-locale-count` is capped at `50` across all 5 service `application.yml` files.

**Environment Files & Ignored Artifacts:**
- `.env` and `.env.example` are present in the repository root (contents not inspected).
- `.gitignore` excludes `.env`, `*.pem`, `*.key`, `application-local.yml`, `target/`, `*.jar`, `*.log`.

**Environment Variable Names Observed (`application*.yml`, `compose.yaml`, `render.yaml`, `Caddyfile`):**
- **Build / PaaS:** `SERVICE_MODULE`, `SERVICE_NAME`, `PORT`, `JAVA_TOOL_OPTIONS`, `JAVA_OPTS`, `SERVER_TOMCAT_MAX_LOCALE_COUNT`, `APP_TIMEZONE`, `DOMAIN_NAME`
- **Service URLs:** `AUTH_SERVICE_URL`, `LEDGER_SERVICE_URL`, `SETTLEMENT_SERVICE_URL`, `NOTIFY_SERVICE_URL`, `APP_FRONTEND_URL`, `APP_SUPPORT_EMAIL`
- **Databases:** `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`, `MYSQL_ROOT_PASSWORD`, `MYSQL_USER`, `MYSQL_PASSWORD`
- **Redis:** `SPRING_DATA_REDIS_HOST`, `SPRING_DATA_REDIS_PORT`, `SPRING_DATA_REDIS_PASSWORD`, `SPRING_DATA_REDIS_SSL_ENABLED`
- **Kafka:** `KAFKA_BOOTSTRAP_SERVERS`, `SPRING_KAFKA_BOOTSTRAP_SERVERS`, `KAFKA_TOPIC_EXPENSE_EVENTS`, `KAFKA_TOPIC_SETTLEMENT_EVENTS`, `KAFKA_SETTLEMENT_CONSUMER_GROUP`, `KAFKA_NOTIFY_CONSUMER_GROUP`, `SPRING_KAFKA_PROPERTIES_SECURITY_PROTOCOL`, `SPRING_KAFKA_PROPERTIES_SASL_MECHANISM`, `SPRING_KAFKA_PROPERTIES_SASL_JAAS_CONFIG`
- **Auth / Mail / OAuth:** `SPLITLEDGER_JWT_PRIVATE_KEY`, `SPLITLEDGER_JWT_PUBLIC_KEY`, `JWT_PRIVATE_KEY`, `JWT_PUBLIC_KEY`, `GOOGLE_CLIENT_ID`, `MAIL_USERNAME`, `MAIL_APP_PASSWORD`

---

*Stack analysis: 2026-12-27*
