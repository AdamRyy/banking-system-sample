package com.example.banking.event;

import com.example.banking.config.KafkaTopics;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Sends {@link TransferCompletedEvent} to Kafka only after the transfer commits, so a rollback sends nothing.
 * An event published outside a transaction is dropped silently: {@code TransferService.transfer} must stay
 * {@code @Transactional}. Commit and send aren't atomic (see ADR 0009).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TransferEventPublisher {

    private final KafkaTemplate<String, TransferCompletedEvent> kafkaTemplate;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void on(TransferCompletedEvent event) {
        try {
            kafkaTemplate
                    .send(KafkaTopics.BANK_TRANSFERS_TOPIC, event.sourceAccountNumber(), event)
                    .whenComplete((_, ex) -> {
                        if (ex != null) {
                            logLost(event, ex);
                        }
                    });
        } catch (RuntimeException ex) {
            // send() throws synchronously on a metadata timeout (broker down) or a serialization error.
            // The transfer is already committed, so this must not reach the client.
            logLost(event, ex);
        }
    }

    private static void logLost(TransferCompletedEvent event, Throwable ex) {
        log.error("Lost TransferCompletedEvent for transfer {}: {}", event.transferId(), event, ex);
    }
}
