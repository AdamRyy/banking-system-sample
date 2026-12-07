package com.example.banking.controller;

import com.example.banking.JwtTestSupport;
import com.example.banking.config.WebConfig;
import com.example.banking.model.Limits;
import com.example.banking.security.SecurityConfig;
import com.example.banking.security.TestSecurityConfig;
import com.example.banking.service.AccountService;
import com.example.banking.service.TransferHistoryService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static com.example.banking.controller.TestHeaders.CORRELATION_ID;
import static com.example.banking.controller.TestHeaders.CORRELATION_ID_HEADER;
import static com.example.banking.controller.TestHeaders.VALID_AUTHORIZATION;
import static com.example.banking.controller.TestHeaders.withValidHeaders;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AccountController.class)
@Import({WebConfig.class, FixedClockConfig.class, SecurityConfig.class, TestSecurityConfig.class})
class RequestHeadersInterceptorTest {

    private static final String URL = "/api/v1/accounts/1/limits";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AccountService accountService;

    @MockitoBean   // not used here, but AccountController needs it to start
    private TransferHistoryService transferHistoryService;

    @Test
    void request_validHeaders_passesAndEchoesCorrelationId() throws Exception {
        // given
        when(accountService.getLimits(1L)).thenReturn(new Limits());

        // when & then
        mockMvc.perform(withValidHeaders(get(URL)))
                .andExpect(status().isOk())
                .andExpect(header().string(CORRELATION_ID_HEADER, CORRELATION_ID));
    }

    @Test
    void request_missingAuthorization_returnsUnauthorizedWithChallengeAndCorrelationId() throws Exception {
        // when & then
        mockMvc.perform(get(URL).header(CORRELATION_ID_HEADER, CORRELATION_ID))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$['X-Correlation-Id']").value(CORRELATION_ID));

        verify(accountService, never()).getLimits(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"Bearer wrong-token", "Basic token-123", "token-123", "Bearer ", "Bearer token-1234"})
    void request_invalidAuthorization_returnsUnauthorized(String authorization) throws Exception {
        // when & then
        mockMvc.perform(get(URL)
                        .header(HttpHeaders.AUTHORIZATION, authorization)
                        .header(CORRELATION_ID_HEADER, CORRELATION_ID))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        verify(accountService, never()).getLimits(any());
    }

    @Test
    void request_expiredToken_returnsUnauthorized() throws Exception {
        // when & then
        mockMvc.perform(get(URL)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + JwtTestSupport.expiredTokenFor(1))
                        .header(CORRELATION_ID_HEADER, CORRELATION_ID))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        verify(accountService, never()).getLimits(any());
    }

    @Test
    void request_tokenSignedWithAnotherKey_returnsUnauthorized() throws Exception {
        // when & then
        mockMvc.perform(get(URL)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + JwtTestSupport.tokenSignedWithOtherKey(1))
                        .header(CORRELATION_ID_HEADER, CORRELATION_ID))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        verify(accountService, never()).getLimits(any());
    }

    @Test
    void request_tokenWithoutAccountId_returnsUnauthorized() throws Exception {
        // when & then
        mockMvc.perform(get(URL)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + JwtTestSupport.tokenWithoutAccountId())
                        .header(CORRELATION_ID_HEADER, CORRELATION_ID))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        verify(accountService, never()).getLimits(any());
    }

    @Test
    void request_tokenWithoutExpiration_returnsUnauthorized() throws Exception {
        // when & then
        mockMvc.perform(get(URL)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + JwtTestSupport.tokenWithoutExpiration(1))
                        .header(CORRELATION_ID_HEADER, CORRELATION_ID))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        verify(accountService, never()).getLimits(any());
    }

    @Test
    void request_tokenForAnotherAccount_returnsForbidden() throws Exception {
        // when & then
        mockMvc.perform(withValidHeaders(get(URL), 2))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.message").value("Token for account 2 cannot access account 1"));

        verify(accountService, never()).getLimits(any());
    }

    @Test
    void request_missingCorrelationId_returnsBadRequestWithoutCorrelationIdInBody() throws Exception {
        // when & then
        mockMvc.perform(get(URL).header(HttpHeaders.AUTHORIZATION, VALID_AUTHORIZATION))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MISSING_CORRELATION_ID"))
                .andExpect(jsonPath("$['X-Correlation-Id']").doesNotExist());

        verify(accountService, never()).getLimits(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   "})
    void request_blankCorrelationId_returnsBadRequest(String correlationId) throws Exception {
        // when & then
        mockMvc.perform(get(URL)
                        .header(HttpHeaders.AUTHORIZATION, VALID_AUTHORIZATION)
                        .header(CORRELATION_ID_HEADER, correlationId))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MISSING_CORRELATION_ID"));

        verify(accountService, never()).getLimits(any());
    }
}
