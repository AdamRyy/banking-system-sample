package com.example.banking.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.example.banking.model.Account;
import com.example.banking.model.Limits;
import com.example.banking.model.TransferDirection;
import com.example.banking.model.TransferHistory;
import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class TransferHistoryResponseTest {

    private static final Instant NOW = Instant.parse("2026-11-12T10:15:30Z");

    @Test
    void shouldCopyRowFieldsWhenMappingHistory() {
        // given
        Account account = new Account(1L, "12345678901234567890123456", new BigDecimal("5000.00"), new Limits());
        TransferHistory history = new TransferHistory(
                41L, account, "65432109876543210987654321", new BigDecimal("100.00"), NOW, TransferDirection.INCOMING);

        // when
        TransferHistoryResponse response = TransferHistoryResponse.from(history);

        // then
        assertThat(response)
                .isEqualTo(new TransferHistoryResponse(
                        null, TransferDirection.INCOMING, "65432109876543210987654321", new BigDecimal("100.00"), NOW));
    }

    @Test
    void shouldNotTouchLazyAccountWhenMappingHistory() {
        // given
        TransferHistory history = mock(TransferHistory.class);

        // when
        TransferHistoryResponse.from(history);

        // then
        verify(history, never()).getAccount(); // would load the lazy account with an extra SELECT
    }
}
