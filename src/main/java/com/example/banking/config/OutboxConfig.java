package com.example.banking.config;

import com.example.banking.event.TransferCompletedEvent;
import io.namastack.outbox.kafka.KafkaOutboxRouting;
import io.namastack.outbox.routing.OutboxRoute;
import io.namastack.outbox.routing.selector.OutboxPayloadSelector;
import java.util.function.Consumer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Tells the library's Kafka relay where each outbox payload goes. The Kafka key is the outbox record key
 * ({@code sourceAccountNumber}, set in {@code TransferService}), the value is serialized by Boot's KafkaTemplate.
 */
@Configuration(proxyBeanMethods = false)
public class OutboxConfig {

    @Bean
    KafkaOutboxRouting kafkaOutboxRouting() {
        // Typed variable: a bare lambda is ambiguous between the builder's Kotlin and Java overloads.
        Consumer<OutboxRoute.Builder> toBankTransfers = route -> route.target(KafkaTopics.BANK_TRANSFERS_TOPIC);
        return KafkaOutboxRouting.builder()
                .route(OutboxPayloadSelector.type(TransferCompletedEvent.class), toBankTransfers)
                .build();
    }
}
