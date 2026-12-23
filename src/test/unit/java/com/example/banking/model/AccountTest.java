package com.example.banking.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.banking.exception.InsufficientFundsException;
import com.example.banking.exception.TransferLimitExceededException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class AccountTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-12T10:15:30Z"), ZoneOffset.UTC);

    private static Account account(String balance) {
        return new Account(1L, "12345678901234567890123456", new BigDecimal(balance), new Limits());
    }

    private static void assertState(Account account, String balance, String used) {
        // equals() checks scale too, so these also verify 2 decimal places
        assertThat(account.getBalance()).isEqualTo(new BigDecimal(balance));
        assertThat(account.getLimits().getUsed()).isEqualTo(new BigDecimal(used));
    }

    @Test
    void shouldIncreaseBalanceAndLeaveLimitUntouchedWhenCreditingAnyAmount() {
        // given
        Account account = account("1000");

        // when
        account.credit(new BigDecimal("100.50"));

        // then
        assertState(account, "1100.50", "0.00");
    }

    @Test
    void shouldNormalizeBalanceWhenConstructedWithUnnormalizedBalance() {
        // when & then
        assertThat(account("100").getBalance()).isEqualTo(new BigDecimal("100.00"));
    }

    @Test
    void shouldReduceBalanceAndUseLimitWhenDebitIsWithinBalanceAndLimit() {
        // given
        Account account = account("5000");

        // when
        account.debit(new BigDecimal("100.5"), CLOCK);

        // then
        assertState(account, "4899.50", "100.50");
    }

    @Test
    void shouldAllowDebitWhenAmountEqualsBalance() {
        // given
        Account account = account("5000");

        // when
        account.debit(new BigDecimal("5000"), CLOCK);

        // then
        assertState(account, "0.00", "5000.00");
    }

    @Test
    void shouldThrowAndLeaveStateUnchangedWhenDebitIsAboveBalance() {
        // given
        Account account = account("500");

        // when & then
        assertThatThrownBy(() -> account.debit(new BigDecimal("500.01"), CLOCK))
                .isInstanceOf(InsufficientFundsException.class)
                .hasMessage("Account 1 has insufficient funds: requested 500.01, available 500.00");
        assertState(account, "500.00", "0.00");
    }

    @Test
    void shouldThrowAndLeaveStateUnchangedWhenDebitIsAboveRemainingLimit() {
        // given
        Account account = account("20000");

        // when & then
        assertThatThrownBy(() -> account.debit(new BigDecimal("10000.01"), CLOCK))
                .isInstanceOf(TransferLimitExceededException.class)
                .hasMessage("Account 1 transfer limit exceeded: requested 10000.01, remaining limit 10000.00");
        assertState(account, "20000.00", "0.00");
    }

    @Test
    void shouldAccumulateAgainstLimitWhenDebitingConsecutively() {
        // given
        Account account = account("20000");
        account.debit(new BigDecimal("6000"), CLOCK);
        account.debit(new BigDecimal("3000"), CLOCK);

        // when & then
        assertThatThrownBy(() -> account.debit(new BigDecimal("1000.01"), CLOCK)) // 1000.00 left of the limit
                .isInstanceOf(TransferLimitExceededException.class);
        assertState(account, "11000.00", "9000.00");
    }

    @Test
    void shouldMakeLimitAvailableAgainWhenLimitWasUsedYesterday() {
        // given
        Account account = account("20000");
        account.debit(new BigDecimal("9000"), Clock.offset(CLOCK, Duration.ofDays(-1)));

        // when
        account.debit(new BigDecimal("10000"), CLOCK); // the whole limit again

        // then
        assertState(account, "1000.00", "10000.00");
    }

    @Test
    void shouldReportLimitFirstWhenDebitIsAboveLimitAndBalance() {
        // given
        Account account = account("500");

        // when & then
        assertThatThrownBy(() -> account.debit(new BigDecimal("10000.01"), CLOCK))
                .isInstanceOf(TransferLimitExceededException.class);
    }
}
