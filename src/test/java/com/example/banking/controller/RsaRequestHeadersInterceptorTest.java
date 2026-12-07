package com.example.banking.controller;

import com.example.banking.JwtTestSupport;
import com.example.banking.config.WebConfig;
import com.example.banking.model.Limits;
import com.example.banking.security.SecurityConfig;
import com.example.banking.security.TestRsaSecurityConfig;
import com.example.banking.service.AccountService;
import com.example.banking.service.TransferHistoryService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static com.example.banking.controller.TestHeaders.CORRELATION_ID_HEADER;
import static com.example.banking.controller.TestHeaders.withRsaHeaders;
import static com.example.banking.controller.TestHeaders.withValidHeaders;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AccountController.class)
@Import({WebConfig.class, FixedClockConfig.class, SecurityConfig.class, TestRsaSecurityConfig.class})
class RsaRequestHeadersInterceptorTest {

    private static final String URL = "/api/v1/accounts/1/limits";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AccountService accountService;

    @MockitoBean
    private TransferHistoryService transferHistoryService;

    @Test
    void request_validRsaToken_isAccepted() throws Exception {
        // given
        when(accountService.getLimits(1L)).thenReturn(new Limits());

        // when & then
        mockMvc.perform(withRsaHeaders(get(URL), 1))
                .andExpect(status().isOk());
    }

    @Test
    void request_hs256TokenWhenRs256Active_returnsUnauthorized() throws Exception {
        // when & then
        mockMvc.perform(withValidHeaders(get(URL)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        verify(accountService, never()).getLimits(any());
    }

    @Test
    void request_expiredRsaToken_returnsUnauthorized() throws Exception {
        // when & then
        mockMvc.perform(get(URL)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + JwtTestSupport.expiredRsaTokenFor(1))
                        .header(CORRELATION_ID_HEADER, "test-correlation-id"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        verify(accountService, never()).getLimits(any());
    }
}
