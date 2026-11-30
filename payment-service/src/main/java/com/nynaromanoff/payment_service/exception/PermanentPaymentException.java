package com.nynaromanoff.payment_service.exception;

public class PermanentPaymentException extends RuntimeException {

    public PermanentPaymentException(String message, Throwable cause) {
        super(message, cause);
    }

    public PermanentPaymentException(String message) {
        super(message);
    }
}