package com.example.banking.dto;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.banking.exception.ErrorCode;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.json.JsonMapper;

class ErrorResponseTest {

    private static final Instant NOW = Instant.parse("2026-11-04T08:00:00Z");

    private final JsonMapper mapper = JsonMapper.builder().build();

    @Test
    void shouldSetTimestampWithoutCorrelationIdWhenCreatedFromCodeAndMessage() {
        // when
        ErrorResponse response = ErrorResponse.of(ErrorCode.INSUFFICIENT_FUNDS, "no money", null, NOW);

        // then
        assertThat(response.code()).isEqualTo("INSUFFICIENT_FUNDS");
        assertThat(response.message()).isEqualTo("no money");
        assertThat(response.timestamp()).isEqualTo(NOW);
        assertThat(response.correlationId()).isNull();
    }

    @Test
    void shouldCarryCorrelationIdWhenCorrelationIdIsGiven() {
        // when & then
        assertThat(ErrorResponse.of(ErrorCode.NOT_FOUND, "x", "abc-123", NOW).correlationId())
                .isEqualTo("abc-123");
    }

    @Test
    void shouldUseStatusNameAsCodeWhenCreatedFromHttpStatus() {
        // when & then
        assertThat(ErrorResponse.of(HttpStatus.NOT_ACCEPTABLE, "x", null, NOW).code())
                .isEqualTo("NOT_ACCEPTABLE");
    }

    @Test
    void shouldHideDetailsWhenStatusIsServerError() {
        // when
        ErrorResponse response = ErrorResponse.forStatus(HttpStatus.SERVICE_UNAVAILABLE, null, NOW);

        // then
        assertThat(response.code()).isEqualTo("INTERNAL_ERROR");
        assertThat(response.message()).isEqualTo("An unexpected error occurred");
        assertThat(response.timestamp()).isEqualTo(NOW);
    }

    @Test
    void shouldWriteIsoUtcWhenSerializingTimestamp() {
        // when
        String json = mapper.writeValueAsString(ErrorResponse.of(ErrorCode.NOT_FOUND, "x", null, NOW));

        // then
        assertThat(json).contains("\"timestamp\":\"2026-11-04T08:00:00Z\"");
    }

    @Test
    void shouldOmitCorrelationIdWhenSerializingNullCorrelationId() {
        // when
        String json = mapper.writeValueAsString(ErrorResponse.of(ErrorCode.NOT_FOUND, "x", null, NOW));

        // then
        assertThat(json).doesNotContain("X-Correlation-Id", "correlationId");
    }

    @Test
    void shouldUseHeaderStyleKeyWhenSerializingCorrelationId() {
        // when
        String json = mapper.writeValueAsString(new ErrorResponse("NOT_FOUND", "x", NOW, "abc-123"));

        // then
        assertThat(json).contains("\"X-Correlation-Id\":\"abc-123\"").doesNotContain("correlationId");
    }
}
