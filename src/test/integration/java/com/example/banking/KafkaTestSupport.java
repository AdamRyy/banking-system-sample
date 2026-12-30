package com.example.banking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.example.banking.config.KafkaTopics;
import com.example.banking.event.TransferCompletedEvent;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.ListOffsetsResult.ListOffsetsResultInfo;
import org.apache.kafka.clients.admin.OffsetSpec;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.TopicPartition;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.core.KafkaTemplate;

public final class KafkaTestSupport {

    private KafkaTestSupport() {}

    /**
     * A consumer on every partition of bank-transfers, positioned at the current end, so it sees only records sent
     * afterwards. assign() instead of subscribe(): there is no group join to wait for. Close it after the test.
     */
    public static Consumer<String, TransferCompletedEvent> consumerAtEndOfTopic(
            ConsumerFactory<String, TransferCompletedEvent> consumerFactory, String groupPrefix) {
        Consumer<String, TransferCompletedEvent> consumer =
                consumerFactory.createConsumer(groupPrefix + "-" + UUID.randomUUID(), null);
        List<TopicPartition> partitions = consumer.partitionsFor(KafkaTopics.BANK_TRANSFERS_TOPIC).stream()
                .map(info -> new TopicPartition(info.topic(), info.partition()))
                .toList();
        consumer.assign(partitions);
        consumer.seekToEnd(partitions);
        partitions.forEach(consumer::position); // resolve the lazy seek now, before the test sends anything
        return consumer;
    }

    /** Puts the event on bank-transfers directly, keyed like the outbox relay does, and waits for the ack. */
    public static RecordMetadata send(
            KafkaTemplate<String, TransferCompletedEvent> kafkaTemplate, TransferCompletedEvent event)
            throws Exception {
        return kafkaTemplate
                .send(KafkaTopics.BANK_TRANSFERS_TOPIC, event.sourceAccountNumber(), event)
                .get(10, TimeUnit.SECONDS)
                .getRecordMetadata();
    }

    /**
     * Waits until every group has committed up to the end of every partition of bank-transfers, so no listener is
     * still handling an earlier record. A partition without records needs no commit.
     */
    public static void awaitCaughtUp(KafkaAdmin kafkaAdmin, Duration timeout, String... groupIds) {
        try (Admin admin = Admin.create(kafkaAdmin.getConfigurationProperties())) {
            await().atMost(timeout).untilAsserted(() -> {
                Map<TopicPartition, OffsetSpec> latest = admin
                        .describeTopics(List.of(KafkaTopics.BANK_TRANSFERS_TOPIC))
                        .allTopicNames()
                        .get()
                        .get(KafkaTopics.BANK_TRANSFERS_TOPIC)
                        .partitions()
                        .stream()
                        .collect(Collectors.toMap(
                                info -> new TopicPartition(KafkaTopics.BANK_TRANSFERS_TOPIC, info.partition()),
                                _ -> OffsetSpec.latest()));
                Map<TopicPartition, ListOffsetsResultInfo> ends =
                        admin.listOffsets(latest).all().get();
                for (String groupId : groupIds) {
                    Map<TopicPartition, OffsetAndMetadata> committed = admin.listConsumerGroupOffsets(groupId)
                            .partitionsToOffsetAndMetadata()
                            .get();
                    ends.forEach((partition, end) -> {
                        OffsetAndMetadata offset = committed.get(partition);
                        assertThat(offset == null ? 0 : offset.offset())
                                .as("%s lags on %s", groupId, partition)
                                .isEqualTo(end.offset());
                    });
                }
            });
        }
    }

    /**
     * Waits until the group has committed past the record. The container commits only after the listener returned,
     * so afterwards a missing log line means the listener chose not to log, not that it hasn't run yet.
     */
    public static void awaitProcessed(KafkaAdmin kafkaAdmin, String groupId, RecordMetadata record) {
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
