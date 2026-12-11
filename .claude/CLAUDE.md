# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

Spring Boot (Java 25, Lombok, Spring Data JPA) sample banking REST API.

**Versions:** look them up, don't assume them. `pom.xml` has Spring Boot (the parent, which also manages most dependency versions), Java and the build plugins; `docker-compose.yml` has the PostgreSQL, Kafka and Kafka UI image tags. The PostgreSQL and Kafka tags are repeated in `TestcontainersConfiguration` and `KafkaTestcontainersConfiguration`, so change both places together (the Kafka tag is in two Compose services, `kafka` and `kafka-init`). Don't write other version numbers into this file.

State lives in PostgreSQL 17 running in Docker (`docker-compose.yml`; the app itself runs on the host), rebuilt on every start: `schema.sql` drops and creates the tables (Hibernate only validates them, `ddl-auto=validate`) and `data.sql` seeds two test accounts (ids 1 and 2). Change the schema in `schema.sql` and the entity together, or startup fails. `docker-compose.yml` also starts a single-node Kafka broker (KRaft, `localhost:9092`, container `banking-kafka`). The one-shot `kafka-init` service creates topic `bank-transfers` (3 partitions, RF 1); the app only connects (`spring.kafka.*`) and knows the topic name (`KafkaTopics`). `spring.kafka.listener.missing-topics-fatal=true`, so `spring-boot:run` needs Kafka running with the topic created, and every `@SpringBootTest` class uses `@BankingSpringBootTest` instead (it imports both Testcontainers configurations and sets the test JWT properties; the `@DataJpaTest` classes import only `TestcontainersConfiguration`). Config is `src/main/resources/application.yml` (no `.properties`). `TransferService` writes a `TransferCompletedEvent` into the transactional outbox (Namastack Outbox, `Outbox.schedule(event, sourceAccountNumber)`, table `outbox_record` in `schema.sql`, library schema init off) in the transfer's transaction; the library's relay sends it as JSON to `bank-transfers` (route in `OutboxConfig`), keyed by `sourceAccountNumber`, retries forever with backoff and deletes the row once Kafka acked it (ADR 0013); `transferId` is the OUTGOING history row's id. A rollback writes no outbox row, so a `@SpringBootTest` that checks events must not be `@Transactional` (see `TransferEventIntegrationTest`, which uses `@DirtiesContext` because it commits). Consumer settings (group `banking-system`, JSON via `ErrorHandlingDeserializer`) are configured, and two `@KafkaListener`s in `consumer` read `bank-transfers`, each in its own group so both get every event: `NotificationConsumer` (`notification-service-group`) logs every transfer, `FraudDetectionConsumer` (`fraud-detection-group`) logs a `[FRAUD ALERT]` for amounts above 10 000 PLN. Both are idempotent: in a `@Transactional` listener they first insert into `processed_messages` (PK `subscriber_id` = group id, `msg_id` = `transferId`) with `ON CONFLICT DO NOTHING` and skip the event when no row was inserted (ADR 0012). Seed account 1 (balance 50 000, daily limit 50 000) can exceed that threshold. Kafka UI (`banking-kafka-ui`) runs on http://localhost:8081 and reaches the broker through its container-only listener `kafka:29092`; host clients use `localhost:9092`.

## Commands

```bash
cp .env.example .env                      # once: DB credentials (git-ignored), read by compose and the app
docker compose up -d                      # start PostgreSQL first (needed for spring-boot:run)
./mvnw test                               # unit tests only
./mvnw verify                             # unit + integration + E2E tests (needs Docker: Testcontainers)
./mvnw test -Dtest=TransferServiceTest    # one unit test class
./mvnw test -Dtest=TransferServiceTest#methodName   # one unit test method
./mvnw test-compile failsafe:integration-test failsafe:verify -Dit.test=TransferIntegrationTest   # one integration or E2E test class
./mvnw spring-boot:run                    # start on port 8080
./mvnw spotless:apply                     # format all Java sources (palantir-java-format); no compile
```

Tests live in three roots (ADR 0014): `src/test/unit/java` (unit and `@WebMvcTest`), `src/test/integration/java`
(`*IntegrationTest`, Testcontainers) and `src/test/e2e/java` (`*E2ETest`, real HTTP). Maven picks the runner by class
name, not by directory: `*IntegrationTest` and `*E2ETest` run in Failsafe, everything else in Surefire. Test each rule
fully only in its owner's test; other layers get at most one wiring case.

Transfers change the data until the app restarts, so run manual requests against a freshly started app.

## Conventions

- **Package dependencies:** `ArchitectureTest` (ArchUnit, unit root) enforces them: controller ↛ repository,
  service ↛ controller, consumer ↛ controller, event ↛ controller/repository. Add new layer rules there.

- **Formatting:** palantir-java-format through Spotless (`pom.xml`). `./mvnw verify` runs `spotless:check` and fails
  on unformatted code. When a set of Java changes is finished, run `./mvnw spotless:apply` once at the end, not after
  every edit.
- **Comments:** keep Javadoc and comments short, and add them only where the code is complicated or misleading (e.g. a hidden lazy load, no `save()` because of dirty checking). Don't comment code that already explains itself. The `// given`,
  `// when` and `// then` section markers in tests are exempt: they're required (see Test structure), even where
  the code is obvious.
- **Test assertions:** AssertJ (`assertThat`, `assertThatThrownBy`), not JUnit `Assertions`. Money compared with
  `isEqualTo` also checks scale (2 places); use `isEqualByComparingTo` only when the scale doesn't matter.
- **Test structure:** split each test method body into `// given`, `// when` and `// then` sections, each marked
  with that comment. When the action and the check are one statement (e.g. `assertThatThrownBy`, a MockMvc
  `perform(...).andExpect(...)` chain), use a single `// when & then` comment. Assertions that check the starting
  state (e.g. a seeded value before it changes) belong in `// given`, not `// then`.
- **Test names:** `behaviour_scenario_expectedResult`, three camelCase parts separated by underscores, e.g.
  `transfer_amountAboveBalance_throwsAndLeavesStateUnchanged`, `getTransfers_unknownAccount_returnsNotFound`. The
  behaviour is the real name of the method under test (`create`, not `createTransfer`; `on` for consumers;
  `jwtDecoder` for configuration that fails at startup). For an exception, name its type (`throwsJwtException`).
- **Database schema:** `schema.sql` holds only basic constraints: PRIMARY KEY, NOT NULL, UNIQUE, FOREIGN KEY, DEFAULT. No CHECK constraints and no native ENUM types. Business rules (lengths, ranges, allowed values) live in Java: Bean Validation on the entities (runs at flush) or domain methods. Enums are `VARCHAR` columns, mapped with `@Enumerated(EnumType.STRING)` + `@JdbcTypeCode(SqlTypes.VARCHAR)`. Index names start with `idx_`.

## Architecture

Architecture decisions live in `docs/adr`, one ADR per decision (index: `docs/adr/README.md`):

@docs/adr/0002-uniform-error-responses.md
@docs/adr/0003-money-as-bigdecimal.md
@docs/adr/0004-transfers-transaction-and-optimistic-locking.md
@docs/adr/0007-paginated-list-endpoints.md
@docs/adr/0008-postgresql-in-docker.md
@docs/adr/0010-jwt-account-authorization.md
@docs/adr/0011-kafka-topics-in-docker-compose.md
@docs/adr/0012-idempotent-consumers.md
@docs/adr/0013-transactional-outbox.md
@docs/adr/0014-test-source-roots-and-layers.md
