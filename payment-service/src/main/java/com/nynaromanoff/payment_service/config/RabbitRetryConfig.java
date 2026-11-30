package com.nynaromanoff.payment_service.config;

import com.nynaromanoff.payment_service.exception.PermanentPaymentException;
import com.nynaromanoff.payment_service.exception.TransientPaymentException;

import org.springframework.boot.amqp.autoconfigure.RabbitListenerRetrySettingsCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RabbitRetryConfig {

    @Bean
    public RabbitListenerRetrySettingsCustomizer paymentRetrySettingsCustomizer() {
        return retrySettings -> retrySettings.setExceptionPredicate(
                RabbitRetryConfig::isRetryable
        );
    }

    private static boolean isRetryable(Throwable exception) {

        Throwable current = exception;

        boolean transientFailure = false;

        while (current != null) {

            if (current instanceof PermanentPaymentException) {
                return false;
            }

            if (current instanceof TransientPaymentException) {
                transientFailure = true;
            }

            current = current.getCause();
        }

        return transientFailure;
    }
}
