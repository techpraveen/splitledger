# Coding Conventions

**Analysis Date:** 2026-12-27

## Package & Naming Conventions

### Maven Modules & Base Packages

All modules inherit from `com.splitledger:splitledger-parent` (`pom.xml`, Java 21, Spring Boot `4.2.0`, Spring Cloud `2026.0.0`) and use distinct root packages under `com.splitledger`:

- `common-events` (`common-events/pom.xml`) -> `com.splitledger.events`
- `api-gateway` (`api-gateway/pom.xml`) -> `com.splitledger.gateway`
- `auth-user-service` (`auth-user-service/pom.xml`) -> `com.splitledger.auth`
- `expense-ledger-service` (`expense-ledger-service/pom.xml`) -> `com.splitledger.ledger`
- `settlement-wallet-service` (`settlement-wallet-service/pom.xml`) -> `com.splitledger.settlement`
- `notification-analytics-service` (`notification-analytics-service/pom.xml`) -> `com.splitledger.notify`

### Subpackage Layout

Follow the standard layered subpackage split inside each microservice:

- `config` — Spring configuration beans (e.g., `auth-user-service/src/main/java/com/splitledger/auth/config/SecurityConfig.java`, `expense-ledger-service/src/main/java/com/splitledger/ledger/config/KafkaTopicConfig.java`, `settlement-wallet-service/src/main/java/com/splitledger/settlement/config/KafkaTopicConfig.java`, `notification-analytics-service/src/main/java/com/splitledger/notify/config/KafkaTopicConfig.java`)
- `controller` — `@RestController` endpoints (`AuthController.java`, `UserGroupController.java`, `ExpenseController.java`, `SettlementController.java`, `NotificationController.java`)
- `dto` — Grouped DTO container classes (`AuthDtos.java`, `GroupDtos.java`, `LedgerDtos.java`, `SettlementDtos.java`, `NotifyDtos.java`)
- `entity` — JPA `@Entity` classes, `@Embeddable` IDs, and domain enums (`User.java`, `ExpenseGroup.java`, `GroupMember.java`, `GroupMemberId.java`, `Settlement.java`, `SettlementStatus.java`, etc.)
- `repository` — Spring Data `JpaRepository` interfaces (`UserRepository.java`, `ExpenseRepository.java`, `SettlementRepository.java`, etc.)
- `service` — `@Service` business logic and `@Component` Kafka consumers (`AuthService.java`, `ExpenseLedgerService.java`, `SettlementService.java`, `ExpenseEventConsumer.java`, `NotificationDispatchService.java`, `SseRegistryService.java`)
- `security` — Gateway-only WebFlux filter package (`api-gateway/src/main/java/com/splitledger/gateway/security/JwtAuthGlobalFilter.java`)

### Class, File, & Schema Naming

- **Application entrypoints:** Name `<Service>Application` in the service root package (`ApiGatewayApplication`, `AuthUserServiceApplication`, `ExpenseLedgerServiceApplication`, `SettlementWalletServiceApplication`, `NotificationAnalyticsServiceApplication`).
- **Controllers:** Suffix with `Controller` (`AuthController`, `UserGroupController`, `ExpenseController`, `SettlementController`, `NotificationController`).
- **Services & Kafka listeners:** Suffix business services with `Service` (`JwtService`, `OtpMailService`, `UserGroupService`, `SettlementService`) and standalone Kafka listeners with `Consumer` (`ExpenseEventConsumer`).
- **Repositories:** Name `<EntityName>Repository` (`ExpenseGroupRepository`, `GroupLedgerEntryRepository`, `AppNotificationRepository`).
- **DTO containers:** Wrap domain request/response records inside a `public final class <Domain>Dtos` (`AuthDtos`, `GroupDtos`, `LedgerDtos`, `SettlementDtos`, `NotifyDtos`).
- **Constants holders:** Use `public final class` with a `private` constructor and `public static final` constants (`common-events/src/main/java/com/splitledger/events/KafkaTopics.java`, `common-events/src/main/java/com/splitledger/events/SplitLedgerHeaders.java`).
- **Database tables & columns:** Use `snake_case` plural table names (`users`, `expense_groups`, `group_members`, `user_devices`, `expenses`, `expense_splits`, `group_ledger_entries`, `settlements`, `notifications`, `support_tickets`) and `snake_case` column names (`full_name`, `paid_by_user_id`, `delta_amount`, `created_at`).
- **Flyway migrations:** Place SQL scripts in `<service>/src/main/resources/db/migration/` using `V<N>__<snake_case_description>.sql` (e.g., `auth-user-service/src/main/resources/db/migration/V1__create_auth_tables.sql`, `V2__add_user_avatar_url.sql`).

