# Spec: test strategy for banking-system-sample

Implement the test strategy agreed in the "Szablon modelu testów i piramidy" doc in the repo `AdamRyy/banking-system-sample`.
The goal is a set of tests where each feature is tested on the layer that can actually catch its bugs. More tests is not the goal.

Follow `.claude/CLAUDE.md` for everything this spec doesn't override: test names (`shouldExpectedBehaviourWhenStateUnderTest`),
`// given` / `// when` / `// then`, AssertJ, `./mvnw spotless:apply` once at the end, and `./mvnw verify` green before you finish.

**Prerequisite (Adam does it, not part of this work):** commit `OutboxConfig`, `ProcessedMessage`, `ProcessedMessageId`,
`ProcessedMessageRepository`, `ProcessedMessageRepositoryIntegrationTest` and ADRs 0012/0013. They are untracked, yet code on `main` uses them.

## Test source layout (replaces ADR 0006)

Three test source roots under `src/test`, packages unchanged (package-private helpers keep working):

| Root | Contents | Class name | Runner |
| --- | --- | --- | --- |
| `src/test/unit/java` | unit + web slice | anything else | Surefire (`./mvnw test`) |
| `src/test/integration/java` | DB / Kafka integration | `*IntegrationTest` | Failsafe (`./mvnw verify`) |
| `src/test/e2e/java` | E2E | `*E2ETest` | Failsafe (`./mvnw verify`) |

- Move all existing tests (`src/test/java` → `src/test/unit/java`, `src/integrationTest/java` → `src/test/integration/java`).
- `pom.xml`: `testSourceDirectory` = `src/test/unit/java`, build-helper adds the other two; Surefire excludes `*IntegrationTest` and `*E2ETest`,
  Failsafe includes both; Spotless includes all three roots.
- New ADR superseding 0006 (update `docs/adr/README.md`), and update the paths and commands in `.claude/CLAUDE.md`.

## Ground rules

- **Extend, don't duplicate.** Many tests already exist. For each feature, check the "Existing" list first. Add only the missing scenarios.
- **Mocks isolate dependencies.** Don't use them to verify every call. Verify an interaction (`verify(...)`) only when that interaction is the behaviour under test, e.g. that an event is published.
- **Integration tests that check a commit or rollback must not be `@Transactional`.** Read the result in a new transaction, e.g. via `TransactionTemplate` or a fresh repository call. Clean up with `@DirtiesContext` or by deleting the data.
- **No `Thread.sleep()` in tests.** Wait for async results with Awaitility.
- **Unit test classes don't overlap.** A rule is tested only in the unit test of the class that owns it. Balance, limit, accumulation,
  daily reset and zone rules belong only in `AccountTest` / `LimitsTest`. `TransferServiceTest` tests only orchestration: response mapping,
  both accounts changed, history rows, the outbox event, unknown source/target (target looked up before the debit), and ONE rejection test
  (domain exception → no history, no event, target not credited). Delete its overlapping tests (`transfer_amountAboveBalance_*`,
  `transfer_amountAboveRemainingLimit_*`, `transfer_consecutiveTransfers_*`, `transfer_limitUsedYesterday_*`,
  `transfer_validRequest_creditsTargetWithoutUsingItsLimit`), after moving any scenario that `AccountTest` / `LimitsTest` lack.
- **No overlap across layers either.** All cases of a rule live in its owner's test. Every other layer keeps at most ONE case that proves
  the wiring. Prune the existing overlaps:
  - JWT rules belong to `JwtConfigTest`. In `RequestHeadersInterceptorTest`, delete `request_expiredToken_*`, `request_tokenSignedWithAnotherKey_*`,
    `request_tokenWithoutAccountId_*` and `request_tokenWithoutExpiration_*` (keep missing/invalid Authorization → 401 with challenge).
    In `RsaRequestHeadersInterceptorTest`, keep only `shouldAcceptRequestWhenRsaTokenIsValid`.
  - `/{accountId}` ownership belongs to `RequestHeadersInterceptorTest`. Delete `AccountControllerTest.getLimits_accountIdNotMatchingToken_*`.
  - Amount digit limits belong to `TransferRequestValidationTest`. Delete `TransferControllerTest.create_amountOutsideDigitLimits_*`.
  - `TransferIntegrationTest` keeps only what needs the full context: `shouldRunFixedNumberOfQueriesWhenAnyTransfersPageIsRequested` and one 403 case through
    the real filter chain. Delete its transfer, sort, unknown-account and history-page tests (covered by `TransferServiceIntegrationTest`,
    the rollback test, `TransferHistoryIntegrationTest` and `TransferE2ETest`).
  - Kafka integration tests use one representative amount per consumer. The fraud threshold boundaries stay in `FraudDetectionConsumerTest`.
  - The identical malformed-record tests in both consumer unit tests are not overlap: each consumer has its own copy of the guard.

