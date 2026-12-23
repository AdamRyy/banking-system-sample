package com.example.banking.dto;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class TransferResponseTest {

    @Test
    void shouldNormalizeAmountAndCopyIdsAndSourceStateWhenCreatedFromRequest() {
        // given
        TransferRequest request = new TransferRequest(1L, 2L, new BigDecimal("100.5"));

        // when
        TransferResponse response =
                TransferResponse.from(request, new BigDecimal("4899.50"), new BigDecimal("9899.50"));

        // then
        assertThat(response)
                .isEqualTo(new TransferResponse(
                        1L, 2L, new BigDecimal("100.50"), new BigDecimal("4899.50"), new BigDecimal("9899.50")));
    }
}
