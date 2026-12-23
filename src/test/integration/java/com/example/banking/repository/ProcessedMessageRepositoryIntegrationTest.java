package com.example.banking.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.banking.SharedContextTestBase;
import com.example.banking.model.ProcessedMessage;
import com.example.banking.model.ProcessedMessageId;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

/**
 * Test-only subscriber ids, and counts scoped to them: the live consumers of the shared context may insert rows of
 * their own at any time.
 */
@Transactional
class ProcessedMessageRepositoryIntegrationTest extends SharedContextTestBase {

    private static final String SUBSCRIBER = "test-subscriber";
    private static final String OTHER_SUBSCRIBER = "other-test-subscriber";
    private static final Instant FIRST_TIME = Instant.parse("2026-11-20T10:00:00Z");
    private static final Instant SECOND_TIME = Instant.parse("2026-11-20T10:05:00Z");

    @Autowired
    private ProcessedMessageRepository processedMessageRepository;

    private long rowsOf(String... subscribers) {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM processed_messages WHERE subscriber_id = ANY (?)", Long.class, (Object)
                        subscribers);
    }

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
        assertThat(rowsOf(SUBSCRIBER)).isEqualTo(1);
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
        int inserted = processedMessageRepository.insertIfAbsent(OTHER_SUBSCRIBER, 101L, SECOND_TIME);

        // then
        assertThat(inserted).isEqualTo(1);
        assertThat(rowsOf(SUBSCRIBER, OTHER_SUBSCRIBER)).isEqualTo(2);
    }
}
