package com.example.banking.consumer;

import com.example.banking.config.KafkaTopics;
import com.example.banking.event.TransferCompletedEvent;
import com.example.banking.repository.ProcessedMessageRepository;
import java.time.Clock;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Component
@RequiredArgsConstructor
public class NotificationConsumer {

    public static final String GROUP_ID = "notification-service-group";

    private final ProcessedMessageRepository processedMessageRepository;
    private final Clock clock;

    // required = false: a tombstone (null value) reaches the guard instead of failing argument resolution.
    @KafkaListener(id = "notification", topics = KafkaTopics.BANK_TRANSFERS_TOPIC, groupId = GROUP_ID)
    @Transactional
    public void on(@Payload(required = false) TransferCompletedEvent event) {
        // Retrying can't fix a malformed record, so skip it instead of throwing into the error handler.
        if (event == null || event.transferId() == null || event.amount() == null) {
            log.error("Skipping malformed TransferCompletedEvent: {}", event);
            return;
        }
        if (processedMessageRepository.insertIfAbsent(GROUP_ID, event.transferId(), Instant.now(clock)) == 0) {
            log.info("Skipping duplicate TransferCompletedEvent for transfer {}", event.transferId());
            return;
        }
        log.info("""
                [NOTIFICATION]
                Transfer {} completed.
                SMS sent to customer.
                Amount: {} PLN""", event.transferId(), event.amount().toPlainString());
    }
}
