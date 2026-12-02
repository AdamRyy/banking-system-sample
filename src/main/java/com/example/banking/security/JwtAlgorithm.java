package com.example.banking.security;

import java.util.Locale;

public enum JwtAlgorithm {

    HS256,
    RS256;

    public static JwtAlgorithm from(String value) {
        try {
            return valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (RuntimeException ex) {
            throw new IllegalStateException(
                    "app.security.jwt.algorithm must be HS256 or RS256, got: " + value, ex);
        }
    }
}
