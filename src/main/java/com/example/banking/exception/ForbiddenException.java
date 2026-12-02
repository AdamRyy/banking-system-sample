package com.example.banking.exception;

public class ForbiddenException extends RuntimeException {

    public ForbiddenException(long tokenAccountId, long requestedAccountId) {
        super("Token for account %d cannot access account %d".formatted(tokenAccountId, requestedAccountId));
    }
}
