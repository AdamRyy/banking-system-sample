package com.example.banking.exception;

/**
 * Base type for transfers that are well-formed but refused by business rules.
 * Its subclasses are mapped to 422 by GlobalExceptionHandler, each with its own ErrorCode.
 */
public abstract class TransferRejectedException extends RuntimeException {

    protected TransferRejectedException(String message) {
        super(message);
    }
}
