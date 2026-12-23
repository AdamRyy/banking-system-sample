package com.example.banking.consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.example.banking.event.TransferCompletedEvent;
import com.example.banking.repository.ProcessedMessageRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith({MockitoExtension.class, OutputCaptureExtension.class})
class NotificationConsumerTest {

    private static final Instant NOW = Instant.parse("2026-11-20T10:00:05Z");

    @Mock
    private ProcessedMessageRepository processedMessageRepository;

    private NotificationConsumer consumer;

    @BeforeEach
    void setUp() {
        consumer = new NotificationConsumer(processedMessageRepository, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static TransferCompletedEvent event() {
        return new TransferCompletedEvent(
                101L,
                "12345678901234567890123456",
                "65432109876543210987654321",
                new BigDecimal("1500.00"),
                Instant.parse("2026-11-20T10:00:00Z"));
    }

    @Test
    void shouldLogNotificationWhenTransferEventArrives(CapturedOutput output) {
        // given
        when(processedMessageRepository.insertIfAbsent(NotificationConsumer.GROUP_ID, 101L, NOW))
                .thenReturn(1);

        // when
        consumer.on(event());

        // then
        verify(processedMessageRepository).insertIfAbsent(NotificationConsumer.GROUP_ID, 101L, NOW);
        assertThat(output.getOut())
                .contains("[NOTIFICATION]", "Transfer 101 completed.", "SMS sent to customer.", "Amount: 1500.00 PLN");
    }

    @Test
    void shouldSkipRecordWhenEventIsDuplicate(CapturedOutput output) {
        // given
        when(processedMessageRepository.insertIfAbsent(NotificationConsumer.GROUP_ID, 101L, NOW))
                .thenReturn(0);

        // when
        consumer.on(event());

        // then
        assertThat(output.getOut())
                .contains("Skipping duplicate TransferCompletedEvent for transfer 101")
                .doesNotContain("[NOTIFICATION]");
    }

    @Test
    void shouldSkipRecordWhenRecordIsTombstone(CapturedOutput output) {
        // when
        consumer.on(null);

        // then
        verifyNoInteractions(processedMessageRepository);
        assertThat(output.getOut())
                .contains("Skipping malformed TransferCompletedEvent")
                .doesNotContain("[NOTIFICATION]");
    }

    @Test
    void shouldSkipRecordWhenEventHasNoAmount(CapturedOutput output) {
        // when
        consumer.on(new TransferCompletedEvent(101L, null, null, null, null)); // what "{}" deserializes to

        // then
        verifyNoInteractions(processedMessageRepository);
        assertThat(output.getOut())
                .contains("Skipping malformed TransferCompletedEvent")
                .doesNotContain("[NOTIFICATION]");
    }

    @Test
    void shouldSkipRecordWhenEventHasNoTransferId(CapturedOutput output) {
        // when
        consumer.on(new TransferCompletedEvent(
                null, null, null, new BigDecimal("1500.00"), null)); // nothing to deduplicate on

        // then
        verifyNoInteractions(processedMessageRepository);
        assertThat(output.getOut())
                .contains("Skipping malformed TransferCompletedEvent")
                .doesNotContain("[NOTIFICATION]");
    }
}
