package com.example.banking.consumer;

import static com.example.banking.consumer.ConsumerTestSupport.awaitProcessed;
import static com.example.banking.consumer.ConsumerTestSupport.newEvent;
import static com.example.banking.consumer.ConsumerTestSupport.send;
import static org.assertj.core.api.Assertions.assertThat;

import com.example.banking.BankingSpringBootTest;
import com.example.banking.event.TransferCompletedEvent;
import com.example.banking.model.ProcessedMessageId;
import com.example.banking.repository.ProcessedMessageRepository;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.util.StringUtils;

/**
 * The real listener on a real broker: wiring, its transaction and deduplication. The threshold and its
 * boundaries are in FraudDetectionConsumerTest; one amount above it is enough here.
 * No transfers and unique transfer ids, so no @DirtiesContext.
 */
@BankingSpringBootTest
@ExtendWith(OutputCaptureExtension.class)
class FraudDetectionConsumerIntegrationTest {

    @Autowired
    private KafkaTemplate<String, TransferCompletedEvent> kafkaTemplate;

    @Autowired
    private KafkaAdmin kafkaAdmin;

    @Autowired
    private ProcessedMessageRepository processedMessageRepository;

    /** Ends at the line break, so transfer 1 doesn't match "Transfer ID: 13". */
    private static String alertFor(TransferCompletedEvent event) {
        return "Suspicious transfer detected!\nTransfer ID: " + event.transferId() + "\n";
    }

    @Test
    void shouldLogFraudAlertAndMarkEventProcessedWhenAmountIsAboveThreshold(CapturedOutput output) throws Exception {
        // given
        TransferCompletedEvent event = newEvent("15000.00");

        // when
        RecordMetadata record = send(kafkaTemplate, event);
        awaitProcessed(kafkaAdmin, FraudDetectionConsumer.GROUP_ID, record);

        // then
        assertThat(output.getOut()).contains(alertFor(event));
        assertThat(processedMessageRepository.existsById(
                        new ProcessedMessageId(FraudDetectionConsumer.GROUP_ID, event.transferId())))
                .isTrue();
    }

    @Test
    void shouldLogFraudAlertOnceWhenSameEventIsDeliveredTwice(CapturedOutput output) throws Exception {
        // given
        TransferCompletedEvent event = newEvent("15000.00");

        // when
        send(kafkaTemplate, event);
        RecordMetadata second = send(kafkaTemplate, event); // same key, so same partition, after the first
        awaitProcessed(kafkaAdmin, FraudDetectionConsumer.GROUP_ID, second);

        // then
        assertThat(StringUtils.countOccurrencesOf(output.getOut(), alertFor(event)))
                .isEqualTo(1);
        assertThat(output.getOut())
                .contains("Skipping duplicate TransferCompletedEvent for transfer " + event.transferId());
    }
}