## Test layers

| Layer | Tooling | Runs |
| --- | --- | --- |
| Unit | JUnit + Mockito, no Spring | every build (`./mvnw test`) |
| Web slice | `@WebMvcTest`, service mocked | every build |
| Integration with DB | `@DataJpaTest` or `@SpringBootTest` + Testcontainers PostgreSQL | every PR (`./mvnw verify`) |
| Integration with Kafka | `@SpringBootTest` + Testcontainers Kafka | every PR |
| E2E | `@SpringBootTest(webEnvironment = RANDOM_PORT)` + real HTTP client, PostgreSQL + Kafka | every `./mvnw verify` (there is no CI) |

## Features

### 1. Transfer request validation

- **Web slice:** malformed input (missing fields, wrong types, bad JSON) returns 400 with the error format from ADR 0002. Approach: black-box.
  Existing: `TransferControllerTest.create_invalidRequest_*`, `create_malformedJson_*`. One case per kind of input error (missing field, wrong type, bad JSON);
  no rule boundaries here, those stay in `TransferRequestValidationTest`.
- **Unit:** business rules on the request, e.g. source == target. Approach: black-box.
  Existing: `TransferRequestValidationTest`. Check it covers the boundaries of every rule.

### 2. Daily transfer limit

- **Unit:** the limit rule with a fixed `Clock`. Approach: black-box, boundary values taken from the requirement.
  Scenarios: amount exactly equal to the remaining limit (allowed), limit + 0.01 (rejected), several transfers that add up past the limit, the day boundary (last instant of a day vs first instant of the next), and the time zone of the clock.
  Existing: `LimitsTest`, `AccountTest` (the `TransferServiceTest` limit tests move here or are deleted, see Ground rules). Fill gaps only.
  Time zone: `Limits` ends the window at midnight of the clock's zone, and production uses `Clock.systemUTC()`. Test a UTC clock,
  a `Europe/Warsaw` clock (window ends at local midnight) and a DST-change day. No code change. Report "the limit day is UTC, not Polish local time" as a mismatch.
- **Integration with DB:** the used limit is persisted and accumulates across transfers in separate transactions. It resets on the next day after a reload. Approach: grey-box.
  **Note:** the doc says "summing the day's transfers in the database". The code doesn't sum history rows: it keeps `daily_limit_used` and `daily_limit_reset_at` on `accounts`. Test what the code does and report the mismatch. Don't change the design.

### 3. Transfer execution (balance update)

- **Unit (`TransferServiceTest`):** orchestration only (see Ground rules): both accounts changed, history rows, and that a `TransferCompletedEvent` is scheduled in the outbox. The debit/credit/limit arithmetic is in `AccountTest` / `LimitsTest`. Approach: black-box on the results, with one white-box element: verifying `outbox.schedule(...)`.
- **Integration with DB (service level, not through HTTP):** call `TransferService.transfer` against real PostgreSQL. In a new transaction, check both balances, the used limit and both history rows (OUTGOING and INCOMING). New class, e.g. `TransferServiceIntegrationTest`. Approach: black-box.

### 4. Transaction history

- **Integration with DB (main layer):** filtering by account, sorting (including the id tie-breaker) and paging, with data inserted directly. Approach: grey-box.
  Existing: `TransferHistoryIntegrationTest`. Add the missing paging cases: page boundaries, last partial page, total count.
- **Web slice (optional):** response format and paging parameters, with the service mocked. Existing: `AccountControllerTest.getTransfers_*`. Approach: black-box.

### 5. Optimistic locking

