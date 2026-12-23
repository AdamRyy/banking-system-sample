package com.example.banking.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.banking.TestcontainersConfiguration;
import com.example.banking.model.ProcessedMessage;
import com.example.banking.model.ProcessedMessageId;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;

@DataJpaTest
@Import(TestcontainersConfiguration.class)
class ProcessedMessageRepositoryIntegrationTest {

    private static final String SUBSCRIBER = "notification-service-group";
    private static final Instant FIRST_TIME = Instant.parse("2026-11-20T10:00:00Z");
    private static final Instant SECOND_TIME = Instant.parse("2026-11-20T10:05:00Z");

    @Autowired
    private ProcessedMessageRepository processedMessageRepository;

    @Test
    void shouldReturnOneWhenMessageIsNew() {
        // when
        int inserted = processedMessageRepository.insertIfAbsent(SUBSCRIBER, 101L, FIRST_TIME);

        // then
        assertThat(inserted).isEqualTo(1);
        ProcessedMessage stored = processedMessageRepository
                .findById(new ProcessedMessageId(SUBSCRIBER, 101L))
                .orElseThrow();
        assertThat(stored.getProcessedAt()).isEqualTo(FIRST_TIME);
    }

    @Test
    void shouldReturnZeroWhenSubscriberAndMessageAreAlreadyProcessed() {
        // given
        assertThat(processedMessageRepository.insertIfAbsent(SUBSCRIBER, 101L, FIRST_TIME))
                .isEqualTo(1);

        // when
        int inserted = processedMessageRepository.insertIfAbsent(SUBSCRIBER, 101L, SECOND_TIME);

        // then
        assertThat(inserted).isZero();
        assertThat(processedMessageRepository.count()).isEqualTo(1);
        ProcessedMessage stored = processedMessageRepository
                .findById(new ProcessedMessageId(SUBSCRIBER, 101L))
                .orElseThrow();
        assertThat(stored.getProcessedAt()).isEqualTo(FIRST_TIME); // the duplicate didn't overwrite it
    }

    @Test
    void shouldReturnOneWhenOtherSubscriberProcessesSameMessage() {
        // given
        assertThat(processedMessageRepository.insertIfAbsent(SUBSCRIBER, 101L, FIRST_TIME))
                .isEqualTo(1);

        // when
        int inserted = processedMessageRepository.insertIfAbsent("fraud-detection-group", 101L, SECOND_TIME);

        // then
        assertThat(inserted).isEqualTo(1);
        assertThat(processedMessageRepository.count()).isEqualTo(2);
    }
}
