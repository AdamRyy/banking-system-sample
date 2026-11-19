package com.example.banking.security;

import com.example.banking.exception.UnauthorizedException;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.springframework.util.StringUtils;

import javax.crypto.SecretKey;
import java.security.PublicKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.util.Date;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/**
 * Verifies signed JWTs with one configured key. The parser is immutable and safe to share across threads.
 */
public final class JwtTokenValidator {

    private static final String ACCOUNT_ID_CLAIM = "accountId";

    private final JwtAlgorithm algorithm;
    private final JwtParser parser;
    private final Executor executor;

    private JwtTokenValidator(JwtAlgorithm algorithm, JwtParser parser, Executor executor) {
        this.algorithm = algorithm;
        this.parser = parser;
        this.executor = executor;
    }

    public static JwtTokenValidator symmetric(String base64Secret, Clock clock, Executor executor) {
        SecretKey key;
        try {
            key = Keys.hmacShaKeyFor(Decoders.BASE64.decode(base64Secret));
        } catch (RuntimeException ex) {
            throw new IllegalStateException(
                    "app.security.jwt.hmac-secret must be Base64-encoded and at least 256 bits", ex);
        }
        JwtParser parser = Jwts.parser()
                .verifyWith(key)
                .clock(() -> Date.from(clock.instant()))
                .build();
        return new JwtTokenValidator(JwtAlgorithm.HS256, parser, executor);
    }

    public static JwtTokenValidator asymmetric(PublicKey publicKey, Clock clock, Executor executor) {
        if (!(publicKey instanceof RSAPublicKey rsa) || rsa.getModulus().bitLength() < 2048) {
            throw new IllegalStateException("RSA public key must be at least 2048 bits");
        }
        JwtParser parser = Jwts.parser()
                .verifyWith(publicKey)
                .clock(() -> Date.from(clock.instant()))
                .build();
        return new JwtTokenValidator(JwtAlgorithm.RS256, parser, executor);
    }

    public TokenClaims validate(String token) {
        if (!StringUtils.hasText(token)) {
            throw new UnauthorizedException();
        }
        try {
            Jws<Claims> jws = parser.parseSignedClaims(token);
            // verifyWith() already rejects a key-type mismatch; this also pins the exact algorithm.
            if (!algorithm.name().equals(jws.getHeader().getAlgorithm())) {
                throw new UnauthorizedException();
            }

            Claims claims = jws.getPayload();
            Date expiration = claims.getExpiration();
            Object rawAccountId = claims.get(ACCOUNT_ID_CLAIM);

            if (expiration == null
                    || !(rawAccountId instanceof Number accountId)
                    || accountId.longValue() <= 0) {
                throw new UnauthorizedException();
            }
            return new TokenClaims(accountId.longValue(), expiration.toInstant());
        } catch (JwtException | IllegalArgumentException ex) {
            throw new UnauthorizedException();
        }
    }

    public CompletableFuture<TokenClaims> validateAsync(String token) {
        return CompletableFuture.supplyAsync(() -> validate(token), executor);
    }
}
