package com.example.banking.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;

import com.example.banking.BankingSpringBootTest;
import com.example.banking.JwtTestSupport;
import com.example.banking.config.RequestHeadersInterceptor;
import com.example.banking.model.Account;
import com.example.banking.repository.AccountRepository;
import com.example.banking.repository.TransferHistoryRepository;
import com.example.banking.service.AccountService;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletionService;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.client.RestTestClient;

/**
 * Two transfers from the same account over real HTTP at the same time. Starting them together isn't enough: one
 * could commit before the other reads the source, so a spy on AccountService.getAccount forces each interleaving.
 * Not @Transactional (the requests run on server threads) and they commit, so @DirtiesContext.
 */
@BankingSpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@DirtiesContext
class TransferConcurrencyIntegrationTest {

    private static final long SOURCE = 1L;
    private static final long TARGET_B = 2L;
    private static final long TIMEOUT_SECONDS = 30;

    @Autowired
    private RestTestClient client;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private TransferHistoryRepository transferHistoryRepository;

    @MockitoSpyBean
    private AccountService accountService;

    private long targetC;

    private record Result(long targetId, int status, String body) {}

    @BeforeEach
    void sourceHas100AndThereIsAThirdAccount() {
        jdbcTemplate.update("UPDATE accounts SET balance = 100.00, daily_limit_used = 0.00 WHERE id = ?", SOURCE);
        targetC = jdbcTemplate.queryForObject("""
                INSERT INTO accounts (account_number, balance, daily_limit_transfer, daily_limit_used,
                                      daily_limit_reset_at)
                VALUES (?, 0.00, 50000.00, 0.00, TIMESTAMP WITH TIME ZONE '2026-11-11 00:00:00+00')
                RETURNING id
                """, Long.class, "%026d".formatted(System.nanoTime()));
    }

    @Test
    void create_twoConcurrentTransfersExceedingBalance_oneSucceedsOtherReturnsConflict() throws Exception {
        // given
        BigDecimal balanceB = balanceOf(TARGET_B);
        BigDecimal balanceC = balanceOf(targetC);
        long outgoingRows = outgoingRowsOfSource();
        // Each transfer waits after loading the source until the other has loaded it too: both read balance 100 and
        // the same @Version, so both debits pass and the second commit has to fail the version check.
        CyclicBarrier bothLoadedSource = new CyclicBarrier(2);
        doAnswer(invocation -> {
                    Object source = invocation.callRealMethod();
                    bothLoadedSource.await(TIMEOUT_SECONDS, TimeUnit.SECONDS);
                    return source;
                })
                .when(accountService)
                .getAccount(SOURCE);

        // when
        List<Result> results = runConcurrently(null);

        // then
        assertOneSucceededOtherRejected(results, 409, "CONCURRENT_MODIFICATION", balanceB, balanceC, outgoingRows);
    }

    @Test
    void create_twoConcurrentTransfersSecondReadsAfterFirstCommit_oneSucceedsOtherReturnsUnprocessable()
            throws Exception {
        // given
        BigDecimal balanceB = balanceOf(TARGET_B);
        BigDecimal balanceC = balanceOf(targetC);
        long outgoingRows = outgoingRowsOfSource();
        // The first transfer to load the source goes on; the second waits until the first has answered (and so
        // committed) and then reads a balance of 20.
        AtomicBoolean firstIn = new AtomicBoolean();
        CountDownLatch firstDone = new CountDownLatch(1);
        doAnswer(invocation -> {
                    if (!firstIn.compareAndSet(false, true)) {
                        assertThat(firstDone.await(TIMEOUT_SECONDS, TimeUnit.SECONDS))
                                .isTrue();
                    }
                    return invocation.callRealMethod();
                })
                .when(accountService)
                .getAccount(SOURCE);

        // when
        List<Result> results = runConcurrently(firstDone);

        // then
        assertOneSucceededOtherRejected(results, 422, "INSUFFICIENT_FUNDS", balanceB, balanceC, outgoingRows);
    }

    /**
     * Sends 80.00 to B and 80.00 to C from two threads released at the same moment. If {@code afterFirst} is set,
     * it is counted down once the first response is in.
     */
    private List<Result> runConcurrently(CountDownLatch afterFirst) throws Exception {
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            CompletionService<Result> completion = new ExecutorCompletionService<>(executor);
            for (long target : new long[] {TARGET_B, targetC}) {
                Callable<Result> task = () -> {
                    ready.countDown();
                    start.await();
                    return transfer(target);
                };
                completion.submit(task);
            }
            assertThat(ready.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            Result first = completion.poll(TIMEOUT_SECONDS, TimeUnit.SECONDS).get();
            if (afterFirst != null) {
                afterFirst.countDown();
            }
            Result second = completion.poll(TIMEOUT_SECONDS, TimeUnit.SECONDS).get();
            return List.of(first, second);
        } finally {
            executor.shutdownNow();
        }
    }

    private Result transfer(long targetId) {
        var result = client.post()
                .uri("/api/v1/transfers")
                .headers(headers -> {
                    headers.setBearerAuth(JwtTestSupport.tokenFor(SOURCE));
                    headers.set(RequestHeadersInterceptor.CORRELATION_ID, "concurrency-" + UUID.randomUUID());
                })
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"sourceId\":%d,\"targetId\":%d,\"amount\":80.00}".formatted(SOURCE, targetId))
                .exchange()
                .expectBody(String.class)
                .returnResult();
        return new Result(targetId, result.getStatus().value(), result.getResponseBody());
    }

    private void assertOneSucceededOtherRejected(
            List<Result> results,
            int rejectedStatus,
            String rejectedCode,
            BigDecimal balanceB,
            BigDecimal balanceC,
            long outgoingRows) {
        assertThat(results).extracting(Result::status).containsExactlyInAnyOrder(201, rejectedStatus);
        Result succeeded =
                results.stream().filter(r -> r.status() == 201).findFirst().orElseThrow();
        Result rejected =
                results.stream().filter(r -> r.status() != 201).findFirst().orElseThrow();
        assertThat(rejected.body()).contains("\"code\":\"" + rejectedCode + "\"");

        assertThat(balanceOf(SOURCE)).isEqualTo(new BigDecimal("20.00"));
        BigDecimal before = succeeded.targetId() == TARGET_B ? balanceB : balanceC;
        BigDecimal untouched = rejected.targetId() == TARGET_B ? balanceB : balanceC;
        assertThat(balanceOf(succeeded.targetId())).isEqualTo(before.add(new BigDecimal("80.00")));
        assertThat(balanceOf(rejected.targetId())).isEqualTo(untouched);
        assertThat(outgoingRowsOfSource()).isEqualTo(outgoingRows + 1);
    }

    private BigDecimal balanceOf(long accountId) {
        return accountRepository.findById(accountId).map(Account::getBalance).orElseThrow();
    }

    /** All of the source's history rows are OUTGOING: nothing in these tests pays into it. */
    private long outgoingRowsOfSource() {
        return transferHistoryRepository
                .findByAccountId(SOURCE, PageRequest.of(0, 1))
                .getTotalElements();
    }
}
