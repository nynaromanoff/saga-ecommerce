package com.nynaromanoff.payment_service.exception;

public class TransientPaymentException extends RuntimeException {

    public TransientPaymentException(String message, Throwable cause) {
        super(message, cause);
    }
}