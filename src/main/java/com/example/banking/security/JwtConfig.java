package com.example.banking.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.security.converter.RsaKeyConverters;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.*;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.io.InputStream;
import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.util.Base64;

import static java.util.Locale.ROOT;
import static org.springframework.security.oauth2.jose.jws.MacAlgorithm.HS256;
import static org.springframework.security.oauth2.jose.jws.SignatureAlgorithm.RS256;
import static org.springframework.security.oauth2.jwt.JwtValidators.createDefaultWithValidators;
import static org.springframework.security.oauth2.jwt.NimbusJwtDecoder.withPublicKey;
import static org.springframework.security.oauth2.jwt.NimbusJwtDecoder.withSecretKey;
import static org.springframework.util.StringUtils.hasText;

@Configuration
public class JwtConfig {

    @Bean
    public JwtDecoder jwtDecoder(
            @Value("${app.security.jwt.algorithm}") String algorithm,
            @Value("${app.security.jwt.hmac-secret:}") String hmacSecret,
            @Value("${app.security.jwt.rsa-public-key:}") String rsaPublicKey,
            Clock clock,
            ResourceLoader resourceLoader) {

        return switch (normalizeAlgorithm(algorithm)) {
            case "HS256" -> {
                if (!hasText(hmacSecret)) {
                    throw new IllegalStateException("JWT_HMAC_SECRET is required for HS256");
                }
                yield withValidator(
                        withSecretKey(hmacKey(hmacSecret))
                                .macAlgorithm(HS256)
                                .build(),
                        clock);
            }
            case "RS256" -> {
                if (!hasText(rsaPublicKey)) {
                    throw new IllegalStateException("JWT_RSA_PUBLIC_KEY is required for RS256");
                }
                yield withValidator(
                        withPublicKey(loadRsaPublicKey(resourceLoader.getResource(rsaPublicKey)))
                                .signatureAlgorithm(RS256)
                                .build(),
                        clock);
            }
            default -> throw new IllegalStateException("Unsupported JWT algorithm: " + algorithm);
        };
    }

    private static String normalizeAlgorithm(String algorithm) {
        var normalized = algorithm == null ? "" : algorithm.trim().toUpperCase(ROOT);
        if (!normalized.equals("HS256") && !normalized.equals("RS256")) {
            throw new IllegalStateException("JWT_ALGORITHM must be HS256 or RS256, got: " + algorithm);
        }
        return normalized;
    }

    private static SecretKey hmacKey(String base64Secret) {
        byte[] secret;
        try {
            secret = Base64.getDecoder().decode(base64Secret);
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException("JWT_HMAC_SECRET must be valid Base64", ex);
        }
        if (secret.length < 32) {
            throw new IllegalStateException("JWT_HMAC_SECRET must be at least 32 bytes");
        }
        return new SecretKeySpec(secret, "HmacSHA256");
    }

    private static RSAPublicKey loadRsaPublicKey(Resource resource) {
        try (InputStream input = resource.getInputStream()) {
            RSAPublicKey key = RsaKeyConverters.x509().convert(input);
            if (key == null || key.getModulus().bitLength() < 2048) {
                throw new IllegalStateException("JWT_RSA_PUBLIC_KEY must be an RSA public key of at least 2048 bits");
            }
            return key;
        } catch (IOException | IllegalArgumentException ex) {
            throw new IllegalStateException("Cannot load JWT_RSA_PUBLIC_KEY", ex);
        }
    }

    private static JwtDecoder withValidator(NimbusJwtDecoder decoder, Clock clock) {
        JwtTimestampValidator timestamp = new JwtTimestampValidator();
        timestamp.setClock(clock);
        timestamp.setAllowEmptyExpiryClaim(false);

        OAuth2TokenValidator<Jwt> accountId = new JwtClaimValidator<Object>("accountId",
                value -> value instanceof Number number && number.longValue() > 0);

        decoder.setJwtValidator(createDefaultWithValidators(timestamp, accountId));
        return decoder;
    }
}
