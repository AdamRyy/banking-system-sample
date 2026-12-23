package com.example.banking.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;

import com.example.banking.BankingSpringBootTest;
import com.example.banking.dto.TransferRequest;
import com.example.banking.model.Account;
import com.example.banking.model.TransferDirection;
import com.example.banking.model.TransferHistory;
import com.example.banking.repository.AccountRepository;
import com.example.banking.repository.TransferHistoryRepository;
import io.namastack.outbox.Outbox;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * TransferService against real PostgreSQL. Not @Transactional: each transfer commits or rolls back on its own,
 * and the state is read back in a new transaction. The commits change the seed data, so @DirtiesContext.
 * Outbox is a mock: publishing is TransferEventIntegrationTest's job, and here it lets a test fail the transfer
 * after the history rows were already inserted.
 */
@BankingSpringBootTest
@Import(TransferServiceIntegrationTest.SettableClockConfig.class)
@DirtiesContext
class TransferServiceIntegrationTest {

    private static final long SOURCE = 1L;
    private static final long TARGET = 2L;

    @Autowired
    private TransferService transferService;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private TransferHistoryRepository transferHistoryRepository;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private SettableClock clock;

    @MockitoBean
    private Outbox outbox;

    private record AccountState(BigDecimal balance, BigDecimal used, long historyRows) {}

    /** Read in a new transaction, so it shows only what was committed. */
    private AccountState stateOf(long accountId) {
        return transactionTemplate.execute(_ -> {
            Account account = accountRepository.findById(accountId).orElseThrow();
            long rows = transferHistoryRepository
                    .findByAccountId(accountId, PageRequest.of(0, 1))
                    .getTotalElements();
            return new AccountState(account.getBalance(), account.getLimits().getUsed(), rows);
        });
    }

    private TransferHistory newestHistoryRow(long accountId) {
        return transactionTemplate.execute(_ -> {
            Page<TransferHistory> page = transferHistoryRepository.findByAccountId(
                    accountId, PageRequest.of(0, 1, Sort.by(Sort.Direction.DESC, "id")));
            return page.getContent().getFirst();
        });
    }

    private void transfer(String amount) {
        transferService.transfer(new TransferRequest(SOURCE, TARGET, new BigDecimal(amount)));
    }

    // Each test starts on its own day, so the first debit opens a fresh limit window whatever earlier tests used.

    @Test
    void shouldCommitBalancesUsedLimitAndBothHistoryRowsWhenTransferRequestIsValid() {
        // given
        clock.set(Instant.parse("2026-11-12T10:00:00Z"));
        AccountState source = stateOf(SOURCE);
        AccountState target = stateOf(TARGET);

        // when
        transfer("100.50");

        // then
        AccountState sourceAfter = stateOf(SOURCE);
        AccountState targetAfter = stateOf(TARGET);
        assertThat(sourceAfter.balance()).isEqualTo(source.balance().subtract(new BigDecimal("100.50")));
        assertThat(sourceAfter.used()).isEqualTo(new BigDecimal("100.50"));
        assertThat(sourceAfter.historyRows()).isEqualTo(source.historyRows() + 1);
        assertThat(targetAfter.balance()).isEqualTo(target.balance().add(new BigDecimal("100.50")));
        assertThat(targetAfter.used()).isEqualTo(target.used()); // incoming money doesn't use the limit
        assertThat(targetAfter.historyRows()).isEqualTo(target.historyRows() + 1);

        TransferHistory outgoing = newestHistoryRow(SOURCE);
        assertThat(outgoing.getDirection()).isEqualTo(TransferDirection.OUTGOING);
        assertThat(outgoing.getAmount()).isEqualTo(new BigDecimal("100.50"));
        assertThat(outgoing.getTimestamp()).isEqualTo(clock.instant());
        TransferHistory incoming = newestHistoryRow(TARGET);
        assertThat(incoming.getDirection()).isEqualTo(TransferDirection.INCOMING);
        assertThat(incoming.getAmount()).isEqualTo(new BigDecimal("100.50"));
        assertThat(outgoing.getTransferId()).isEqualTo(incoming.getTransferId());
    }

    @Test
    void shouldAccumulateUsedLimitUntilNextDayWhenTransfersRunInSeparateTransactions() {
        // given
        clock.set(Instant.parse("2026-11-14T10:00:00Z"));

        // when
        transfer("100.00");
        transfer("200.00");

        // then
        assertThat(stateOf(SOURCE).used()).isEqualTo(new BigDecimal("300.00"));

        // when
        clock.set(Instant.parse("2026-11-15T00:00:00Z")); // first instant of the next day
        transfer("50.00");

        // then
        assertThat(stateOf(SOURCE).used()).isEqualTo(new BigDecimal("50.00"));
    }

    @Test
    void shouldRollBackBalancesUsedLimitAndHistoryWhenTransferFailsAfterHistoryInsert() {
        // given
        clock.set(Instant.parse("2026-11-16T10:00:00Z"));
        AccountState source = stateOf(SOURCE);
        AccountState target = stateOf(TARGET);
        // schedule() runs after TransferHistoryService.save, whose IDENTITY inserts already reached the database.
        doThrow(new IllegalStateException("outbox unavailable")).when(outbox).schedule(any(), anyString());

        // when & then
        assertThatThrownBy(() -> transfer("100.00")).isInstanceOf(IllegalStateException.class);
        assertThat(stateOf(SOURCE)).isEqualTo(source);
        assertThat(stateOf(TARGET)).isEqualTo(target);
    }

    /** A clock the test can move. TransferService and Limits read the instant and the zone from it. */
    static class SettableClock extends Clock {

        private volatile Instant now = Instant.parse("2026-11-12T10:00:00Z");

        void set(Instant instant) {
            now = instant;
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            throw new UnsupportedOperationException();
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class SettableClockConfig {

        @Bean
        @Primary
        SettableClock settableClock() {
            return new SettableClock();
        }
    }
}
