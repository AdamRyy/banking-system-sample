# 0012. Idempotent Kafka consumers via `processed_messages`

Status: Accepted
Date: 2026-12-11

## Context
Delivery on `bank-transfers` is at least once (ADR 0009). A rebalance, a crash before the offset commit or a
redelivery hands the same `TransferCompletedEvent` to a consumer again, and each consumer acted on every copy
(a second SMS, a second fraud alert).

## Decision
- Table `processed_messages`, primary key `(subscriber_id, msg_id)`, plus `processed_at` set from the app's
  `Clock`. `subscriber_id` is the consumer's group id (`NotificationConsumer.GROUP_ID`,
  `FraudDetectionConsumer.GROUP_ID`), `msg_id` is the event's `transferId`. No FK to `transfer_history.transfer_id`: the
  consumers stand for other services.
- Each listener method is `@Transactional` and **inserts the marker first**, through
  `ProcessedMessageRepository.insertIfAbsent` (`INSERT ... ON CONFLICT DO NOTHING`, `Propagation.MANDATORY`).
  1 row: first delivery, do the work. 0 rows: duplicate, log and return.
- Not read-then-insert: `SELECT` then `INSERT` is a check-then-act race (two deliveries in parallel both see
  "not processed") and costs an extra round trip.
- Not a plain insert that fails on the PK: in PostgreSQL a failed statement aborts the whole transaction, so the
  duplicate would surface as an exception instead of a normal result.
- Malformed records (tombstone, no `transferId`, no `amount`) are skipped before the insert, as before.
- The fraud consumer marks every valid event, not only suspicious ones, so a redelivery is never evaluated again.

## Consequences
- If the work after the insert throws, the transaction rolls back with the marker, and the redelivery is
  processed again.
- The marker and the work are atomic only for work in the same database. Today the work is a log line; a real
  SMS gateway or another external call would still need its own idempotency key.
- `transferId` restarts at 1 after every DB reset, and `processed_messages` is reset with it. A group that
  replays old records after a reset (new group, reset offsets) marks old ids, and a later transfer that reuses an
  id is skipped as a duplicate. A unique `eventId` (UUID), e.g. from the planned outbox, removes that gap.
- The table grows by one row per event and consumer group; nothing deletes old rows yet.
