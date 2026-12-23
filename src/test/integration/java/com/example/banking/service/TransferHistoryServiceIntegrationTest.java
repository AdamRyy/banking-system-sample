package com.example.banking.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.banking.SharedContextTestBase;
import com.example.banking.TestAccounts;
import com.example.banking.model.Account;
import com.example.banking.model.TransferDirection;
import com.example.banking.model.TransferHistory;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.transaction.annotation.Transactional;

/** Guards against N+1 (ADR 0007): mapping a page must never load the rows' lazy account. */
@Transactional
class TransferHistoryServiceIntegrationTest extends SharedContextTestBase {

    private static final Instant NOW = Instant.parse("2026-11-12T10:15:30Z");

    @Autowired
    private TransferHistoryService transferHistoryService;

    @Autowired
    private EntityManager entityManager;

    @Test
    void shouldRunFixedNumberOfQueriesWhenTransferHistoryPageIsRequested() {
        // given
        Account source = accountRepository.findById(1L).orElseThrow();
        String target = TestAccounts.TARGET_ACCOUNT_NUMBER;
        transferHistoryRepository.saveAll(List.of(
                new TransferHistory(1L, source, target, new BigDecimal("10.00"), NOW, TransferDirection.OUTGOING),
                new TransferHistory(
                        2L, source, target, new BigDecimal("20.00"), NOW.plusSeconds(1), TransferDirection.OUTGOING),
                new TransferHistory(
                        3L, source, target, new BigDecimal("30.00"), NOW.plusSeconds(2), TransferDirection.OUTGOING)));
        transferHistoryRepository.flush();
        entityManager.clear();
        Statistics stats = entityManager
                .getEntityManagerFactory()
                .unwrap(SessionFactory.class)
                .getStatistics();
        stats.clear();

        // when
        var page = transferHistoryService.getTransferHistory(
                1L, PageRequest.of(0, 2, Sort.by(Sort.Direction.DESC, "timestamp")));

        // then
        assertThat(page.content()).hasSize(2);
        assertThat(stats.getPrepareStatementCount()).isEqualTo(3); // existsById + page select + count
        assertThat(stats.getEntityLoadCount()).isEqualTo(2); // the 2 history rows; no Account was loaded
    }
}
