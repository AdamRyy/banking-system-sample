package com.example.banking.security;

import java.time.Instant;

public record TokenClaims(long accountId, Instant expiresAt) {
}
