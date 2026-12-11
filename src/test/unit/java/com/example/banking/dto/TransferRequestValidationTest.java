package com.example.banking.dto;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.math.BigDecimal;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class TransferRequestValidationTest {

    private static ValidatorFactory factory;
    private static Validator validator;

    @BeforeAll
    static void setUp() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void tearDown() {
        factory.close();
    }

    private static Set<String> violatedProperties(TransferRequest request) {
        return validator.validate(request).stream()
                .map(ConstraintViolation::getPropertyPath)
                .map(Object::toString)
                .collect(Collectors.toSet());
    }

    @Test
    void validate_validRequest_hasNoViolations() {
        // when & then
        assertThat(violatedProperties(new TransferRequest(1L, 2L, new BigDecimal("100"))))
                .isEmpty();
    }

    @Test
    void validate_sameSourceAndTarget_isRejected() {
        // when & then
        assertThat(violatedProperties(new TransferRequest(1L, 1L, new BigDecimal("100"))))
                .containsExactlyInAnyOrder("differentAccounts");
    }

    @Test
    void validate_nonPositiveIds_areRejected() {
        // when & then
        assertThat(violatedProperties(new TransferRequest(0L, -3L, new BigDecimal("100"))))
                .containsExactlyInAnyOrder("sourceId", "targetId");
    }

    @Test
    void validate_nonPositiveAmount_isRejected() {
        // when & then
        assertThat(violatedProperties(new TransferRequest(1L, 2L, BigDecimal.ZERO)))
                .containsExactlyInAnyOrder("amount");
        assertThat(violatedProperties(new TransferRequest(1L, 2L, new BigDecimal("-0.01"))))
                .containsExactlyInAnyOrder("amount");
    }

    @ParameterizedTest
    @ValueSource(strings = {"100.5", "100.50", "0.01", "999999999999999.99"})
    void validate_amountWithinDigitLimits_isAccepted(String amount) {
        // when & then
        assertThat(violatedProperties(new TransferRequest(1L, 2L, new BigDecimal(amount))))
                .isEmpty();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "100.555", // 3 decimal places
                "100.500", // scale 3, even though numerically 2 places
                "0.001", // 3 decimal places
                "1000000000000000.00" // 16 integer digits
            })
    void validate_amountOutsideDigitLimits_isRejected(String amount) {
        // when & then
        assertThat(violatedProperties(new TransferRequest(1L, 2L, new BigDecimal(amount))))
                .containsExactlyInAnyOrder("amount");
    }

    @Test
    void validate_nullFields_areRejectedWithoutSameAccountViolation() {
        // when & then
        assertThat(violatedProperties(new TransferRequest(null, null, null)))
                .containsExactlyInAnyOrder("sourceId", "targetId", "amount");
    }
}
