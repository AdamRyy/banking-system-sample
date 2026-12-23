package com.example.banking.controller;

import static com.example.banking.controller.TestHeaders.withRsaHeaders;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** RS256 wiring only: the token rules are tested in JwtConfigTest (ADR 0014). */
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
    void shouldAcceptRequestWhenRsaTokenIsValid() throws Exception {
        // given
        when(accountService.getLimits(1L)).thenReturn(new Limits());

        // when & then
        mockMvc.perform(withRsaHeaders(get(URL), 1)).andExpect(status().isOk());
    }
}
