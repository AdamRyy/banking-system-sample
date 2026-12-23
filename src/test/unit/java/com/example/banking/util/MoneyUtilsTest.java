package com.example.banking.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class MoneyUtilsTest {

    @Test
    void shouldReturnZeroWithTwoDecimalPlacesWhenValueIsNull() {
        // when & then
        assertThat(MoneyUtils.normalize(null)).isEqualTo(new BigDecimal("0.00"));
    }

    @Test
    void shouldAddMissingDecimalPlacesWhenValueHasFewer() {
        // when & then
        assertThat(MoneyUtils.normalize(new BigDecimal("100"))).isEqualTo(new BigDecimal("100.00"));
    }

    @Test
    void shouldRoundHalfEvenWhenValueHasMoreDecimalPlaces() {
        // when & then
        assertThat(MoneyUtils.normalize(new BigDecimal("9999.995"))).isEqualTo(new BigDecimal("10000.00"));
        assertThat(MoneyUtils.normalize(new BigDecimal("0.125"))).isEqualTo(new BigDecimal("0.12"));
    }
}
