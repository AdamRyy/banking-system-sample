package com.example.banking.event;

import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

@ExtendWith(MockitoExtension.class)
class TransferEventPublisherTest {

    @Mock
    private KafkaTemplate<String, TransferCompletedEvent> kafkaTemplate;

    @InjectMocks
    private TransferEventPublisher publisher;

    @Test
    void on_transferCompleted_sendsToBankTransfersKeyedBySourceAccountNumber() {
        // given
        TransferCompletedEvent event = new TransferCompletedEvent(
                7L,
                "12345678901234567890123456",
                "65432109876543210987654321",
                new BigDecimal("100.50"),
                Instant.parse("2026-11-12T10:15:30Z"));
        CompletableFuture<SendResult<String, TransferCompletedEvent>> sent = CompletableFuture.completedFuture(null);
        when(kafkaTemplate.send("bank-transfers", "12345678901234567890123456", event))
                .thenReturn(sent);

        // when
        publisher.on(event);

        // then
        verify(kafkaTemplate).send("bank-transfers", "12345678901234567890123456", event);
    }

    @Test
    void on_sendFailsAsynchronously_doesNotThrow() {
        // given
        TransferCompletedEvent event = new TransferCompletedEvent(
                7L,
                "12345678901234567890123456",
                "65432109876543210987654321",
                new BigDecimal("100.50"),
                Instant.parse("2026-11-12T10:15:30Z"));
        when(kafkaTemplate.send("bank-transfers", event.sourceAccountNumber(), event))
                .thenReturn(CompletableFuture.failedFuture(new RuntimeException("broker down")));

        // when & then
        publisher.on(event); // only logs: the transfer is already committed
    }

    /** The path a stopped broker takes: send() itself throws after max.block.ms. */
    @Test
    void on_sendThrowsSynchronously_doesNotThrow() {
        // given
        TransferCompletedEvent event = new TransferCompletedEvent(
                7L,
                "12345678901234567890123456",
                "65432109876543210987654321",
                new BigDecimal("100.50"),
                Instant.parse("2026-11-12T10:15:30Z"));
        when(kafkaTemplate.send("bank-transfers", event.sourceAccountNumber(), event))
                .thenThrow(new KafkaException("Topic bank-transfers not present in metadata"));

        // when & then
        assertThatNoException().isThrownBy(() -> publisher.on(event));
    }
}
