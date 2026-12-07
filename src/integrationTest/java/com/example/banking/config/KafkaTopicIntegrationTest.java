package com.example.banking.config;

import com.example.banking.JwtTestSupport;
import com.example.banking.KafkaTestcontainersConfiguration;
import com.example.banking.TestcontainersConfiguration;
import org.apache.kafka.clients.admin.TopicDescription;
import org.apache.kafka.common.TopicPartitionInfo;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.core.KafkaAdmin;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {JwtTestSupport.HMAC_SECRET_PROPERTY, "app.security.jwt.algorithm=HS256"})
@Import({TestcontainersConfiguration.class, KafkaTestcontainersConfiguration.class})
class KafkaTopicIntegrationTest {

    @Autowired
    private KafkaAdmin kafkaAdmin;

    @Test
    void bankTransfersTopic_applicationStarted_hasThreePartitionsAndOneReplica() {
        // when
        TopicDescription topic = kafkaAdmin.describeTopics(KafkaConfig.BANK_TRANSFERS_TOPIC)
                .get(KafkaConfig.BANK_TRANSFERS_TOPIC);

        // then
        assertThat(topic.partitions()).hasSize(3);
        for (TopicPartitionInfo partition : topic.partitions()) {
            assertThat(partition.replicas()).hasSize(1);
        }
    }
}
