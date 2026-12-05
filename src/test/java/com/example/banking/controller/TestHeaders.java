package com.example.banking.controller;

import com.example.banking.JwtTestSupport;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** The headers every request needs to get past RequestHeadersInterceptor. */
final class TestHeaders {

    static final String CORRELATION_ID_HEADER = "X-Correlation-Id";
    static final String CORRELATION_ID = "test-correlation-id";
    static final String VALID_AUTHORIZATION = "Bearer " + JwtTestSupport.tokenFor(1);

    private TestHeaders() {
    }

    static MockHttpServletRequestBuilder withValidHeaders(MockHttpServletRequestBuilder request) {
        return withValidHeaders(request, 1);
    }

    static MockHttpServletRequestBuilder withValidHeaders(MockHttpServletRequestBuilder request, long accountId) {
        return request
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + JwtTestSupport.tokenFor(accountId))
                .header(CORRELATION_ID_HEADER, CORRELATION_ID);
    }

    static MockHttpServletRequestBuilder withRsaHeaders(MockHttpServletRequestBuilder request, long accountId) {
        return request
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + JwtTestSupport.rsaTokenFor(accountId))
                .header(CORRELATION_ID_HEADER, CORRELATION_ID);
    }
}
