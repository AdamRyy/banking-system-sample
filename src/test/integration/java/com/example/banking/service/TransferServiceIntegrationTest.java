package com.example.banking.service;

import static com.example.banking.TestAccounts.SOURCE_ACCOUNT_NUMBER;
import static com.example.banking.TestAccounts.TARGET_ACCOUNT_NUMBER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.reset;

import com.example.banking.KafkaTestSupport;
import com.example.banking.SharedContextTestBase;
import com.example.banking.config.KafkaTopics;
import com.example.banking.consumer.FraudDetectionConsumer;
import com.example.banking.consumer.NotificationConsumer;
import com.example.banking.dto.TransferRequest;
import com.example.banking.event.TransferCompletedEvent;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.util.StringUtils;

/**
 * TransferService with real PostgreSQL and Kafka: the DB changes and the outbox event commit or roll back together,
 * concurrent transfers lose no update, and both consumers handle what reaches the topic once. Not @Transactional:
 * the relay sees only committed outbox rows, and the concurrent transfers commit on their own threads. The rules
 * themselves are in the unit tests.
 */
@ExtendWith(OutputCaptureExtension.class)
class TransferServiceIntegrationTest extends SharedContextTestBase {

    private static final Duration TIMEOUT = Duration.ofSeconds(30);

    @Autowired
    private TransferService transferService;

    // Boot's beans, so records are written and read with the serializer settings from application.yml.
    @Autowired
    private ConsumerFactory<String, TransferCompletedEvent> consumerFactory;

    @Autowired
    private KafkaTemplate<String, TransferCompletedEvent> kafkaTemplate;

    private Consumer<String, TransferCompletedEvent> consumer;

    @BeforeEach
    void startAtEndOfTopic() {
        consumer = KafkaTestSupport.consumerAtEndOfTopic(consumerFactory, "transfer-service-test");
    }

    @AfterEach
    void close() {
        consumer.close();
    }

    private void transfer(String amount) {
        transferService.transfer(new TransferRequest(1L, 2L, new BigDecimal(amount)));
    }

    private List<Long> transferIdsOfHistory() {
        return jdbcTemplate.queryForList("SELECT DISTINCT transfer_id FROM transfer_history", Long.class);
    }

    @Test
    void shouldCommitAccountsAndHistoryAndPublishOneEventWhenTransferIsValid() {
        // when
        transfer("100.50");

        // then
        assertThat(stateOf(1L)).isEqualTo(new AccountState(new BigDecimal("49899.50"), new BigDecimal("100.50"), 1));
        assertThat(stateOf(2L)).isEqualTo(new AccountState(new BigDecimal("100100.50"), new BigDecimal("0.00"), 1));
        List<Long> transferIds = transferIdsOfHistory(); // both rows share one id
        assertThat(transferIds).hasSize(1);

        ConsumerRecord<String, TransferCompletedEvent> record =
                KafkaTestUtils.getSingleRecord(consumer, KafkaTopics.BANK_TRANSFERS_TOPIC, TIMEOUT);
        assertThat(record.key()).isEqualTo(SOURCE_ACCOUNT_NUMBER);
        TransferCompletedEvent event = record.value();
        assertThat(event.transferId()).isEqualTo(transferIds.getFirst());
        assertThat(event.sourceAccountNumber()).isEqualTo(SOURCE_ACCOUNT_NUMBER);
        assertThat(event.targetAccountNumber()).isEqualTo(TARGET_ACCOUNT_NUMBER);
        assertThat(event.amount()).isEqualTo(new BigDecimal("100.50"));
        assertThat(event.timestamp()).isNotNull();
    }

    @Test
    void shouldRollBackAndPublishNothingWhenTransferFailsAfterOutboxWrite() {
        // given
        AccountState source = stateOf(1L);
        AccountState target = stateOf(2L);
        // The last step of transfer(): the outbox row is written, then the transaction fails.
        doAnswer(invocation -> {
                    invocation.callRealMethod();
                    throw new IllegalStateException("failure after outbox write");
                })
                .when(outbox)
                .schedule(any(), anyString());

        // when
        assertThatThrownBy(() -> transfer("100.00")).isInstanceOf(IllegalStateException.class);
        AccountState sourceAfterFailure = stateOf(1L);
        AccountState targetAfterFailure = stateOf(2L);
        long outboxRowsAfterFailure = outboxRows();
        reset(outbox);
        transfer("75.00");

        // then
        assertThat(sourceAfterFailure).isEqualTo(source);
        assertThat(targetAfterFailure).isEqualTo(target);
        assertThat(outboxRowsAfterFailure).isZero();
        // Same key and per-key order: an event of the failed transfer would arrive first or as a second record.
        ConsumerRecord<String, TransferCompletedEvent> record =
                KafkaTestUtils.getSingleRecord(consumer, KafkaTopics.BANK_TRANSFERS_TOPIC, TIMEOUT);
        assertThat(record.value().amount()).isEqualTo(new BigDecimal("75.00"));
    }

