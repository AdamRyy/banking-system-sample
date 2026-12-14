package com.example.banking;

import com.example.banking.config.KafkaTopics;
import com.example.banking.event.TransferCompletedEvent;
import java.util.List;
import java.util.UUID;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.common.TopicPartition;
import org.springframework.kafka.core.ConsumerFactory;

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
}
