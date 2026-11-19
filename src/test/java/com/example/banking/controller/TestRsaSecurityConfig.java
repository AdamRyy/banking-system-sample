package com.example.banking.controller;

import com.example.banking.TestJwt;
import com.example.banking.security.JwtTokenValidator;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

import java.time.Clock;

@TestConfiguration
public class TestRsaSecurityConfig {

    @Bean
    public JwtTokenValidator jwtTokenValidator(Clock clock) {
        return JwtTokenValidator.asymmetric(TestJwt.rsaPublicKey(), clock, Runnable::run);
    }
}
