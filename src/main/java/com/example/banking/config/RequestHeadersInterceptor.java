package com.example.banking.config;

import com.example.banking.exception.ForbiddenException;
import com.example.banking.exception.MissingCorrelationIdException;
import com.example.banking.exception.UnauthorizedException;
import com.example.banking.security.JwtTokenValidator;
import com.example.banking.security.TokenClaims;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.NonNull;
import org.springframework.http.HttpHeaders;
import org.springframework.util.StringUtils;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

import java.util.Map;

/**
 * Runs before every controller: authenticates the JWT, authorizes access to the path's account id,
 * and rejects requests without the required correlation header.
 * Exceptions thrown here are rendered by GlobalExceptionHandler, like those from a controller.
 */
public class RequestHeadersInterceptor implements HandlerInterceptor {

    public static final String CORRELATION_ID = "X-Correlation-Id";
    public static final String AUTHENTICATED_ACCOUNT_ID = "authenticatedAccountId";
    private static final String BEARER_PREFIX = "Bearer ";

    private final JwtTokenValidator tokenValidator;

    public RequestHeadersInterceptor(JwtTokenValidator tokenValidator) {
        this.tokenValidator = tokenValidator;
    }

    /** The request's correlation id, or null if the header is missing or blank. */
    public static String correlationIdOf(HttpServletRequest request) {
        String value = request.getHeader(CORRELATION_ID);
        return StringUtils.hasText(value) ? value : null;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, @NonNull HttpServletResponse response, @NonNull Object handler) {

        String authorization = request.getHeader(HttpHeaders.AUTHORIZATION);

        if (!StringUtils.hasText(authorization) || !authorization.startsWith(BEARER_PREFIX)) {
            throw new UnauthorizedException();
        }

        String token = authorization.substring(BEARER_PREFIX.length());
        if (!StringUtils.hasText(token)) {
            throw new UnauthorizedException();
        }

        TokenClaims claims = tokenValidator.validate(token);
        request.setAttribute(AUTHENTICATED_ACCOUNT_ID, claims.accountId());
        authorizeAccountAccess(request, claims.accountId(), handler);

        String correlationId = correlationIdOf(request);
        if (correlationId != null) {
            response.setHeader(CORRELATION_ID, correlationId);
        }

        if (!StringUtils.hasText(correlationId)) {
            throw new MissingCorrelationIdException();
        }

        return true;
    }

    /**
     * Endpoints using {@code /{accountId}/...} must be accessed with a token for that same account.
     * Malformed or non-positive ids are left to the controller's parameter validation (400).
     */
    private static void authorizeAccountAccess(HttpServletRequest request, long tokenAccountId, Object handler) {
        if (!(handler instanceof HandlerMethod)) {
            return;
        }
        Object attribute = request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
        if (!(attribute instanceof Map<?, ?> pathVariables)) {
            return;
        }
        Object rawAccountId = pathVariables.get("accountId");
        if (rawAccountId == null) {
            return;
        }
        try {
            long pathAccountId = Long.parseLong(rawAccountId.toString());
            if (pathAccountId > 0 && pathAccountId != tokenAccountId) {
                throw new ForbiddenException(tokenAccountId, pathAccountId);
            }
        } catch (NumberFormatException ignored) {
            // The controller reports a non-numeric path variable as 400.
        }
    }
}
