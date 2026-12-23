package com.example.banking.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.banking.SharedContextTestBase;
import com.example.banking.TestAccounts;
import com.example.banking.model.Account;
import com.example.banking.model.Limits;
import jakarta.persistence.EntityManager;
import jakarta.validation.ConstraintViolationException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class AccountRepositoryIntegrationTest extends SharedContextTestBase {

    private static final String FIRST = TestAccounts.SOURCE_ACCOUNT_NUMBER;
    private static final Instant NOW = Instant.parse("2026-11-12T10:15:30Z");

    @Autowired
    private EntityManager entityManager;

    @Test
    void shouldFindSeededAccountWhenSearchingByAccountNumber() {
        // when
        Optional<Account> account = accountRepository.findByAccountNumber(FIRST);

        // then
        assertThat(account).get().extracting(Account::getId).isEqualTo(1L);
    }

    @Test
    void shouldReturnEmptyWhenSearchingByUnknownAccountNumber() {
        // when
        Optional<Account> account = accountRepository.findByAccountNumber("00000000000000000000000000");

        // then
        assertThat(account).isEmpty();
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
