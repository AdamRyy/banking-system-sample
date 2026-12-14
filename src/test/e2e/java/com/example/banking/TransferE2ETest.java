package com.example.banking;

import static com.example.banking.TestAccounts.SOURCE_ACCOUNT_NUMBER;
import static com.example.banking.TestAccounts.TARGET_ACCOUNT_NUMBER;
import static org.assertj.core.api.Assertions.assertThat;

import com.example.banking.config.KafkaTopics;
import com.example.banking.config.RequestHeadersInterceptor;
import com.example.banking.dto.LimitsResponse;
import com.example.banking.dto.PageResponse;
import com.example.banking.dto.TransferHistoryResponse;
import com.example.banking.dto.TransferResponse;
import com.example.banking.event.TransferCompletedEvent;
import com.example.banking.model.TransferDirection;
import java.time.Duration;
import java.util.UUID;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.client.RestTestClient;

/**
 * The whole flow over real HTTP, black-box: state is checked only through the public API (no GET returns a
 * balance, so the target's balance is left to TransferServiceIntegrationTest). The transfer commits, so
 * @DirtiesContext.
 */
@BankingSpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@DirtiesContext
class TransferE2ETest {

    @Autowired
    private RestTestClient client;

    @Autowired
    private ConsumerFactory<String, TransferCompletedEvent> consumerFactory;

    private Consumer<String, TransferCompletedEvent> consumer;

    @BeforeEach
    void startAtEndOfTopic() {
        consumer = KafkaTestSupport.consumerAtEndOfTopic(consumerFactory, "e2e");
    }

    @AfterEach
    void close() {
        consumer.close();
    }

    private static void asAccount(HttpHeaders headers, long accountId) {
        headers.setBearerAuth(JwtTestSupport.tokenFor(accountId));
        headers.set(RequestHeadersInterceptor.CORRELATION_ID, "e2e-" + UUID.randomUUID());
    }

    private <T> T get(String uri, long accountId, ParameterizedTypeReference<T> type) {
        return client.get()
                .uri(uri)
                .headers(headers -> asAccount(headers, accountId))
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody(type)
                .returnResult()
                .getResponseBody();
    }

    @Test
    void create_validRequest_returnsCreatedPublishesEventAndUpdatesAccounts() {
        // when
        TransferResponse response = client.post()
                .uri("/api/v1/transfers")
                .headers(headers -> asAccount(headers, 1))
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"sourceId\":1,\"targetId\":2,\"amount\":100.50}")
                .exchange()
                .expectStatus()
                .isCreated()
                .expectBody(TransferResponse.class)
                .returnResult()
                .getResponseBody();

        // then
        assertThat(response).isNotNull();
        assertThat(response.amount()).isEqualByComparingTo("100.50");
        assertThat(response.accBalance()).isEqualByComparingTo("49899.50"); // seed 50 000.00
        assertThat(response.remainingLimit()).isEqualByComparingTo("49899.50"); // seed limit 50 000.00

        ConsumerRecord<String, TransferCompletedEvent> record =
                KafkaTestUtils.getSingleRecord(consumer, KafkaTopics.BANK_TRANSFERS_TOPIC, Duration.ofSeconds(30));
        assertThat(record.key()).isEqualTo(SOURCE_ACCOUNT_NUMBER);
        assertThat(record.value().targetAccountNumber()).isEqualTo(TARGET_ACCOUNT_NUMBER);
        assertThat(record.value().amount()).isEqualByComparingTo("100.50");

        LimitsResponse sourceLimits = get("/api/v1/accounts/1/limits", 1, new ParameterizedTypeReference<>() {});
        assertThat(sourceLimits.used()).isEqualByComparingTo("100.50");
        assertThat(sourceLimits.remaining()).isEqualByComparingTo("49899.50");
        LimitsResponse targetLimits = get("/api/v1/accounts/2/limits", 2, new ParameterizedTypeReference<>() {});
        assertThat(targetLimits.used()).isEqualByComparingTo("0.00");

        PageResponse<TransferHistoryResponse> sourceHistory =
                get("/api/v1/accounts/1/transfers", 1, new ParameterizedTypeReference<>() {});
        assertThat(sourceHistory.totalElements()).isEqualTo(1);
        TransferHistoryResponse outgoing = sourceHistory.content().getFirst();
        assertThat(outgoing.direction()).isEqualTo(TransferDirection.OUTGOING);
        assertThat(outgoing.counterpartyAccountNumber()).isEqualTo(TARGET_ACCOUNT_NUMBER);
        assertThat(outgoing.amount()).isEqualByComparingTo("100.50");
        assertThat(outgoing.id()).isEqualTo(record.value().transferId()); // the event points at this row

        PageResponse<TransferHistoryResponse> targetHistory =
                get("/api/v1/accounts/2/transfers", 2, new ParameterizedTypeReference<>() {});
        assertThat(targetHistory.totalElements()).isEqualTo(1);
        TransferHistoryResponse incoming = targetHistory.content().getFirst();
        assertThat(incoming.direction()).isEqualTo(TransferDirection.INCOMING);
        assertThat(incoming.counterpartyAccountNumber()).isEqualTo(SOURCE_ACCOUNT_NUMBER);
        assertThat(incoming.amount()).isEqualByComparingTo("100.50");
    }
}
