package com.example.banking.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.example.banking.dto.TransferRequest;
import com.example.banking.dto.TransferResponse;
import com.example.banking.event.TransferCompletedEvent;
import com.example.banking.exception.AccountNotFoundException;
import com.example.banking.exception.InsufficientFundsException;
import com.example.banking.model.Account;
import com.example.banking.model.Limits;
import io.namastack.outbox.Outbox;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Orchestration only: balance and limit rules are in AccountTest and LimitsTest, account lookup in
 * AccountServiceTest. Commit and rollback need a real transaction, so they belong to the integration layer.
 */
@ExtendWith(MockitoExtension.class)
class TransferServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-12T10:15:30Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final BigDecimal AMOUNT = new BigDecimal("100.50");
    private static final String SOURCE_NUMBER = "12345678901234567890123456";
    private static final String TARGET_NUMBER = "65432109876543210987654321";

    @Mock
    private AccountService accountService;

    @Mock
    private TransferHistoryService transferHistoryService;

    @Mock
    private TransferIdGenerator transferIdGenerator;

    @Mock
    private Outbox outbox;

    @Mock
    private Account source;

    @Mock
    private Account target;

    @Mock
    private Limits sourceLimits;

    private TransferService transferService;

    @BeforeEach
    void setUp() {
        transferService =
                new TransferService(accountService, transferHistoryService, transferIdGenerator, CLOCK, outbox);
    }

    private void givenAccounts() {
        when(accountService.getAccount(1L)).thenReturn(source);
        when(accountService.getAccount(2L)).thenReturn(target);
    }

    /** What a successful transfer reads after the debit: the response needs the limits, the event the numbers. */
    private void givenSuccessfulTransfer() {
        givenAccounts();
        when(transferIdGenerator.next()).thenReturn(41L);
        when(source.getAccountNumber()).thenReturn(SOURCE_NUMBER);
        when(target.getAccountNumber()).thenReturn(TARGET_NUMBER);
        when(source.getLimits()).thenReturn(sourceLimits);
    }

    private static TransferRequest request(BigDecimal amount) {
        return new TransferRequest(1L, 2L, amount);
    }

    @Test
    void shouldDebitSourceCreditTargetAndSaveBothWhenTransferRequestIsValid() {
        // given
        givenSuccessfulTransfer();

        // when
        transferService.transfer(request(AMOUNT));

        // then
        verify(source).debit(AMOUNT, CLOCK);
        verify(target).credit(AMOUNT);
        verify(accountService).save(source);
        verify(accountService).save(target);
    }

    @Test
    void shouldReturnSourceBalanceAndRemainingLimitWhenTransferRequestIsValid() {
        // given
        givenSuccessfulTransfer();
        when(source.getBalance()).thenReturn(new BigDecimal("4899.50"));
        when(sourceLimits.getRemaining()).thenReturn(new BigDecimal("9899.50"));

        // when
        TransferResponse response = transferService.transfer(request(AMOUNT));

        // then
        assertThat(response)
                .isEqualTo(new TransferResponse(1L, 2L, AMOUNT, new BigDecimal("4899.50"), new BigDecimal("9899.50")));
    }

    @Test
    void shouldRecordHistoryWithGeneratedTransferIdWhenTransferRequestIsValid() {
        // given
        givenSuccessfulTransfer();

        // when
        transferService.transfer(request(AMOUNT));

        // then
        verify(transferHistoryService).save(41L, source, target, AMOUNT, NOW);
    }

    @Test
    void shouldScheduleNormalizedEventKeyedBySourceAccountWhenTransferRequestIsValid() {
        // given
        givenSuccessfulTransfer();

        // when
        transferService.transfer(request(new BigDecimal("100.5")));

        // then
        ArgumentCaptor<TransferCompletedEvent> captor = ArgumentCaptor.forClass(TransferCompletedEvent.class);
        verify(outbox).schedule(captor.capture(), eq(SOURCE_NUMBER));
        assertThat(captor.getValue())
                .isEqualTo(new TransferCompletedEvent(41L, SOURCE_NUMBER, TARGET_NUMBER, AMOUNT, NOW));
    }

    @Test
    void shouldThrowWithoutCreditingOrRecordingWhenDebitIsRejected() {
        // given
        givenAccounts();
        doThrow(new InsufficientFundsException(1L, AMOUNT, BigDecimal.ZERO))
                .when(source)
                .debit(AMOUNT, CLOCK);

        // when & then
        assertThatThrownBy(() -> transferService.transfer(request(AMOUNT)))
                .isInstanceOf(InsufficientFundsException.class);
        verify(target, never()).credit(any());
        verify(accountService, never()).save(any());
        verifyNoInteractions(transferHistoryService, transferIdGenerator, outbox);
    }

    @Test
    void shouldThrowAccountNotFoundWhenSourceAccountIsUnknown() {
        // given
        when(accountService.getAccount(1L)).thenThrow(new AccountNotFoundException(1L));

        // when & then
        assertThatThrownBy(() -> transferService.transfer(request(AMOUNT)))
                .isInstanceOf(AccountNotFoundException.class);
        verify(accountService, never()).save(any());
        verifyNoInteractions(transferHistoryService, transferIdGenerator, outbox);
    }

    @Test
    void shouldThrowBeforeDebitingWhenTargetAccountIsUnknown() {
        // given
        when(accountService.getAccount(1L)).thenReturn(source);
        when(accountService.getAccount(2L)).thenThrow(new AccountNotFoundException(2L));

        // when & then
        assertThatThrownBy(() -> transferService.transfer(request(AMOUNT)))
                .isInstanceOf(AccountNotFoundException.class);
        verify(source, never()).debit(any(), any());
        verify(accountService, never()).save(any());
        verifyNoInteractions(transferHistoryService, transferIdGenerator, outbox);
    }
}
