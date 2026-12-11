package com.example.banking;

import com.example.banking.config.KafkaTopics;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.config.TopicBuilder;
import org.testcontainers.kafka.KafkaContainer;

/**
 * Throwaway Kafka broker, same image as docker-compose.yml. Separate from {@link TestcontainersConfiguration}
 * so the {@code @DataJpaTest} classes don't start a broker. Every {@code @SpringBootTest} needs it, because
 * {@code spring.kafka.listener.missing-topics-fatal=true} fails the context without one.
 */
@TestConfiguration(proxyBeanMethods = false)
public class KafkaTestcontainersConfiguration {

    @Bean
    @ServiceConnection
    KafkaContainer kafka() {
        return new KafkaContainer("apache/kafka:4.1.0");
    }

    /** Stands in for kafka-init in docker-compose.yml, which Testcontainers doesn't run. Keep the two in sync. */
    @Bean
    NewTopic bankTransfersTopic() {
        return TopicBuilder.name(KafkaTopics.BANK_TRANSFERS_TOPIC)
                .partitions(3)
                .replicas(1)
                .build();
    }
}
