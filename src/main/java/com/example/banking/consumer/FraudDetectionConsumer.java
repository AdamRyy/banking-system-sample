package com.example.banking.consumer;

import com.example.banking.config.KafkaTopics;
import com.example.banking.event.TransferCompletedEvent;
import com.example.banking.repository.ProcessedMessageRepository;
import java.math.BigDecimal;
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
public class FraudDetectionConsumer {

    public static final String GROUP_ID = "fraud-detection-group";

    static final BigDecimal THRESHOLD = new BigDecimal("10000.00");

    private final ProcessedMessageRepository processedMessageRepository;
    private final Clock clock;

    // required = false: a tombstone (null value) reaches the guard instead of failing argument resolution.
    @KafkaListener(topics = KafkaTopics.BANK_TRANSFERS_TOPIC, groupId = GROUP_ID)
    @Transactional
    public void on(@Payload(required = false) TransferCompletedEvent event) {
        // Retrying can't fix a malformed record, so skip it instead of throwing into the error handler.
        if (event == null || event.transferId() == null || event.amount() == null) {
            log.error("Skipping malformed TransferCompletedEvent: {}", event);
            return;
        }
        // Marks every event, not only suspicious ones, so a redelivery is never evaluated again.
        if (processedMessageRepository.insertIfAbsent(GROUP_ID, event.transferId(), Instant.now(clock)) == 0) {
            log.info("Skipping duplicate TransferCompletedEvent for transfer {}", event.transferId());
            return;
        }
        if (event.amount().compareTo(THRESHOLD) > 0) {
            log.warn("""
                    [FRAUD ALERT]
                    Suspicious transfer detected!
                    Transfer ID: {}
                    Amount: {} PLN""", event.transferId(), event.amount().toPlainString());
        }
    }
}
