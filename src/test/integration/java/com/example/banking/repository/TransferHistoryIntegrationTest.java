package com.example.banking.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.example.banking.TestAccounts;
import com.example.banking.TestcontainersConfiguration;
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
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

@DataJpaTest
@Import(TestcontainersConfiguration.class)
class TransferHistoryIntegrationTest {

    private static final String FIRST = TestAccounts.SOURCE_ACCOUNT_NUMBER;
    private static final String SECOND = TestAccounts.TARGET_ACCOUNT_NUMBER;
    private static final Instant NOW = Instant.parse("2026-11-12T10:15:30Z");

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private TransferHistoryRepository historyRepository;

    @Autowired
    private EntityManager entityManager;

    @Test
    void shouldPersistAccountReferenceWhenSavingWithAccount() {
        // given
        Account source = accountRepository.findByAccountNumber(FIRST).orElseThrow();

        // when
        Long id = historyRepository
                .saveAndFlush(new TransferHistory(
                        1L, source, SECOND, new BigDecimal("100.5"), NOW, TransferDirection.OUTGOING))
                .getId();
        entityManager.clear(); // force a real read from the database, not the persistence context

        // then
        TransferHistory loaded = historyRepository.findById(id).orElseThrow();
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
        historyRepository.saveAll(List.of(
                new TransferHistory(1L, source, SECOND, new BigDecimal("10"), NOW, TransferDirection.OUTGOING),
                new TransferHistory(
                        1L, source, SECOND, new BigDecimal("30"), NOW.plusSeconds(60), TransferDirection.OUTGOING),
                new TransferHistory(
                        1L, source, SECOND, new BigDecimal("20"), NOW.plusSeconds(120), TransferDirection.OUTGOING),
                new TransferHistory(1L, target, FIRST, new BigDecimal("10"), NOW, TransferDirection.INCOMING)));
        historyRepository.flush();
        entityManager.clear();

        // when
        Page<TransferHistory> first = historyRepository.findByAccountId(
                source.getId(), PageRequest.of(0, 2, Sort.by(Sort.Direction.DESC, "timestamp")));
        Page<TransferHistory> second = historyRepository.findByAccountId(
                source.getId(), PageRequest.of(1, 2, Sort.by(Sort.Direction.DESC, "timestamp")));

        // then
        assertThat(first.getTotalElements()).isEqualTo(3);
        assertThat(first.getTotalPages()).isEqualTo(2);
        assertThat(first.getContent())
                .extracting(TransferHistory::getAmount)
                .containsExactly(new BigDecimal("20.00"), new BigDecimal("30.00"));
        assertThat(second.getContent()).extracting(TransferHistory::getAmount).containsExactly(new BigDecimal("10.00"));
    }

    @Test
    void shouldOrderByIdTieBreakerWhenTimestampsAreEqual() {
        // given
        Account source = accountRepository.findByAccountNumber(FIRST).orElseThrow();
        List<TransferHistory> saved = historyRepository.saveAll(List.of(
                new TransferHistory(1L, source, SECOND, new BigDecimal("1"), NOW, TransferDirection.OUTGOING),
                new TransferHistory(1L, source, SECOND, new BigDecimal("2"), NOW, TransferDirection.OUTGOING),
                new TransferHistory(1L, source, SECOND, new BigDecimal("3"), NOW, TransferDirection.OUTGOING)));
        historyRepository.flush();
        entityManager.clear();
        // The same sort TransferHistoryService builds: id breaks ties in the first order's direction.
        Sort sort = Sort.by(Sort.Order.desc("timestamp"), Sort.Order.desc("id"));

        // when
        Page<TransferHistory> first = historyRepository.findByAccountId(source.getId(), PageRequest.of(0, 2, sort));
        Page<TransferHistory> second = historyRepository.findByAccountId(source.getId(), PageRequest.of(1, 2, sort));

        // then
        assertThat(first.getContent())
                .extracting(TransferHistory::getId)
                .containsExactly(saved.get(2).getId(), saved.get(1).getId());
        assertThat(second.getContent())
                .extracting(TransferHistory::getId)
                .containsExactly(saved.getFirst().getId());
    }

    @Test
    void shouldEndWithFullPageWhenRowCountIsMultipleOfPageSize() {
        // given
        Account source = accountRepository.findByAccountNumber(FIRST).orElseThrow();
        historyRepository.saveAll(List.of(
                new TransferHistory(1L, source, SECOND, new BigDecimal("1"), NOW, TransferDirection.OUTGOING),
                new TransferHistory(
                        1L, source, SECOND, new BigDecimal("2"), NOW.plusSeconds(1), TransferDirection.OUTGOING),
                new TransferHistory(
                        1L, source, SECOND, new BigDecimal("3"), NOW.plusSeconds(2), TransferDirection.OUTGOING),
                new TransferHistory(
                        1L, source, SECOND, new BigDecimal("4"), NOW.plusSeconds(3), TransferDirection.OUTGOING)));
        historyRepository.flush();
        entityManager.clear();
        Sort sort = Sort.by(Sort.Direction.DESC, "timestamp");

        // when
        Page<TransferHistory> last = historyRepository.findByAccountId(source.getId(), PageRequest.of(1, 2, sort));
        Page<TransferHistory> beyond = historyRepository.findByAccountId(source.getId(), PageRequest.of(2, 2, sort));

        // then
        assertThat(last.getTotalElements()).isEqualTo(4);
        assertThat(last.getTotalPages()).isEqualTo(2);
        assertThat(last.isLast()).isTrue();
        assertThat(last.getContent())
                .extracting(TransferHistory::getAmount)
                .containsExactly(new BigDecimal("2.00"), new BigDecimal("1.00"));
        assertThat(beyond.getContent()).isEmpty();
        assertThat(beyond.getTotalElements()).isEqualTo(4);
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
                .isThrownBy(() -> historyRepository.saveAndFlush(history))
                .satisfies(ex -> assertThat(ex.getConstraintViolations())
                        .extracting(violation -> violation.getPropertyPath().toString())
                        .containsExactly("amount"));
    }
}
