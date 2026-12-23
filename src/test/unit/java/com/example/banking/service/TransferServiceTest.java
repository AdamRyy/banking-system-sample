package com.example.banking.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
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
import com.example.banking.repository.AccountRepository;
import io.namastack.outbox.Outbox;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Orchestration only: the balance and limit rules belong to AccountTest and LimitsTest (ADR 0014).
 * No transaction here: commit and rollback are covered by TransferServiceIntegrationTest.
 */
@ExtendWith(MockitoExtension.class)
class TransferServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-12T10:15:30Z");

    @Mock
    private AccountRepository accountRepository;

    @Mock
    private TransferHistoryService transferHistoryService;

    @Mock
    private TransferIdGenerator transferIdGenerator;

    @Mock
    private Outbox outbox;

    private TransferService transferService;
    private Account source;
    private Account target;

    @BeforeEach
    void setUp() {
        transferService = new TransferService(
                new AccountService(accountRepository),
                transferHistoryService,
                transferIdGenerator,
                Clock.fixed(NOW, ZoneOffset.UTC),
                outbox);
    }

    private void givenAccounts(String sourceBalance) {
        source = new Account(1L, "12345678901234567890123456", new BigDecimal(sourceBalance), new Limits());
        target = new Account(2L, "65432109876543210987654321", new BigDecimal("1000"), new Limits());
        when(accountRepository.findById(1L)).thenReturn(Optional.of(source));
        when(accountRepository.findById(2L)).thenReturn(Optional.of(target));
    }

    private void givenTransferId(long transferId) {
        when(transferIdGenerator.next()).thenReturn(transferId);
    }

    private static TransferRequest request(String amount) {
        return new TransferRequest(1L, 2L, new BigDecimal(amount));
    }

    @Test
    void shouldDebitSourceCreditTargetAndReturnSourceStateWhenTransferRequestIsValid() {
        // given
        givenAccounts("5000");
        givenTransferId(41L);

        // when
        TransferResponse response = transferService.transfer(request("100.5"));

        // then
        assertThat(source.getBalance()).isEqualTo(new BigDecimal("4899.50"));
        assertThat(target.getBalance()).isEqualTo(new BigDecimal("1100.50"));
        // The window ends at the end of NOW's day, so the debit got the service's clock.
        assertThat(source.getLimits().getResetAt()).isEqualTo(Instant.parse("2026-11-12T23:59:59.999999Z"));
        assertThat(response.sourceId()).isEqualTo(1L);
        assertThat(response.targetId()).isEqualTo(2L);
        assertThat(response.amount()).isEqualTo(new BigDecimal("100.50"));
        assertThat(response.accBalance()).isEqualTo(new BigDecimal("4899.50"));
        assertThat(response.remainingLimit()).isEqualTo(new BigDecimal("9899.50"));
        verify(accountRepository).save(source);
        verify(accountRepository).save(target);
    }

    @Test
    void shouldRecordOutgoingAndIncomingHistoryWhenTransferRequestIsValid() {
        // given
        givenAccounts("5000");
        givenTransferId(41L);

        // when
        transferService.transfer(request("100.5"));

        // then
        verify(transferHistoryService).save(41L, source, target, new BigDecimal("100.5"), NOW);
    }

    @Test
    void shouldScheduleTransferCompletedEventKeyedBySourceAccountWhenTransferRequestIsValid() {
        // given
        givenAccounts("5000");
        givenTransferId(41L);

        // when
        transferService.transfer(request("100.5"));

        // then
        ArgumentCaptor<TransferCompletedEvent> captor = ArgumentCaptor.forClass(TransferCompletedEvent.class);
        verify(outbox).schedule(captor.capture(), eq(source.getAccountNumber()));
        TransferCompletedEvent event = captor.getValue();
        assertThat(event.transferId()).isEqualTo(41L);
        assertThat(event.sourceAccountNumber()).isEqualTo(source.getAccountNumber());
        assertThat(event.targetAccountNumber()).isEqualTo(target.getAccountNumber());
        assertThat(event.amount()).isEqualTo(new BigDecimal("100.50"));
        assertThat(event.timestamp()).isEqualTo(NOW);
    }

    @Test
    void shouldThrowWithoutCreditingTargetOrRecordingWhenDebitIsRejected() {
        // given
        givenAccounts("500");

        // when & then
        assertThatThrownBy(() -> transferService.transfer(request("600")))
                .isInstanceOf(InsufficientFundsException.class);
        assertThat(target.getBalance()).isEqualTo(new BigDecimal("1000.00"));
        verify(accountRepository, never()).save(any());
        verifyNoInteractions(transferHistoryService, transferIdGenerator, outbox);
    }

    @Test
    void shouldThrowAccountNotFoundWhenSourceAccountIsUnknown() {
        // given
        when(accountRepository.findById(3L)).thenReturn(Optional.empty());

        // when & then
        assertThatThrownBy(() -> transferService.transfer(new TransferRequest(3L, 1L, new BigDecimal("10"))))
                .isInstanceOf(AccountNotFoundException.class);
        verifyNoInteractions(transferHistoryService, transferIdGenerator, outbox);
    }

    @Test
    void shouldThrowBeforeSourceIsDebitedWhenTargetAccountIsUnknown() {
        // given
        source = new Account(1L, "12345678901234567890123456", new BigDecimal("5000"), new Limits());
        when(accountRepository.findById(1L)).thenReturn(Optional.of(source));
        when(accountRepository.findById(3L)).thenReturn(Optional.empty());

        // when & then
        assertThatThrownBy(() -> transferService.transfer(new TransferRequest(1L, 3L, new BigDecimal("10"))))
                .isInstanceOf(AccountNotFoundException.class)
                .hasMessage("Account with id 3 not found");
        assertThat(source.getBalance()).isEqualTo(new BigDecimal("5000.00"));
        assertThat(source.getLimits().getUsed()).isEqualTo(new BigDecimal("0.00"));
        verifyNoInteractions(transferHistoryService, transferIdGenerator, outbox);
    }
}
