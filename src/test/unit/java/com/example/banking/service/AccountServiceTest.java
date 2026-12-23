package com.example.banking.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import com.example.banking.exception.AccountNotFoundException;
import com.example.banking.model.Account;
import com.example.banking.model.Limits;
import com.example.banking.repository.AccountRepository;
import java.math.BigDecimal;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class AccountServiceTest {

    @Mock
    private AccountRepository accountRepository;

    @InjectMocks
    private AccountService accountService;

    private final Account account =
            new Account(1L, "12345678901234567890123456", new BigDecimal("5000.00"), new Limits());

    @Test
    void shouldReturnAccountFromRepositoryWhenAccountExists() {
        // given
        when(accountRepository.findById(1L)).thenReturn(Optional.of(account));

        // when & then
        assertThat(accountService.getAccount(1L)).isSameAs(account);
    }

    @Test
    void shouldThrowAccountNotFoundWhenAccountIsUnknown() {
        // given
        when(accountRepository.findById(99L)).thenReturn(Optional.empty());

        // when & then
        assertThatThrownBy(() -> accountService.getAccount(99L))
                .isInstanceOf(AccountNotFoundException.class)
                .hasMessage("Account with id 99 not found");
    }

    @Test
    void shouldDelegateToRepositoryWhenSavingAccount() {
        // given
        when(accountRepository.save(account)).thenReturn(account);

        // when & then
        assertThat(accountService.save(account)).isSameAs(account);
    }

    @Test
    void shouldReturnLimitsWhenLimitsRequestedForExistingAccount() {
        // given
        when(accountRepository.findById(1L)).thenReturn(Optional.of(account));

        // when & then
        assertThat(accountService.getLimits(1L)).isSameAs(account.getLimits());
    }

    @Test
    void shouldThrowAccountNotFoundWhenLimitsRequestedForUnknownAccount() {
        // given
        when(accountRepository.findById(99L)).thenReturn(Optional.empty());

        // when & then
        assertThatThrownBy(() -> accountService.getLimits(99L)).isInstanceOf(AccountNotFoundException.class);
    }
}