## Layering & Patterns

### Layered Request Flow

Microservices use a three-layer architecture (`Controller -> Service -> Repository`) with no separate mapper or facade layer:

1. **API Gateway (`api-gateway`):** `JwtAuthGlobalFilter` (`GlobalFilter`, `Ordered` at precedence `-100`) bypasses `/api/v1/auth/**`, `/actuator/**`, and `OPTIONS` requests; extracts Bearer tokens (or `?token=` for `/api/v1/notifications/stream`); verifies RS256 signatures against the public key cached from `auth-user-service` (`GET /api/v1/auth/public-key`); strips any client-provided `X-User-Id` / `X-User-Email` headers; and sets trusted `X-User-Id` and `X-User-Email` headers downstream.
2. **Controllers:** Accept `@RequestHeader(SplitLedgerHeaders.USER_ID)`, `@PathVariable`, and `@Valid @RequestBody` DTOs, delegate directly to a service method, and return DTO records (or entities in `NotificationController.createSupportTicket` returning `SupportTicket`).
3. **Services:** Own `@Transactional` / `@Transactional(readOnly = true)` boundaries, domain validation, distributed locking, inter-service HTTP calls, and Kafka event publishing.
4. **Repositories:** Extend `JpaRepository<Entity, ID>` using Spring Data derived query methods (`findByGroupIdOrderByCreatedAtDesc`, `existsBySourceIdAndUserIdAndEntryType`, `findByIdempotencyKey`).

### Dependency Injection & Security Boundary

- Prefer Lombok `@RequiredArgsConstructor` with `private final` dependencies (`ExpenseController`, `ExpenseLedgerService`, `SettlementService`, `NotificationDispatchService`, `OtpMailService`, `UserGroupService`).
- Use an explicit constructor when constructor logic or `@Value` parameter injection is needed (`AuthService`, `JwtService`, `JwtAuthGlobalFilter`).
- Downstream services trust gateway-injected headers (`SplitLedgerHeaders.USER_ID = "X-User-Id"`). In `auth-user-service/src/main/java/com/splitledger/auth/config/SecurityConfig.java`, Spring Security disables CSRF, enforces `SessionCreationPolicy.STATELESS`, and sets `.authorizeHttpRequests(auth -> auth.anyRequest().permitAll())`, keeping `BCryptPasswordEncoder` as a `@Bean` for password hashing.

### Concurrency, Idempotency, & Inter-Service Communication

