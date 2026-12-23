package com.example.banking;

import static org.awaitility.Awaitility.await;

import com.example.banking.consumer.FraudDetectionConsumer;
import com.example.banking.consumer.NotificationConsumer;
import com.example.banking.model.Account;
import com.example.banking.repository.AccountRepository;
import com.example.banking.repository.TransferHistoryRepository;
import com.example.banking.service.AccountService;
import io.namastack.outbox.Outbox;
import java.math.BigDecimal;
import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Base of every integration and E2E class, so all of them share one cached context (and one pair of containers).
 * Every bean override lives here: a spy or property added in a subclass would start a new context. Spies keep the
 * real behaviour unless a test stubs them, and are reset after each test. Instead of {@code @DirtiesContext}, the data
 * is reset to the data.sql seed before each test.
 */
@BankingSpringBootTest
@AutoConfigureRestTestClient
public abstract class SharedContextTestBase {

    private static final Duration RELAY_TIMEOUT = Duration.ofSeconds(30);

    // DELETE, not TRUNCATE: TRUNCATE's exclusive lock would block the outbox relay and the consumers.
    private static final String RESET_SQL = """
            DELETE FROM transfer_history;
            DELETE FROM processed_messages;
            DELETE FROM accounts WHERE id > 2;
            UPDATE accounts
               SET balance = CASE id WHEN 1 THEN 50000.00 ELSE 100000.00 END,
                   daily_limit_transfer = 50000.00,
                   daily_limit_used = 0.00,
                   daily_limit_reset_at = TIMESTAMP WITH TIME ZONE '2026-11-11 00:00:00+00',
                   version = 0
             WHERE id IN (1, 2);
            """;

    @MockitoSpyBean
    protected Outbox outbox;

    @MockitoSpyBean
    protected AccountService accountService;

    @Autowired
    protected JdbcTemplate jdbcTemplate;

    @Autowired
    protected KafkaAdmin kafkaAdmin;

    @Autowired
    protected TransactionTemplate transactionTemplate;

    @Autowired
    protected AccountRepository accountRepository;

    @Autowired
    protected TransferHistoryRepository transferHistoryRepository;

    public record AccountState(BigDecimal balance, BigDecimal used, long historyRows) {}

    /**
     * Waits for the previous test's events first: until the relay has sent them (outbox empty) and both consumers
     * have handled them. A consumer still running would otherwise insert into processed_messages after the reset and
     * add statements to the global Hibernate statistics during the next test.
     */
    @BeforeEach
    void resetData() {
        await().atMost(RELAY_TIMEOUT).until(() -> outboxRows() == 0);
        KafkaTestSupport.awaitCaughtUp(
                kafkaAdmin, RELAY_TIMEOUT, NotificationConsumer.GROUP_ID, FraudDetectionConsumer.GROUP_ID);
        jdbcTemplate.execute(RESET_SQL);
    }

    protected long outboxRows() {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM outbox_record", Long.class);
    }

    /** Read in a new transaction, so it shows only what was committed. */
    protected AccountState stateOf(long accountId) {
        return transactionTemplate.execute(_ -> {
            Account account = accountRepository.findById(accountId).orElseThrow();
            long rows = transferHistoryRepository
                    .findByAccountId(accountId, PageRequest.of(0, 1))
                    .getTotalElements();
            return new AccountState(account.getBalance(), account.getLimits().getUsed(), rows);
        });
    }
}