    @Test
    void shouldCommitOneAndFailOtherWithOptimisticLockWhenTwoTransfersReadSameVersion() throws Exception {
        // given
        jdbcTemplate.update("UPDATE accounts SET balance = 100.00 WHERE id = 1");
        BigDecimal targetBalance = stateOf(2L).balance();
        // Starting both together isn't enough (one could commit before the other reads), so each waits after loading
        // the source: both read balance 100 and the same @Version, so the second commit fails the version check.
        CyclicBarrier bothLoadedSource = new CyclicBarrier(2);
        doAnswer(invocation -> {
                    Object source = invocation.callRealMethod();
                    bothLoadedSource.await(TIMEOUT.toSeconds(), TimeUnit.SECONDS);
                    return source;
                })
                .when(accountService)
                .getAccount(1L);

        // when
        List<Throwable> failures = runTwoTransfersOf80Concurrently();

        // then
        assertThat(failures).hasSize(1).first().isInstanceOf(OptimisticLockingFailureException.class);
        assertThat(stateOf(1L).balance()).isEqualTo(new BigDecimal("20.00"));
        assertThat(stateOf(1L).historyRows()).isEqualTo(1);
        assertThat(stateOf(2L).balance()).isEqualTo(targetBalance.add(new BigDecimal("80.00")));
    }

    @Test
    void shouldHandleEventOnceInEachConsumerWhenSameEventIsDeliveredTwice(CapturedOutput output) throws Exception {
        // given
        long transferId = ThreadLocalRandom.current().nextLong(1_000_000_000L, Long.MAX_VALUE);
        TransferCompletedEvent event = new TransferCompletedEvent(
                transferId,
                SOURCE_ACCOUNT_NUMBER,
                TARGET_ACCOUNT_NUMBER,
                new BigDecimal("15000.00"),
                Instant.parse("2026-11-12T10:15:30Z"));

        // when
        KafkaTestSupport.send(kafkaTemplate, event);
        RecordMetadata second = KafkaTestSupport.send(kafkaTemplate, event); // same key, same partition, after it
        KafkaTestSupport.awaitProcessed(kafkaAdmin, NotificationConsumer.GROUP_ID, second);
        KafkaTestSupport.awaitProcessed(kafkaAdmin, FraudDetectionConsumer.GROUP_ID, second);

        // then
        String logs = output.getOut();
        // Ending at the line break, so transfer 1 doesn't match transfer 13.
        assertThat(StringUtils.countOccurrencesOf(logs, "Transfer " + transferId + " completed.\n"))
                .isEqualTo(1);
        assertThat(StringUtils.countOccurrencesOf(logs, "Transfer ID: " + transferId + "\n"))
                .isEqualTo(1);
        assertThat(StringUtils.countOccurrencesOf(
                        logs, "Skipping duplicate TransferCompletedEvent for transfer " + transferId))
                .isEqualTo(2); // one per consumer
        assertThat(jdbcTemplate.queryForList(
                        "SELECT subscriber_id FROM processed_messages WHERE msg_id = ?", String.class, transferId))
                .containsExactlyInAnyOrder(NotificationConsumer.GROUP_ID, FraudDetectionConsumer.GROUP_ID);
    }

    /** Returns the failures; a transfer that commits adds nothing. */
    private List<Throwable> runTwoTransfersOf80Concurrently() throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                futures.add(executor.submit(() -> {
                    start.await();
                    return transferService.transfer(new TransferRequest(1L, 2L, new BigDecimal("80.00")));
                }));
            }
            start.countDown();
            List<Throwable> failures = new ArrayList<>();
            for (Future<?> future : futures) {
                try {
                    future.get(TIMEOUT.toSeconds(), TimeUnit.SECONDS);
                } catch (ExecutionException e) {
                    failures.add(e.getCause());
                }
            }
            return failures;
        } finally {
            executor.shutdownNow();
        }
    }
}
