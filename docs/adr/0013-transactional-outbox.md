# 0013. Transfer events through a transactional outbox (Namastack Outbox)

Status: Accepted
Date: 2026-12-11
Supersedes: 0009

## Context
ADR 0009 sent `TransferCompletedEvent` to Kafka with `kafkaTemplate.send()` after the transfer committed. Commit and
send weren't atomic: a broker outage or a JVM crash after the commit lost the event, and while the broker was down
each transfer waited up to `max.block.ms` on the request thread.

## Decision
- **Library: [Namastack Outbox](https://github.com/namastack/namastack-outbox)** `1.11.1`
  (`namastack-outbox-starter-jdbc` and `namastack-outbox-kafka`, through its BOM). 1.11.x is built on Spring Boot 4.1,
  the project's line; 2.x needs Boot 4.2.
- `TransferService.transfer` calls `Outbox.schedule(event, sourceAccountNumber)` inside its `@Transactional` method.
  The row goes into `outbox_record` in the same transaction as the balances and history, so it exists if and only if
  the transfer committed.
- The library's relay polls `outbox_record` and sends each payload through Boot's `KafkaTemplate` to `bank-transfers`
  (route in `OutboxConfig`). The Kafka key is the record key, `sourceAccountNumber`, as before. The relay waits for the
  broker's ack; a failed send is retried.
- Retries: exponential backoff from 1 s, doubling, capped at 1 min, and `max-retries` = `Integer.MAX_VALUE`, which
  means never give up (the library has no "unlimited" setting). `stop-on-first-failure` keeps one account's events in
  order: a failing event holds back later events with the same key, not other keys.
- `delete-completed-records: true`: the row is deleted once Kafka acknowledged it, so the table holds only pending
  events.
- The three tables (`outbox_record`, `outbox_instance`, `outbox_partition`) are copied from the library's PostgreSQL
  script into `schema.sql` and reset with the rest of the database; the library's schema initialization is off.
- Consumers are unchanged: `@KafkaListener`s on `bank-transfers`, idempotent through `processed_messages` keyed by
  `transferId` (ADR 0012). The message format is unchanged.

## Consequences
- No lost events: a committed transfer's event is sent once Kafka is reachable, also after an app restart (within one
  database lifetime; `schema.sql` wipes pending rows on start, like all other data).
- Kafka is off the request path: a broker outage no longer slows the API or holds DB connections.
- Delivery is still at least once (a crash after the send but before the row is deleted resends it); the idempotent
  consumers handle that.
- Events reach Kafka a little later than before: up to the polling interval (default 2 s).
- The outbox stores the payload's Java class name (`record_type`): renaming or moving `TransferCompletedEvent` breaks
  pending rows. The DDL in `schema.sql` must be re-synced by hand when the library is upgraded.
- Not tested yet: delivery after a broker outage (deferred).
