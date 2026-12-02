package com.example.banking.security;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ResourceLoader;
import org.springframework.util.StringUtils;

import java.time.Clock;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Configuration
public class JwtConfig {

    @Bean
    public JwtTokenValidator jwtTokenValidator(
            @Value("${app.security.jwt.algorithm:HS256}") String algorithm,
            @Value("${app.security.jwt.hmac-secret:}") String hmacSecret,
            @Value("${app.security.jwt.rsa-public-key:}") String rsaPublicKey,
            Clock clock,
            ResourceLoader resourceLoader,
            @Qualifier("tokenValidationExecutor") Executor executor) {
        return switch (JwtAlgorithm.from(algorithm)) {
            case HS256 -> {
                if (!StringUtils.hasText(hmacSecret)) {
                    throw new IllegalStateException("app.security.jwt.hmac-secret is required for HS256");
                }
                yield JwtTokenValidator.symmetric(hmacSecret, clock, executor);
            }
            case RS256 -> {
                if (!StringUtils.hasText(rsaPublicKey)) {
                    throw new IllegalStateException("app.security.jwt.rsa-public-key is required for RS256");
                }
                yield JwtTokenValidator.asymmetric(
                        PemKeyLoader.loadRsaPublicKey(resourceLoader.getResource(rsaPublicKey)), clock, executor);
            }
        };
    }

    @Bean(destroyMethod = "close")
    public ExecutorService tokenValidationExecutor() {
        return Executors.newVirtualThreadPerTaskExecutor();
    }
}
