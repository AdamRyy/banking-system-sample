package com.example.banking.security;

import com.example.banking.TestJwt;
import com.example.banking.exception.UnauthorizedException;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

class JwtTokenValidatorTest {

    private static final Clock FIXED_CLOCK =
            Clock.fixed(Instant.parse("2026-11-04T08:00:00Z"), ZoneOffset.UTC);
    private static final Instant VALID_UNTIL = Instant.parse("2099-01-01T00:00:00Z");

    private final JwtTokenValidator hs256 =
            JwtTokenValidator.symmetric(TestJwt.HMAC_SECRET, FIXED_CLOCK, Runnable::run);
    private final JwtTokenValidator rs256 =
            JwtTokenValidator.asymmetric(TestJwt.rsaPublicKey(), FIXED_CLOCK, Runnable::run);

    // ---- HS256 --------------------------------------------------------------

    @Test
    void hs256AcceptsValidToken() {
        TokenClaims claims = hs256.validate(TestJwt.tokenFor(1));

        assertEquals(1, claims.accountId());
        assertEquals(VALID_UNTIL, claims.expiresAt());
    }

    @Test
    void hs256RejectsExpiredToken() {
        assertThrows(UnauthorizedException.class, () -> hs256.validate(TestJwt.expiredTokenFor(1)));
    }

    @Test
    void hs256RejectsTokenSignedWithAnotherKey() {
        assertThrows(UnauthorizedException.class, () -> hs256.validate(TestJwt.tokenSignedWithOtherKey(1)));
    }

    @Test
    void hs256RejectsMissingAccountId() {
        assertThrows(UnauthorizedException.class, () -> hs256.validate(TestJwt.tokenWithoutAccountId()));
    }

    @Test
    void hs256RejectsMissingExpiration() {
        assertThrows(UnauthorizedException.class, () -> hs256.validate(TestJwt.tokenWithoutExpiration(1)));
    }

    @Test
    void hs256RejectsNonPositiveOrNonNumericAccountId() {
        assertThrows(UnauthorizedException.class, () -> hs256.validate(TestJwt.tokenWithAccountId(0)));
        assertThrows(UnauthorizedException.class, () -> hs256.validate(TestJwt.tokenWithAccountId(-5)));
        assertThrows(UnauthorizedException.class, () -> hs256.validate(TestJwt.tokenWithAccountId("1")));
    }

    // ---- RS256 --------------------------------------------------------------

    @Test
    void rs256AcceptsValidToken() {
        TokenClaims claims = rs256.validate(TestJwt.rsaTokenFor(2));

        assertEquals(2, claims.accountId());
        assertEquals(VALID_UNTIL, claims.expiresAt());
    }

    @Test
    void rs256RejectsExpiredToken() {
        assertThrows(UnauthorizedException.class, () -> rs256.validate(TestJwt.expiredRsaTokenFor(2)));
    }

    @Test
    void rs256RejectsTokenSignedWithAnotherKey() {
        assertThrows(UnauthorizedException.class, () -> rs256.validate(TestJwt.rsaTokenSignedWithOtherKey(2)));
    }

    // ---- Cross-algorithm / malformed ---------------------------------------

    @Test
    void hs256RejectsRsaToken() {
        assertThrows(UnauthorizedException.class, () -> hs256.validate(TestJwt.rsaTokenFor(1)));
    }

    @Test
    void rs256RejectsHmacToken() {
        assertThrows(UnauthorizedException.class, () -> rs256.validate(TestJwt.tokenFor(1)));
    }

    @Test
    void rejectsBlankOrMalformedToken() {
        assertThrows(UnauthorizedException.class, () -> hs256.validate(""));
        assertThrows(UnauthorizedException.class, () -> hs256.validate("   "));
        assertThrows(UnauthorizedException.class, () -> hs256.validate("not-a-jwt"));
    }

    // ---- Async --------------------------------------------------------------

    @Test
    void asyncValidationReturnsClaimsForBothAlgorithms() throws Exception {
        assertEquals(1, hs256.validateAsync(TestJwt.tokenFor(1)).get(5, TimeUnit.SECONDS).accountId());
        assertEquals(2, rs256.validateAsync(TestJwt.rsaTokenFor(2)).get(5, TimeUnit.SECONDS).accountId());
    }

    @Test
    void asyncValidationCompletesExceptionallyForInvalidToken() {
        ExecutionException ex = assertThrows(ExecutionException.class,
                () -> hs256.validateAsync("not-a-jwt").get(5, TimeUnit.SECONDS));

        assertInstanceOf(UnauthorizedException.class, ex.getCause());
    }
}
