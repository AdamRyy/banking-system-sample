package com.example.banking.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.example.banking.SharedContextTestBase;
import com.example.banking.TestAccounts;
import com.example.banking.model.Account;
import com.example.banking.model.TransferDirection;
import com.example.banking.model.TransferHistory;
import jakarta.persistence.EntityManager;
import jakarta.validation.ConstraintViolationException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class TransferHistoryRepositoryIntegrationTest extends SharedContextTestBase {

    private static final String FIRST = TestAccounts.SOURCE_ACCOUNT_NUMBER;
    private static final String SECOND = TestAccounts.TARGET_ACCOUNT_NUMBER;
    private static final Instant NOW = Instant.parse("2026-11-12T10:15:30Z");

    @Autowired
    private EntityManager entityManager;

    @Test
    void shouldPersistAccountReferenceWhenSavingWithAccount() {
        // given
        Account source = accountRepository.findByAccountNumber(FIRST).orElseThrow();

        // when
        Long id = transferHistoryRepository
                .saveAndFlush(new TransferHistory(
                        1L, source, SECOND, new BigDecimal("100.50"), NOW, TransferDirection.OUTGOING))
                .getId();
        entityManager.clear(); // force a real read from the database, not the persistence context

        // then
        TransferHistory loaded = transferHistoryRepository.findById(id).orElseThrow();
        assertThat(loaded.getTransferId()).isEqualTo(1L);
        assertThat(loaded.getAccount().getAccountNumber()).isEqualTo(FIRST);
        assertThat(loaded.getCounterpartyAccountNumber()).isEqualTo(SECOND);
        assertThat(loaded.getAmount()).isEqualTo(new BigDecimal("100.50"));
        assertThat(loaded.getTimestamp()).isEqualTo(NOW);
        assertThat(loaded.getDirection()).isEqualTo(TransferDirection.OUTGOING);
    }

    @Test
    void shouldReturnOnlyThatAccountsRowsInRequestedOrderWhenRowsOfSeveralAccountsExist() {
        // given
        Account source = accountRepository.findByAccountNumber(FIRST).orElseThrow();
        Account target = accountRepository.findByAccountNumber(SECOND).orElseThrow();
        transferHistoryRepository.saveAll(List.of(
                new TransferHistory(1L, source, SECOND, new BigDecimal("10"), NOW, TransferDirection.OUTGOING),
                new TransferHistory(
                        2L, source, SECOND, new BigDecimal("30"), NOW.plusSeconds(60), TransferDirection.OUTGOING),
                new TransferHistory(
                        3L, source, SECOND, new BigDecimal("20"), NOW.plusSeconds(120), TransferDirection.OUTGOING),
                new TransferHistory(1L, target, FIRST, new BigDecimal("10"), NOW, TransferDirection.INCOMING)));
        transferHistoryRepository.flush();
        entityManager.clear();
        Sort newestFirst = Sort.by(Sort.Direction.DESC, "timestamp");

        // when
        Page<TransferHistory> first =
                transferHistoryRepository.findByAccountId(source.getId(), PageRequest.of(0, 2, newestFirst));
        Page<TransferHistory> second =
                transferHistoryRepository.findByAccountId(source.getId(), PageRequest.of(1, 2, newestFirst));

        // then
        assertThat(first.getTotalElements()).isEqualTo(3);
        assertThat(first.getTotalPages()).isEqualTo(2);
        assertThat(first.getContent())
                .extracting(TransferHistory::getAmount)
                .containsExactly(new BigDecimal("20.00"), new BigDecimal("30.00"));
        assertThat(second.getContent()).extracting(TransferHistory::getAmount).containsExactly(new BigDecimal("10.00"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-0.01"})
    void shouldThrowConstraintViolationWhenAmountIsNotPositive(String amount) {
        // given
        Account source = accountRepository.findByAccountNumber(FIRST).orElseThrow();
        TransferHistory history =
                new TransferHistory(1L, source, SECOND, new BigDecimal(amount), NOW, TransferDirection.OUTGOING);

        // when & then
        assertThatExceptionOfType(ConstraintViolationException.class)
                .isThrownBy(() -> transferHistoryRepository.saveAndFlush(history))
                .satisfies(ex -> assertThat(ex.getConstraintViolations())
                        .extracting(violation -> violation.getPropertyPath().toString())
                        .containsExactly("amount"));
    }
}
