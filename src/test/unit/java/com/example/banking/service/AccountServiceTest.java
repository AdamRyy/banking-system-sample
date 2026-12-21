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
    void getAccount_existingAccount_returnsItFromRepository() {
        // given
        when(accountRepository.findById(1L)).thenReturn(Optional.of(account));

        // when & then
        assertThat(accountService.getAccount(1L)).isSameAs(account);
    }

    @Test
    void save_account_delegatesToRepository() {
        // given
        when(accountRepository.save(account)).thenReturn(account);

        // when & then
        assertThat(accountService.save(account)).isSameAs(account);
    }

    @Test
    void getLimits_existingAccount_returnsLimits() {
        // given
        when(accountRepository.findById(1L)).thenReturn(Optional.of(account));

        // when & then
        assertThat(accountService.getLimits(1L).getLimit()).isEqualTo(new BigDecimal("10000.00"));
    }

    @Test
    void getLimits_unknownAccount_throwsAccountNotFound() {
        // given
        when(accountRepository.findById(99L)).thenReturn(Optional.empty());

        // when & then
        assertThatThrownBy(() -> accountService.getLimits(99L))
                .isInstanceOf(AccountNotFoundException.class)
                .hasMessage("Account with id 99 not found");
    }
}
