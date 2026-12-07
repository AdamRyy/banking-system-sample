package com.example.banking.exception;

public class UnauthorizedException extends RuntimeException {

    public static final String MESSAGE = "Missing or invalid bearer token";

    public UnauthorizedException() {
        super(MESSAGE);
    }
}
