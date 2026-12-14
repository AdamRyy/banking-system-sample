package com.example.banking.event;

import static com.example.banking.TestAccounts.SOURCE_ACCOUNT_NUMBER;
import static com.example.banking.TestAccounts.TARGET_ACCOUNT_NUMBER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.reset;

import com.example.banking.BankingSpringBootTest;
import com.example.banking.KafkaTestSupport;
import com.example.banking.config.KafkaTopics;
import com.example.banking.dto.TransferRequest;
import com.example.banking.exception.TransferRejectedException;
import com.example.banking.model.TransferHistory;
import com.example.banking.repository.TransferHistoryRepository;
import com.example.banking.service.TransferService;
import io.namastack.outbox.Outbox;
import java.math.BigDecimal;
import java.time.Duration;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/**
 * Outbox to topic only: what the relay puts on bank-transfers. What the consumers do with it is in the
 * consumer integration tests, the rollback of balances in TransferServiceIntegrationTest. Not @Transactional on
 * purpose: a test transaction rolls back, so the outbox row would never become visible to the relay. The transfers
 * really commit, so @DirtiesContext throws this context (and its Postgres) away afterwards. Outbox is a spy, so a
 * test can fail the transfer after the outbox row was written.
 */
@BankingSpringBootTest
@DirtiesContext
class TransferEventIntegrationTest {

    private static final Duration RELAY_TIMEOUT = Duration.ofSeconds(30);

    @Autowired
    private TransferService transferService;

    @Autowired
    private TransferHistoryRepository transferHistoryRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoSpyBean
    private Outbox outbox;

    // Boot's factory, so the records are read with the deserializer settings from application.yml.
    @Autowired
    private ConsumerFactory<String, TransferCompletedEvent> consumerFactory;

    private Consumer<String, TransferCompletedEvent> consumer;

    @BeforeEach
    void startAtEndOfTopicWithEmptyOutbox() {
        consumer = KafkaTestSupport.consumerAtEndOfTopic(consumerFactory, "test");
        // The relay deletes a row only after Kafka acked it, which can be after an earlier test already read the
        // record. Wait, so every test starts with no outbox row left over.
        await().atMost(RELAY_TIMEOUT).until(() -> outboxRows() == 0);
    }

    @AfterEach
    void close() {
        consumer.close();
    }

    private void transfer(String amount) {
        transferService.transfer(new TransferRequest(1L, 2L, new BigDecimal(amount)));
    }

    private long outboxRows() {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM outbox_record", Long.class);
    }

    /** There's no transfer entity: the event's transferId is the newest OUTGOING row's id. */
    private long newestOutgoingId() {
        TransferHistory row = transferHistoryRepository
                .findByAccountId(1L, PageRequest.of(0, 1, Sort.by(Sort.Direction.DESC, "id")))
                .getContent()
                .getFirst();
        return row.getId();
    }

    @Test
    void transfer_committed_publishesOneEventKeyedBySourceAccount() {
        // when
        transfer("250.00");

        // then
        ConsumerRecord<String, TransferCompletedEvent> record =
                KafkaTestUtils.getSingleRecord(consumer, KafkaTopics.BANK_TRANSFERS_TOPIC, RELAY_TIMEOUT);
        assertThat(record.key()).isEqualTo(SOURCE_ACCOUNT_NUMBER);
        TransferCompletedEvent event = record.value();
        assertThat(event.transferId()).isEqualTo(newestOutgoingId());
        assertThat(event.sourceAccountNumber()).isEqualTo(SOURCE_ACCOUNT_NUMBER);
        assertThat(event.targetAccountNumber()).isEqualTo(TARGET_ACCOUNT_NUMBER);
        assertThat(event.amount()).isEqualByComparingTo("250.00");
        assertThat(event.timestamp()).isNotNull();
    }

    @Test
    void transfer_rejectedThenCommitted_publishesOnlyTheCommittedOne() {
        // given
        assertThatThrownBy(() -> transfer("999999.00")).isInstanceOf(TransferRejectedException.class);

        // when
        transfer("75.00");

        // then
        // Same key, and the relay keeps per-key order: an event from the rejected transfer would arrive first.
        ConsumerRecord<String, TransferCompletedEvent> record =
                KafkaTestUtils.getSingleRecord(consumer, KafkaTopics.BANK_TRANSFERS_TOPIC, RELAY_TIMEOUT);
        assertThat(record.value().amount()).isEqualByComparingTo("75.00");
        assertThat(record.value().transferId()).isEqualTo(newestOutgoingId());
    }

    @Test
    void transfer_failureAfterOutboxWrite_publishesNothing() {
        // given
        // The last step of transfer(): the outbox row is written, then the transaction fails.
        doAnswer(invocation -> {
                    invocation.callRealMethod();
                    throw new IllegalStateException("failure after outbox write");
                })
                .when(outbox)
                .schedule(any(), anyString());

        // when
        assertThatThrownBy(() -> transfer("100.00")).isInstanceOf(IllegalStateException.class);
        long outboxRowsAfterFailure = outboxRows();
        reset(outbox);
        transfer("75.00");

        // then
        assertThat(outboxRowsAfterFailure).isZero();
        // Same key and per-key order: an event from the failed transfer would arrive first or as a second record.
        ConsumerRecord<String, TransferCompletedEvent> record =
                KafkaTestUtils.getSingleRecord(consumer, KafkaTopics.BANK_TRANSFERS_TOPIC, RELAY_TIMEOUT);
        assertThat(record.value().amount()).isEqualByComparingTo("75.00");
        assertThat(record.value().transferId()).isEqualTo(newestOutgoingId());
    }
}
