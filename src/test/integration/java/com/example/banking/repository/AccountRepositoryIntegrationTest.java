package com.example.banking.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.banking.TestAccounts;
import com.example.banking.TestcontainersConfiguration;
import com.example.banking.model.Account;
import com.example.banking.model.Limits;
import jakarta.persistence.EntityManager;
import jakarta.validation.ConstraintViolationException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.OptimisticLockingFailureException;

@DataJpaTest
@Import(TestcontainersConfiguration.class)
class AccountRepositoryIntegrationTest {

    private static final String FIRST = TestAccounts.SOURCE_ACCOUNT_NUMBER;
    private static final String SECOND = TestAccounts.TARGET_ACCOUNT_NUMBER;
    private static final Instant NOW = Instant.parse("2026-11-12T10:15:30Z");

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private EntityManager entityManager;

    @Test
    void shouldReturnTwoAccountsWhenFindingAllSeedData() {
        // when
        List<Account> accounts = accountRepository.findAll();

        // then
        assertThat(accounts).hasSize(2);
        Account first = accountRepository.findByAccountNumber(FIRST).orElseThrow();
        Account second = accountRepository.findByAccountNumber(SECOND).orElseThrow();
        assertThat(first.getBalance()).isEqualTo(new BigDecimal("50000.00"));
        assertThat(second.getBalance()).isEqualTo(new BigDecimal("100000.00"));
        assertThat(first.getLimits().getRemaining()).isEqualTo(new BigDecimal("50000.00"));
    }

    @Test
    void shouldKeepSameDayWhenDailyLimitResetAtIsSavedAndReloaded() {
        // given
        Account account = accountRepository.findByAccountNumber(FIRST).orElseThrow();
        assertThat(account.getLimits().getResetAt())
                .isEqualTo(Instant.parse("2026-11-11T00:00:00Z")); // seeded as already expired

        // when
        account.debit(new BigDecimal("1.00"), Clock.fixed(NOW, ZoneOffset.UTC)); // starts a new window ending today
        accountRepository.flush();
        entityManager.clear();

        // then
        Account reloaded = accountRepository.findByAccountNumber(FIRST).orElseThrow();
        assertThat(reloaded.getLimits().getResetAt()).isEqualTo(Instant.parse("2026-11-12T23:59:59.999999Z"));
    }

    @Test
    void shouldIncrementVersionWhenAccountIsUpdated() {
        // given
        Account account = accountRepository.findByAccountNumber(FIRST).orElseThrow();
        long before = account.getVersion();

        // when
        account.credit(new BigDecimal("1.00"));
        accountRepository.flush();

        // then
        assertThat(account.getVersion()).isEqualTo(before + 1);
    }

    @Test
    void shouldThrowOptimisticLockingFailureAndLeaveBalanceUnchangedWhenFlushingStaleVersion() {
        // given
        Account account = accountRepository.findByAccountNumber(FIRST).orElseThrow();
        // Simulates another transaction committing a change after we read the row.
        entityManager
                .createNativeQuery("UPDATE accounts SET version = version + 1 WHERE id = :id")
                .setParameter("id", account.getId())
                .executeUpdate();

        account.credit(new BigDecimal("1.00"));

        // when & then
        assertThatThrownBy(accountRepository::flush).isInstanceOf(OptimisticLockingFailureException.class);
        // The version bump is uncommitted, so a new transaction would see the seed either way: read the row in
        // this one instead. clear() drops the stale entity, or the query's auto-flush would throw again.
        entityManager.clear();
        Object balance = entityManager
                .createNativeQuery("SELECT balance FROM accounts WHERE id = :id")
                .setParameter("id", account.getId())
                .getSingleResult();
        assertThat(balance).isEqualTo(new BigDecimal("50000.00"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"1234567890123456789012345", "123456789012345678901234567"}) // 25 and 27 chars
    void shouldThrowConstraintViolationWhenAccountNumberIsNot26Characters(String accountNumber) {
        // given
        Account account = new Account(null, accountNumber, new BigDecimal("100.00"), new Limits());

        // when & then
        // Bean Validation (@Size) runs when Hibernate flushes, before any SQL is sent.
        assertThatExceptionOfType(ConstraintViolationException.class)
                .isThrownBy(() -> accountRepository.saveAndFlush(account))
                .satisfies(ex -> assertThat(ex.getConstraintViolations())
                        .extracting(violation -> violation.getPropertyPath().toString())
                        .containsExactly("accountNumber"));
    }
}
