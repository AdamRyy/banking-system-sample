package com.example.banking;

import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.JwsAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.function.Consumer;

import static java.time.Instant.parse;
import static org.springframework.security.oauth2.jose.jws.MacAlgorithm.HS256;
import static org.springframework.security.oauth2.jose.jws.SignatureAlgorithm.RS256;
import static org.springframework.security.oauth2.jwt.JwtValidators.createDefaultWithValidators;
import static org.springframework.security.oauth2.jwt.NimbusJwtEncoder.withKeyPair;
import static org.springframework.security.oauth2.jwt.NimbusJwtEncoder.withSecretKey;

/**
 * Signed tokens for tests. The RSA key pair is generated in memory, so no private key is committed.
 */
public final class JwtTestSupport {

    public static final String HMAC_SECRET = "nL6zyAR9gQKTxhtSgnil5FvLBfTxNTCDMAo7pJmWxYg=";
    public static final String OTHER_HMAC_SECRET = "JnoMH7LiHf/nWMc8d4Yx5APswgaK9g+Ht8MKILbf4Oc=";
    public static final String HMAC_SECRET_PROPERTY = "app.security.jwt.hmac-secret=" + HMAC_SECRET;

    private static final Instant VALID_FROM = parse("2020-01-01T00:00:00Z");
    private static final Instant VALID_UNTIL = parse("2099-01-01T00:00:00Z");
    private static final Instant EXPIRED_AT = parse("2020-01-01T00:00:00Z");

    private static final KeyPair RSA_KEYS = generateRsaKeyPair();
    private static final KeyPair OTHER_RSA_KEYS = generateRsaKeyPair();

    private static final JwtEncoder HS256_ENCODER = withSecretKey(hmacKey(HMAC_SECRET))
            .algorithm(HS256)
            .build();
    private static final JwtEncoder OTHER_HS256_ENCODER = withSecretKey(hmacKey(OTHER_HMAC_SECRET))
            .algorithm(HS256)
            .build();
    private static final JwtEncoder RS256_ENCODER = withKeyPair((RSAPublicKey) RSA_KEYS.getPublic(), (RSAPrivateKey) RSA_KEYS.getPrivate())
            .algorithm(RS256)
            .build();
    private static final JwtEncoder OTHER_RS256_ENCODER = withKeyPair((RSAPublicKey) OTHER_RSA_KEYS.getPublic(), (RSAPrivateKey) OTHER_RSA_KEYS.getPrivate())
            .algorithm(RS256)
            .build();

    private JwtTestSupport() {
    }

    public static String tokenFor(long accountId) {
        return encode(HS256_ENCODER, HS256,
                claims -> claims.claim("accountId", accountId)
                        .issuedAt(VALID_FROM)
                        .expiresAt(VALID_UNTIL));
    }

    public static String expiredTokenFor(long accountId) {
        return encode(HS256_ENCODER, HS256,
                claims -> claims.claim("accountId", accountId)
                        .issuedAt(VALID_FROM.minusSeconds(3600))
                        .expiresAt(EXPIRED_AT));
    }

    public static String tokenSignedWithOtherKey(long accountId) {
        return encode(OTHER_HS256_ENCODER, HS256,
                claims -> claims.claim("accountId", accountId)
                        .issuedAt(VALID_FROM)
                        .expiresAt(VALID_UNTIL));
    }

    public static String tokenWithAccountId(Object accountId) {
        return encode(HS256_ENCODER, HS256,
                claims -> claims.claim("accountId", accountId)
                        .issuedAt(VALID_FROM)
                        .expiresAt(VALID_UNTIL));
    }

    public static String tokenWithoutAccountId() {
        return encode(HS256_ENCODER, HS256,
                claims -> claims.issuedAt(VALID_FROM)
                        .expiresAt(VALID_UNTIL));
    }

    public static String tokenWithoutExpiration(long accountId) {
        return encode(HS256_ENCODER, HS256,
                claims -> claims.claim("accountId", accountId)
                        .issuedAt(VALID_FROM));
    }

    public static String rsaTokenFor(long accountId) {
        return encode(RS256_ENCODER, RS256,
                claims -> claims.claim("accountId", accountId)
                        .issuedAt(VALID_FROM)
                        .expiresAt(VALID_UNTIL));
    }

    public static String expiredRsaTokenFor(long accountId) {
        return encode(RS256_ENCODER, RS256,
                claims -> claims.claim("accountId", accountId)
                        .issuedAt(VALID_FROM.minusSeconds(3600))
                        .expiresAt(EXPIRED_AT));
    }

    public static String rsaTokenSignedWithOtherKey(long accountId) {
        return encode(OTHER_RS256_ENCODER, RS256,
                claims -> claims.claim("accountId", accountId)
                        .issuedAt(VALID_FROM)
                        .expiresAt(VALID_UNTIL));
    }

    public static SecretKey hmacKey() {
        return hmacKey(HMAC_SECRET);
    }

    public static RSAPublicKey rsaPublicKey() {
        return (RSAPublicKey) RSA_KEYS.getPublic();
    }

    public static OAuth2TokenValidator<Jwt> validator(Clock clock) {
        JwtTimestampValidator timestamp = new JwtTimestampValidator();
        timestamp.setClock(clock);
        timestamp.setAllowEmptyExpiryClaim(false);

        OAuth2TokenValidator<Jwt> accountId = new JwtClaimValidator<Object>("accountId",
                value -> value instanceof Number number && number.longValue() > 0);

        return createDefaultWithValidators(timestamp, accountId);
    }

    private static String encode(JwtEncoder encoder, JwsAlgorithm algorithm,
                                 Consumer<JwtClaimsSet.Builder> claims) {
        JwtClaimsSet.Builder builder = JwtClaimsSet.builder();
        claims.accept(builder);
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(algorithm).build(), builder.build()))
                .getTokenValue();
    }

    private static SecretKey hmacKey(String base64Secret) {
        return new SecretKeySpec(Base64.getDecoder().decode(base64Secret), "HmacSHA256");
    }

    private static KeyPair generateRsaKeyPair() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (Exception ex) {
            throw new IllegalStateException("Cannot generate test RSA keys", ex);
        }
    }
}
