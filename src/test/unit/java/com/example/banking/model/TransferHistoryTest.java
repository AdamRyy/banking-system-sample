package com.example.banking.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class TransferHistoryTest {

    @Test
    void shouldNormalizeAmountWhenConstructedWithUnnormalizedAmount() {
        // given
        Account account = new Account(1L, "12345678901234567890123456", new BigDecimal("5000.00"), new Limits());

        // when
        TransferHistory history = new TransferHistory(
                41L,
                account,
                "65432109876543210987654321",
                new BigDecimal("100.5"),
                Instant.parse("2026-11-12T10:15:30Z"),
                TransferDirection.OUTGOING);

        // then
        assertThat(history.getAmount()).isEqualTo(new BigDecimal("100.50"));
    }
}
