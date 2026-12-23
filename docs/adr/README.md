# Architecture Decision Records

| ADR | Decision |
|---|---|
| [0001](0001-required-request-headers.md) | Required request headers (superseded by 0010) |
| [0002](0002-uniform-error-responses.md) | Uniform error responses |
| [0003](0003-money-as-bigdecimal.md) | Money as BigDecimal with scale 2 |
| [0004](0004-transfers-transaction-and-optimistic-locking.md) | Transfers: one transaction with optimistic locking |
| [0005](0005-test-strategy.md) | Test strategy |
| [0006](0006-separate-integration-test-source-set.md) | Separate source set for integration tests (superseded by 0014) |
| [0007](0007-paginated-list-endpoints.md) | Paginated list endpoints |
| [0008](0008-postgresql-in-docker.md) | PostgreSQL in Docker, Testcontainers for integration tests |
| [0009](0009-transfer-events-on-kafka.md) | Transfer events on Kafka, sent after commit (superseded by 0013) |
| [0010](0010-jwt-account-authorization.md) | JWT authentication and account-scoped authorization |
| [0011](0011-kafka-topics-in-docker-compose.md) | Kafka topics created by Docker Compose |
| [0012](0012-idempotent-consumers.md) | Idempotent Kafka consumers via `processed_messages` |
| [0013](0013-transactional-outbox.md) | Transfer events through a transactional outbox (Namastack Outbox) |
| [0014](0014-test-source-roots-and-layers.md) | Test source roots per layer (unit / integration / e2e), one owner per rule |
| [0015](0015-test-naming-conventions.md) | Test method names `shouldXWhenY`, mandatory `IntegrationTest` / `E2ETest` class suffixes |

To add one, copy the format into `NNNN-short-title.md` using the next number, add it here, and import it
in `CLAUDE.md`. Don't rewrite an accepted ADR to change a decision: add a new ADR, set the old one's
status to `Superseded by NNNN`, and remove its import from `CLAUDE.md` (only accepted ADRs are imported).