- **Distributed locking:** Guard concurrent settlement state transitions with Redisson `RLock` (`redissonClient.getLock("lock:settlement:" + settlementId)` with `tryLock(5, 10, TimeUnit.SECONDS)` and `lock.isHeldByCurrentThread()` unlock in `finally`) in `settlement-wallet-service/src/main/java/com/splitledger/settlement/service/SettlementService.java`.
- **HTTP idempotency:** Accept optional `@RequestHeader(value = SplitLedgerHeaders.IDEMPOTENCY_KEY, required = false)` (`Idempotency-Key`) and persist it on a unique column (`Settlement.idempotencyKey`), returning the existing record if already present (`SettlementService.initiateSettlement`).
- **Event consumer idempotency:** Deduplicate Kafka ledger writes with composite existence checks (`ledgerEntryRepository.existsBySourceIdAndUserIdAndEntryType(sourceId, userId, type)`) in `ExpenseEventConsumer.onExpenseCreated` and `SettlementService.recordCompletedSettlementInLedger`.
- **Synchronous HTTP clients:** Use Spring `RestClient` in servlet services (`RestClient.create()` directly in `UserGroupService.deleteAccountPermanently`; injected `@Bean RestClient` from `NotificationAnalyticsServiceApplication` in `NotificationDispatchService`) and reactive `WebClient` in `api-gateway` (`JwtAuthGlobalFilter`).
- **Asynchronous events & SSE:** Publish `ExpenseEvent` and `SettlementEvent` records via `KafkaTemplate<String, Object>` keyed by `groupId` (`expenseLedgerService`, `SettlementService`), and fan out real-time `sync` events over `SseEmitter` via `SseRegistryService` (`ConcurrentHashMap<String, CopyOnWriteArrayList<SseEmitter>>`).

## DTOs, Entities, & Mapping

### DTO Style

- Define immutable Java `record` types nested inside `*Dtos` container classes (`AuthDtos`, `GroupDtos`, `LedgerDtos`, `SettlementDtos`, `NotifyDtos`) or as top-level records in `common-events` (`ExpenseEvent`, `SettlementEvent`, `SplitSharePayload`).
- Preserve backwards compatibility on evolving response records via compact overloaded constructors (`AuthDtos.UserSummary`, `AuthDtos.MessageResponse`, `GroupDtos.MemberDetail`).
- Never use Lombok annotations on DTO records.

### Entity Style

- Annotate JPA entities with `@Entity`, `@Table(name = ...)`, and Lombok `@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder` (avoid `@Data` on entities).
- Store primary and foreign keys as `String` UUIDs (`@Column(length = 36)`), generating IDs in `@PrePersist`:

```java
@PrePersist
void onCreate() {
    if (id == null) id = UUID.randomUUID().toString();
    if (createdAt == null) createdAt = LocalDateTime.now();
}
```

- Use `@EmbeddedId` with `@Embeddable` `@EqualsAndHashCode` composite key classes for join tables (`GroupMember` + `GroupMemberId`).
- Persist enums as strings via `@Enumerated(EnumType.STRING)` (`GroupType`, `GroupRole`, `DevicePlatform`, `SettlementStatus`).
- Store currency amounts in `BigDecimal` with `@Column(precision = 12, scale = 2)` (`Expense.totalAmount`, `ExpenseSplit.owedAmount`, `GroupLedgerEntry.deltaAmount`, `Settlement.amount`), applying `RoundingMode.DOWN` + first-member remainder assignment in `ExpenseLedgerService.resolveSplits` and `RoundingMode.HALF_UP` in `SettlementService`.
- **Observed inconsistency (timestamps):** `User`, `Expense`, `GroupLedgerEntry`, `Settlement`, `AppNotification`, and `SupportTicket` use `LocalDateTime.now()`, whereas `ExpenseGroup`, `GroupMember`, `UserDevice`, `ExpenseEvent`, and `SettlementEvent` use `Instant.now()`.

### Mapping

- Perform DTO-to-entity and entity-to-DTO mapping manually inside service classes via private helper methods (`ExpenseLedgerService.toResponse`, `SettlementService.toResponse`) or inline constructor calls (`UserGroupService`, `NotificationDispatchService`). No MapStruct or ModelMapper is used.

## Error Handling & Validation

### Request Validation

- Enforce structural constraints on DTO `record` components using Jakarta Bean Validation annotations: `@NotBlank`, `@NotNull`, `@Email`, `@Size`, `@DecimalMin("0.01")`, and `@Valid` for nested collections (`@Valid List<SplitItemRequest> customSplits` in `LedgerDtos.CreateExpenseRequest`).
- Trigger validation in controllers with `@Valid @RequestBody`.

