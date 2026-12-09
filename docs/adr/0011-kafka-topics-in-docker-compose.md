# 0011. Kafka topics created by Docker Compose

Status: Accepted
Date: 2026-12-09

## Context
The app created `bank-transfers` at startup through a `NewTopic` bean. Partitions and replication factor are
infrastructure settings, so they belong next to the broker, not in application code.

## Decision
- The one-shot service `kafka-init` in `docker-compose.yml` creates the topics (`kafka-topics.sh --create
  --if-not-exists`) once the broker is healthy. `kafka-ui` waits for it, so `docker compose up -d` returns only
  when the topics exist.
- The broker doesn't auto-create topics (`KAFKA_AUTO_CREATE_TOPICS_ENABLE: "false"`).
- The app knows only the topic names (`KafkaTopics`). `spring.kafka.listener.missing-topics-fatal=true` fails
  startup when a listener's topic is missing or the broker is unreachable. It replaces
  `spring.kafka.admin.fail-fast`, which does nothing without `NewTopic` beans.
- Integration tests don't use Compose, so `KafkaTestcontainersConfiguration` declares the topic as a `NewTopic` bean.

## Consequences
- A new topic, or a changed partition count, must be set in both `docker-compose.yml` and
  `KafkaTestcontainersConfiguration`. No test checks the Compose values.
- The startup check covers only topics that have a `@KafkaListener`, not topics the app only writes to.
- `--if-not-exists` never changes an existing topic. To apply a new partition count locally, run
  `docker compose down` and `up -d`; this deletes the messages, because Kafka has no named volume.
- Any other environment must create the topics itself before the app starts.
