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
    void shouldReturnCreatedWhenTransferRequestIsValid() throws Exception {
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
    void shouldReturnForbiddenWhenSourceAccountDoesNotMatchToken() throws Exception {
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
    void shouldReturnUnauthorizedWhenTransferRequestHasNoToken() throws Exception {
        // when & then
        mockMvc.perform(post(URL)
                        .header(TestHeaders.CORRELATION_ID_HEADER, TestHeaders.CORRELATION_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isUnauthorized());

        verify(transferService, never()).transfer(any());
    }

    @Test
    void shouldReturnUnprocessableContentWhenLimitIsExceeded() throws Exception {
        // given
        TransferLimitExceededException ex =
                new TransferLimitExceededException(1L, new BigDecimal("100.00"), new BigDecimal("50.00"));
        when(transferService.transfer(any(TransferRequest.class))).thenThrow(ex);

        // when & then
        expectError(postJson(VALID_BODY).andExpect(status().isUnprocessableContent()), "TRANSFER_LIMIT_EXCEEDED")
                .andExpect(jsonPath("$.message").value(ex.getMessage()));
    }

    @Test
    void shouldReturnUnprocessableContentWhenFundsAreInsufficient() throws Exception {
        // given
        InsufficientFundsException ex =
                new InsufficientFundsException(1L, new BigDecimal("100.00"), new BigDecimal("50.00"));
        when(transferService.transfer(any(TransferRequest.class))).thenThrow(ex);

        // when & then
        expectError(postJson(VALID_BODY).andExpect(status().isUnprocessableContent()), "INSUFFICIENT_FUNDS")
                .andExpect(jsonPath("$.message").value(ex.getMessage()));
    }

    @Test
    void shouldReturnConflictWhenConcurrentModificationOccurs() throws Exception {
        // given
        when(transferService.transfer(any(TransferRequest.class)))
                .thenThrow(new ObjectOptimisticLockingFailureException(Account.class, 1L));

        // when & then
        expectError(postJson(VALID_BODY).andExpect(status().isConflict()), "CONCURRENT_MODIFICATION")
                .andExpect(jsonPath("$.message").value("Account was modified by another request, please retry"));
    }

    @Test
    void shouldReturnNotFoundWhenSourceAccountIsUnknown() throws Exception {
        // given
        when(transferService.transfer(any(TransferRequest.class))).thenThrow(new AccountNotFoundException(1L));

        // when & then
        expectError(postJson(VALID_BODY).andExpect(status().isNotFound()), "ACCOUNT_NOT_FOUND");
    }

    // One case per kind of input error. The rules and their boundaries are in TransferRequestValidationTest (ADR 0014).
    @Test
    void shouldReturnBadRequestWhenFieldIsMissing() throws Exception {
        // when & then
        expectError(postJson("{\"sourceId\":1,\"targetId\":2}").andExpect(status().isBadRequest()), "VALIDATION_FAILED")
                .andExpect(jsonPath("$.message").value("amount: must not be null"));

        verify(transferService, never()).transfer(any());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{\"sourceId\":1,\"targetId\":2,\"amount\":\"abc\"}", // not a number
                "{\"sourceId\":\"one\",\"targetId\":2,\"amount\":100}" // not an id
            })
    void shouldReturnBadRequestWhenFieldHasWrongType(String body) throws Exception {
        // when & then
        expectError(postJson(body).andExpect(status().isBadRequest()), "MALFORMED_REQUEST");

        verify(transferService, never()).transfer(any());
    }

    @Test
    void shouldNameBrokenRuleInMessageWhenFieldIsInvalid() throws Exception {
        // when & then
        expectError(
                        postJson("{\"sourceId\":1,\"targetId\":1,\"amount\":100}")
                                .andExpect(status().isBadRequest()),
                        "VALIDATION_FAILED")
                .andExpect(jsonPath("$.message").value("differentAccounts: sourceId and targetId must be different"));
    }

    @Test
    void shouldListFieldsSortedByNameInMessageWhenSeveralFieldsAreInvalid() throws Exception {
        // when & then
        expectError(
                        postJson("{\"sourceId\":0,\"targetId\":2,\"amount\":0}").andExpect(status().isBadRequest()),
                        "VALIDATION_FAILED")
                .andExpect(jsonPath("$.message")
                        .value("amount: must be greater than 0; sourceId: must be greater than 0"));
    }

    @Test
    void shouldKeepMessageInEnglishWhenClientLocaleIsNotEnglish() throws Exception {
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
    void shouldReturnBadRequestWhenJsonIsMalformed() throws Exception {
        // when & then
        expectError(postJson("{\"sourceId\":1,\"targetId\":").andExpect(status().isBadRequest()), "MALFORMED_REQUEST");

        verify(transferService, never()).transfer(any());
    }

    @Test
    void shouldReturnMethodNotAllowedWhenHttpMethodIsWrong() throws Exception {
        // when & then
        expectError(
                mockMvc.perform(withValidHeaders(get(URL))).andExpect(status().isMethodNotAllowed()),
                "METHOD_NOT_ALLOWED");
    }

    @Test
    void shouldReturnUnsupportedMediaTypeWhenContentTypeIsNotJson() throws Exception {
        // when & then
        expectError(
                mockMvc.perform(withValidHeaders(post(URL))
                                .contentType(MediaType.TEXT_PLAIN)
                                .content("hello"))
                        .andExpect(status().isUnsupportedMediaType()),
                "UNSUPPORTED_MEDIA_TYPE");
    }
}
