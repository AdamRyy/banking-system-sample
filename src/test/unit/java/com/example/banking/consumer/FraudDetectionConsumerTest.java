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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith({MockitoExtension.class, OutputCaptureExtension.class})
class FraudDetectionConsumerTest {

    private static final Instant NOW = Instant.parse("2026-11-20T10:00:05Z");

    @Mock
    private ProcessedMessageRepository processedMessageRepository;

    private FraudDetectionConsumer consumer;

    @BeforeEach
    void setUp() {
        consumer = new FraudDetectionConsumer(processedMessageRepository, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static TransferCompletedEvent event(String amount) {
        return new TransferCompletedEvent(
                101L,
                "12345678901234567890123456",
                "65432109876543210987654321",
                new BigDecimal(amount),
                Instant.parse("2026-11-20T10:00:00Z"));
    }

    private void givenFirstDelivery() {
        when(processedMessageRepository.insertIfAbsent(FraudDetectionConsumer.GROUP_ID, 101L, NOW))
                .thenReturn(1);
    }

    @Test
    void shouldLogFraudAlertWhenAmountIsAboveThreshold(CapturedOutput output) {
        // given
        givenFirstDelivery();

        // when
        consumer.on(event("15000.00"));

        // then
        verify(processedMessageRepository).insertIfAbsent(FraudDetectionConsumer.GROUP_ID, 101L, NOW);
        assertThat(output.getOut())
                .contains("[FRAUD ALERT]", "Suspicious transfer detected!", "Transfer ID: 101", "Amount: 15000.00 PLN");
    }

    @ParameterizedTest
    @ValueSource(strings = {"10000.00", "9999.99"})
    void shouldLogNoAlertWhenAmountIsUpToThreshold(String amount, CapturedOutput output) {
        // given
        givenFirstDelivery();

        // when
        consumer.on(event(amount));

        // then
        verify(processedMessageRepository).insertIfAbsent(FraudDetectionConsumer.GROUP_ID, 101L, NOW);
        assertThat(output.getOut()).doesNotContain("[FRAUD ALERT]");
    }

    @Test
    void shouldSkipRecordWhenEventIsDuplicate(CapturedOutput output) {
        // given
        when(processedMessageRepository.insertIfAbsent(FraudDetectionConsumer.GROUP_ID, 101L, NOW))
                .thenReturn(0);

        // when
        consumer.on(event("15000.00"));

        // then
        assertThat(output.getOut())
                .contains("Skipping duplicate TransferCompletedEvent for transfer 101")
                .doesNotContain("[FRAUD ALERT]");
    }

    @Test
    void shouldSkipRecordWhenRecordIsTombstone(CapturedOutput output) {
        // when
        consumer.on(null);

        // then
        verifyNoInteractions(processedMessageRepository);
        assertThat(output.getOut()).contains("Skipping malformed TransferCompletedEvent");
    }

    @Test
    void shouldSkipRecordWhenEventHasNoAmount(CapturedOutput output) {
        // when
        consumer.on(new TransferCompletedEvent(101L, null, null, null, null)); // what "{}" deserializes to

        // then
        verifyNoInteractions(processedMessageRepository);
        assertThat(output.getOut())
                .contains("Skipping malformed TransferCompletedEvent")
                .doesNotContain("[FRAUD ALERT]");
    }

    @Test
    void shouldSkipRecordWhenEventHasNoTransferId(CapturedOutput output) {
        // when
        consumer.on(new TransferCompletedEvent(
                null, null, null, new BigDecimal("15000.00"), null)); // nothing to deduplicate on

        // then
        verifyNoInteractions(processedMessageRepository);
        assertThat(output.getOut())
                .contains("Skipping malformed TransferCompletedEvent")
                .doesNotContain("[FRAUD ALERT]");
    }
}