- **Integration with DB:** deterministic, no threads. Bump the row's version before saving a stale copy, then assert `OptimisticLockingFailureException` **and that the balance in the DB is unchanged** (read in a new transaction). Approach: white-box.
  Existing: `AccountRepositoryIntegrationTest.flush_staleVersion_throwsOptimisticLockingFailure`. Extend it with the balance check (no service-level variant).
- **Web slice:** the service throws `OptimisticLockingFailureException` and the API returns 409 `CONCURRENT_MODIFICATION`, so the client can retry. Existing: `TransferControllerTest.shouldReturnConflictWhenConcurrentModificationOccurs`. Approach: grey-box.

### 6. Transaction rollback

- **Integration with DB:** force an exception halfway through a transfer, after the source is debited. Use `@MockitoBean Outbox` whose `schedule` throws a `RuntimeException`: by then the history rows are already INSERTed (IDENTITY ids), so the test proves a real DB rollback. Then read both balances and the used limit in a new transaction: all unchanged, no history rows. The test class must not be `@Transactional`. Approach: white-box.
- **Risk to check:** the doc notes that a custom checked exception wouldn't trigger a rollback by default. The current exceptions (`TransferRejectedException` and its subclasses) extend `RuntimeException`, so the risk doesn't apply today. Add one test with a `RuntimeException` from the collaborator. Report if any checked exception can escape `transfer`.

### 7. Publishing the event to Kafka

The transactional outbox is implemented (Namastack Outbox, ADR 0013): `TransferService` calls `outbox.schedule(event, sourceAccountNumber)`
and the relay sends to `bank-transfers`. The consumers are idempotent via `processed_messages` (ADR 0012). Test this design.

- **No test reads `outbox_record`.** Atomicity is checked from the outside only: commit → event, rollback/rejection → no event.
- **`event/TransferEventIntegrationTest`** (moved from package `controller`): outbox → topic only. A committed transfer produces exactly one
  event keyed by the source account number, with the right payload; a rejected transfer produces none. Consumer assertions move out.
- **`consumer/NotificationConsumerIntegrationTest`** and **`consumer/FraudDetectionConsumerIntegrationTest`**: send a `TransferCompletedEvent`
  straight to the topic with `KafkaTemplate`, assert the consumer's effect (log line / `[FRAUD ALERT]` above the threshold, `processed_messages` row).
  Each has a duplicate test: the same event sent twice → wait until the group committed past the second record → one log line, one row.
  Use unique `transferId`s and no balance changes, so these classes need no `@DirtiesContext` and share a context.
- Unit tests stay one class per consumer: `NotificationConsumerTest`, `FraudDetectionConsumerTest`.
- Replace every `Thread.sleep()` and polling loop with Awaitility, e.g. `await().atMost(Duration.ofSeconds(10)).untilAsserted(...)`.
  Add Awaitility as a test dependency in `pom.xml` (version managed by Spring Boot). Approach: grey-box.

### 8. Complete transfer flow through the API (E2E)

- **One test, happy path only, black-box.** New class `TransferE2ETest` in `src/test/e2e/java`, running a real HTTP server on a random port with PostgreSQL and Kafka from Testcontainers.
  Steps: POST a transfer with a valid JWT, then assert the HTTP response, then assert the event on `bank-transfers` via a test consumer subscribed to the topic (Awaitility), then assert the resulting state.
- **Decided:** no error scenario (every error path is covered on a cheaper layer). State is checked **through the API only**: the POST response
  (`accBalance`, `remainingLimit`), `GET /accounts/{id}/limits` and `GET /accounts/{id}/transfers` for both accounts. No GET exposes a balance,
  so the target balance is left to `TransferServiceIntegrationTest`.

## Done when

- Every feature above has its tests on the listed layers, and duplicates of existing tests were avoided.
- No `Thread.sleep()` remains in tests.
- `./mvnw spotless:apply` was run and `./mvnw verify` passes.
- Tests are in the new three-root layout, with the new ADR and CLAUDE.md updated.
- The PR description lists: the tests added per feature, the existing tests extended, the tests moved, the tests deleted as overlap (each with the test that owns the rule), and the two mismatches found
  (daily limit stored on `accounts` rather than summed from history; the limit day is UTC, not Polish local time).