### Business Exceptions & HTTP Error Mapping

- Throw `IllegalArgumentException` for domain/validation failures (duplicate email, expired/invalid OTP, split sum mismatch, unauthorized payer/payee, missing rejection remarks, entity not found) and `IllegalStateException` for lock acquisition timeouts, service check failures, or invalid key configuration.
- Controllers handle errors locally with `@ExceptionHandler` returning `Map.of("error", ex.getMessage())`:
  - `AuthController`, `UserGroupController`, `ExpenseController`, `SettlementController`, and `NotificationController` all map `IllegalArgumentException` to `HttpStatus.BAD_REQUEST` (`400`).
  - `UserGroupController` additionally maps `IllegalStateException` to `HttpStatus.CONFLICT` (`409`).
- **Gap to note:** There is no shared `@RestControllerAdvice` handler, and `SettlementController` does not define an `@ExceptionHandler(IllegalStateException.class)` for lock timeouts thrown by `SettlementService`.
- **Best-effort side effects:** In `NotificationDispatchService`, external enrichment lookups (`fetchGroupName`, `fetchUser`, `fetchSettlementUtr`) and SMTP delivery (`sendEmail`) catch `Exception`, log a warning/error, and degrade gracefully so notification persistence and SSE push continue.

## Logging & Config Style

### Logging

- Use Lombok `@Slf4j` with SLF4J `{}` parameterized placeholders (`JwtAuthGlobalFilter`, `OtpMailService`, `NotificationDispatchService`, `SseRegistryService`).
- Avoid logging credentials or tokens in production; `OtpMailService` logs OTPs at `log.warn` only when `spring.mail.username` is blank (`[DEV-MODE OTP]`).
- Most core transactional services (`AuthService`, `UserGroupService`, `ExpenseLedgerService`, `SettlementService`) and all controllers currently omit `@Slf4j` loggers.

### Configuration & Profiles

- Configure each service with `src/main/resources/application.yml` (shared defaults, `spring.profiles.active: dev`) and `src/main/resources/application-dev.yml` (local MySQL on port `3308`, Redis on `6379`, Kafka on `9092`, Gmail SMTP).
- Parameterize environment-specific values with `${ENV_VAR:default}` placeholders (e.g., `${AUTH_SERVICE_URL:http://localhost:9081}`, `${APP_TIMEZONE:Asia/Kolkata}`, `${KAFKA_BOOTSTRAP_SERVERS:localhost:9092}`).
- Standardized JPA/runtime settings across all four backend services (`auth-user-service`, `expense-ledger-service`, `settlement-wallet-service`, `notification-analytics-service`):
  - `spring.threads.virtual.enabled: true`
  - `spring.jpa.open-in-view: false`
  - `spring.jpa.hibernate.ddl-auto: validate`
  - `spring.flyway.enabled: true` and `spring.flyway.baseline-on-migrate: true`
  - `server.tomcat.max-locale-count: 50`
- **Timezone initialization:** `ExpenseLedgerServiceApplication`, `SettlementWalletServiceApplication`, and `NotificationAnalyticsServiceApplication` set `TimeZone.setDefault(TimeZone.getTimeZone(ZoneId.of(appTimezone)))` in `@PostConstruct` (default `Asia/Kolkata`), whereas `auth-user-service` omits `@PostConstruct` timezone initialization and configures `serverTimezone=UTC` in `application-dev.yml`.
- **Kafka serializer note:** `application-dev.yml` in `expense-ledger-service`, `settlement-wallet-service`, and `notification-analytics-service` declares `org.springframework.kafka.support.serializer.JsonSerializer` / `JsonDeserializer`, while `KafkaTopicConfig` explicitly constructs `ProducerFactory` / `ConsumerFactory` beans with `JacksonJsonSerializer` / `JacksonJsonDeserializer` and `addTrustedPackages("com.splitledger.events", "*")`.

---

*Convention analysis: 2026-12-27*
