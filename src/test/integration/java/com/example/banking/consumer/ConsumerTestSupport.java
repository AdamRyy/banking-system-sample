package com.example.banking.consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.example.banking.TestAccounts;
import com.example.banking.config.KafkaTopics;
import com.example.banking.event.TransferCompletedEvent;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.TopicPartition;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.core.KafkaTemplate;

/** Shared by the consumer integration tests: they put events on the topic directly, without a transfer. */
final class ConsumerTestSupport {

    private ConsumerTestSupport() {}

    /** The consumer tests share one context and its processed_messages table, so every event gets a new id. */
    static TransferCompletedEvent newEvent(String amount) {
        long transferId = ThreadLocalRandom.current().nextLong(1_000_000_000L, Long.MAX_VALUE);
        return new TransferCompletedEvent(
                transferId,
                TestAccounts.SOURCE_ACCOUNT_NUMBER,
                TestAccounts.TARGET_ACCOUNT_NUMBER,
                new BigDecimal(amount),
                Instant.parse("2026-11-12T10:15:30Z"));
    }

    static RecordMetadata send(
            KafkaTemplate<String, TransferCompletedEvent> kafkaTemplate, TransferCompletedEvent event)
            throws Exception {
        return kafkaTemplate
                .send(KafkaTopics.BANK_TRANSFERS_TOPIC, event.sourceAccountNumber(), event)
                .get(10, TimeUnit.SECONDS)
                .getRecordMetadata();
    }

    /**
     * Waits until the group has committed past the record. The container commits only after the listener returned,
     * so afterwards a missing log line means the listener chose not to log, not that it hasn't run yet.
     */
    static void awaitProcessed(KafkaAdmin kafkaAdmin, String groupId, RecordMetadata record) {
        TopicPartition partition = new TopicPartition(record.topic(), record.partition());
        try (Admin admin = Admin.create(kafkaAdmin.getConfigurationProperties())) {
            await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> {
                OffsetAndMetadata committed = admin.listConsumerGroupOffsets(groupId)
                        .partitionsToOffsetAndMetadata()
                        .get()
                        .get(partition);
                assertThat(committed)
                        .as("%s has committed nothing on %s", groupId, partition)
                        .isNotNull();
                assertThat(committed.offset()).isGreaterThan(record.offset());
            });
        }
    }
}
