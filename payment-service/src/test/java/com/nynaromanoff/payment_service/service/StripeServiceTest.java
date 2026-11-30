package com.nynaromanoff.payment_service.service;

import com.nynaromanoff.payment_service.exception.PermanentPaymentException;
import com.nynaromanoff.payment_service.exception.TransientPaymentException;

import com.stripe.exception.ApiConnectionException;
import com.stripe.exception.ApiException;
import com.stripe.exception.RateLimitException;
import com.stripe.model.PaymentIntent;
import com.stripe.net.RequestOptions;
import com.stripe.param.PaymentIntentCreateParams;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class StripeServiceTest {

    private StripeService stripeService;

    @BeforeEach
    void setUp() {
        stripeService = new StripeService();
    }

    @Test
    void shouldClassifyConnectionFailureAsTransient() {

        ApiConnectionException exception =
                mock(ApiConnectionException.class);

        try (MockedStatic<PaymentIntent> mockedStripe =
                     mockStatic(PaymentIntent.class)) {

            mockedStripe.when(() -> PaymentIntent.create(
                    any(PaymentIntentCreateParams.class),
                    any(RequestOptions.class)
            )).thenThrow(exception);

            assertThrows(
                    TransientPaymentException.class,
                    () -> stripeService.createPaymentIntent(
                            new BigDecimal("150.00"),
                            UUID.randomUUID()
                    )
            );
        }
    }

    @Test
    void shouldClassifyRateLimitAsTransient() {

        RateLimitException exception =
                mock(RateLimitException.class);

        try (MockedStatic<PaymentIntent> mockedStripe =
                     mockStatic(PaymentIntent.class)) {

            mockedStripe.when(() -> PaymentIntent.create(
                    any(PaymentIntentCreateParams.class),
                    any(RequestOptions.class)
            )).thenThrow(exception);

            assertThrows(
                    TransientPaymentException.class,
                    () -> stripeService.createPaymentIntent(
                            new BigDecimal("150.00"),
                            UUID.randomUUID()
                    )
            );
        }
    }

    @Test
    void shouldClassifyServerErrorAsTransient() {

        ApiException exception = mock(ApiException.class);

        when(exception.getStatusCode()).thenReturn(500);

        try (MockedStatic<PaymentIntent> mockedStripe =
                     mockStatic(PaymentIntent.class)) {

            mockedStripe.when(() -> PaymentIntent.create(
                    any(PaymentIntentCreateParams.class),
                    any(RequestOptions.class)
            )).thenThrow(exception);

            assertThrows(
                    TransientPaymentException.class,
                    () -> stripeService.createPaymentIntent(
                            new BigDecimal("150.00"),
                            UUID.randomUUID()
                    )
            );
        }
    }

    @Test
    void shouldClassifyClientErrorAsPermanent() {

        ApiException exception = mock(ApiException.class);

        when(exception.getStatusCode()).thenReturn(400);

        try (MockedStatic<PaymentIntent> mockedStripe =
                     mockStatic(PaymentIntent.class)) {

            mockedStripe.when(() -> PaymentIntent.create(
                    any(PaymentIntentCreateParams.class),
                    any(RequestOptions.class)
            )).thenThrow(exception);

            assertThrows(
                    PermanentPaymentException.class,
                    () -> stripeService.createPaymentIntent(
                            new BigDecimal("150.00"),
                            UUID.randomUUID()
                    )
            );
        }
    }

    @Test
    void shouldRejectInvalidPaymentValueAsPermanent() {

        assertThrows(
                PermanentPaymentException.class,
                () -> stripeService.createPaymentIntent(
                        BigDecimal.ZERO,
                        UUID.randomUUID()
                )
        );

        assertThrows(
                PermanentPaymentException.class,
                () -> stripeService.createPaymentIntent(
                        new BigDecimal("-10.00"),
                        UUID.randomUUID()
                )
        );
    }

    @Test
    void shouldClassifyRetrieveConnectionFailureAsTransient() {

        ApiConnectionException exception =
                mock(ApiConnectionException.class);

        try (MockedStatic<PaymentIntent> mockedStripe =
                     mockStatic(PaymentIntent.class)) {

            mockedStripe.when(() ->
                    PaymentIntent.retrieve("pi_test_123")
            ).thenThrow(exception);

            assertThrows(
                    TransientPaymentException.class,
                    () -> stripeService.retrievePaymentIntent(
                            "pi_test_123"
                    )
            );
        }
    }
}
