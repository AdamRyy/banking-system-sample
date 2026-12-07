package com.example.banking.controller;

import static com.example.banking.controller.AccountControllerTest.expectError;
import static com.example.banking.controller.TestHeaders.withValidHeaders;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.banking.config.WebConfig;
import com.example.banking.dto.TransferRequest;
import com.example.banking.dto.TransferResponse;
import com.example.banking.exception.AccountNotFoundException;
import com.example.banking.exception.InsufficientFundsException;
import com.example.banking.exception.TransferLimitExceededException;
import com.example.banking.model.Account;
import com.example.banking.security.SecurityConfig;
import com.example.banking.security.TestSecurityConfig;
import com.example.banking.service.TransferService;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@WebMvcTest(TransferController.class)
@Import({WebConfig.class, FixedClockConfig.class, SecurityConfig.class, TestSecurityConfig.class})
class TransferControllerTest {

    private static final String URL = "/api/v1/transfers";
    private static final String VALID_BODY = "{\"sourceId\":1,\"targetId\":2,\"amount\":100}";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private TransferService transferService;

    private ResultActions postJson(String body) throws Exception {
        return mockMvc.perform(withValidHeaders(post(URL))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    @Test
    void create_validRequest_returnsCreated() throws Exception {
        // given
        when(transferService.transfer(any(TransferRequest.class)))
                .thenReturn(new TransferResponse(
                        1L, 2L, new BigDecimal("100.00"), new BigDecimal("4900.00"), new BigDecimal("9900.00")));

        // when & then
        postJson(VALID_BODY)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.sourceId").value(1))
                .andExpect(jsonPath("$.targetId").value(2))
                .andExpect(jsonPath("$.amount").value(100.00))
                .andExpect(jsonPath("$.accBalance").value(4900.00))
                .andExpect(jsonPath("$.remainingLimit").value(9900.00));
    }

    @Test
    void create_sourceNotMatchingToken_returnsForbidden() throws Exception {
        // when & then
        expectError(
                        mockMvc.perform(withValidHeaders(post(URL), 2)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(VALID_BODY))
                                .andExpect(status().isForbidden()),
                        "FORBIDDEN")
                .andExpect(jsonPath("$.message").value("Token for account 2 cannot access account 1"));

        verify(transferService, never()).transfer(any());
    }

    @Test
    void create_limitExceeded_returnsUnprocessableContent() throws Exception {
        // given
        TransferLimitExceededException ex =
                new TransferLimitExceededException(1L, new BigDecimal("100.00"), new BigDecimal("50.00"));
        when(transferService.transfer(any(TransferRequest.class))).thenThrow(ex);

        // when & then
        expectError(postJson(VALID_BODY).andExpect(status().isUnprocessableContent()), "TRANSFER_LIMIT_EXCEEDED")
                .andExpect(jsonPath("$.message").value(ex.getMessage()));
    }

    @Test
    void create_insufficientFunds_returnsUnprocessableContent() throws Exception {
        // given
        InsufficientFundsException ex =
                new InsufficientFundsException(1L, new BigDecimal("100.00"), new BigDecimal("50.00"));
        when(transferService.transfer(any(TransferRequest.class))).thenThrow(ex);

        // when & then
        expectError(postJson(VALID_BODY).andExpect(status().isUnprocessableContent()), "INSUFFICIENT_FUNDS")
                .andExpect(jsonPath("$.message").value(ex.getMessage()));
    }

    @Test
    void create_concurrentModification_returnsConflict() throws Exception {
        // given
        when(transferService.transfer(any(TransferRequest.class)))
                .thenThrow(new ObjectOptimisticLockingFailureException(Account.class, 1L));

        // when & then
        expectError(postJson(VALID_BODY).andExpect(status().isConflict()), "CONCURRENT_MODIFICATION")
                .andExpect(jsonPath("$.message").value("Account was modified by another request, please retry"));
    }

    @Test
    void create_unknownSourceAccount_returnsNotFound() throws Exception {
        // given
        when(transferService.transfer(any(TransferRequest.class))).thenThrow(new AccountNotFoundException(1L));

        // when & then
        expectError(postJson(VALID_BODY).andExpect(status().isNotFound()), "ACCOUNT_NOT_FOUND");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{\"sourceId\":1,\"targetId\":1,\"amount\":100}", // same account
                "{\"sourceId\":0,\"targetId\":2,\"amount\":100}", // zero id
                "{\"sourceId\":-1,\"targetId\":2,\"amount\":100}", // negative id
                "{\"sourceId\":1,\"amount\":100}", // missing targetId
                "{\"sourceId\":1,\"targetId\":2,\"amount\":0}", // zero amount
                "{\"sourceId\":1,\"targetId\":2,\"amount\":-10.50}", // negative amount
                "{\"sourceId\":1,\"targetId\":2,\"amount\":100.555}", // more than 2 decimal places
                "{\"sourceId\":1,\"targetId\":2}" // missing amount
            })
    void create_invalidRequest_returnsBadRequest(String body) throws Exception {
        // when & then
        expectError(postJson(body).andExpect(status().isBadRequest()), "VALIDATION_FAILED");

        verify(transferService, never()).transfer(any());
    }

    @Test
    void create_invalidField_messageNamesTheBrokenRule() throws Exception {
        // when & then
        expectError(
                        postJson("{\"sourceId\":1,\"targetId\":1,\"amount\":100}")
                                .andExpect(status().isBadRequest()),
                        "VALIDATION_FAILED")
                .andExpect(jsonPath("$.message").value("differentAccounts: sourceId and targetId must be different"));
    }

    @Test
    void create_severalInvalidFields_messageListsThemSortedByName() throws Exception {
        // when & then
        expectError(
                        postJson("{\"sourceId\":0,\"targetId\":2,\"amount\":0}").andExpect(status().isBadRequest()),
                        "VALIDATION_FAILED")
                .andExpect(jsonPath("$.message")
                        .value("amount: must be greater than 0; sourceId: must be greater than 0"));
    }

    @Test
    void create_nonEnglishClientLocale_messageStaysEnglish() throws Exception {
        // when & then
        // spring.web.locale-resolver=fixed: Accept-Language must not switch Bean Validation's language.
        expectError(
                        mockMvc.perform(withValidHeaders(post(URL))
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .header(HttpHeaders.ACCEPT_LANGUAGE, "pl-PL")
                                        .content("{\"sourceId\":0,\"targetId\":2,\"amount\":0}"))
                                .andExpect(status().isBadRequest()),
                        "VALIDATION_FAILED")
                .andExpect(jsonPath("$.message")
                        .value("amount: must be greater than 0; sourceId: must be greater than 0"));
    }

    @Test
    void create_amountOutsideDigitLimits_messageExplainsLimits() throws Exception {
        // when & then
        expectError(
                        postJson("{\"sourceId\":1,\"targetId\":2,\"amount\":100.555}")
                                .andExpect(status().isBadRequest()),
                        "VALIDATION_FAILED")
                .andExpect(jsonPath("$.message").value("amount: must have max 15 integer digits and 2 decimal places"));
    }

    @Test
    void create_malformedJson_returnsBadRequest() throws Exception {
        // when & then
        expectError(postJson("{\"sourceId\":1,\"targetId\":").andExpect(status().isBadRequest()), "MALFORMED_REQUEST");

        verify(transferService, never()).transfer(any());
    }

    @Test
    void transfers_wrongHttpMethod_returnsMethodNotAllowed() throws Exception {
        // when & then
        expectError(
                mockMvc.perform(withValidHeaders(get(URL))).andExpect(status().isMethodNotAllowed()),
                "METHOD_NOT_ALLOWED");
    }

    @Test
    void create_nonJsonContentType_returnsUnsupportedMediaType() throws Exception {
        // when & then
        expectError(
                mockMvc.perform(withValidHeaders(post(URL))
                                .contentType(MediaType.TEXT_PLAIN)
                                .content("hello"))
                        .andExpect(status().isUnsupportedMediaType()),
                "UNSUPPORTED_MEDIA_TYPE");
    }
}
