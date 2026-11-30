
package com.nynaromanoff.payment_service.service;

import com.nynaromanoff.payment_service.model.Payment;
import com.nynaromanoff.payment_service.model.PaymentStatus;
import com.nynaromanoff.payment_service.producer.PaymentProducer;
import com.nynaromanoff.payment_service.repository.PaymentRepository;

import com.stripe.model.Event;
import com.stripe.model.PaymentIntent;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class StripeWebhookServiceTest {

    @Mock
    private PaymentRepository repository;

    @Mock
    private PaymentProducer paymentProducer;

    @InjectMocks
    private StripeWebhookService webhookService;

    private UUID orderId;
    private String paymentIntentId;
    private Payment payment;

    @BeforeEach
    void setUp() {
        orderId = UUID.randomUUID();
        paymentIntentId = "pi_test_123";

        payment = Payment.builder()
                .orderId(orderId)
                .value(new BigDecimal("150.00"))
                .status(PaymentStatus.PENDING)
                .paymentIntentId(paymentIntentId)
                .build();
    }

    private Event createEvent() {
        return mock(Event.class);
    }

    private PaymentIntent createPaymentIntent() {
        PaymentIntent intent = mock(PaymentIntent.class);

        when(intent.getId()).thenReturn(paymentIntentId);

        return intent;
    }

    @Test
    void shouldApprovePaymentWhenPaymentIntentSucceeded() {

        Event event = createEvent();

        when(event.getType()).thenReturn("payment_intent.succeeded");
        when(event.getId()).thenReturn("evt_test_123");

        PaymentIntent intent = createPaymentIntent();

        when(repository.findByPaymentIntentId(paymentIntentId))
                .thenReturn(Optional.of(payment));

        webhookService.process(event, intent);

        assertEquals(PaymentStatus.APPROVED, payment.getStatus());

        verify(repository).save(payment);

        verify(paymentProducer).sendPaymentProcessedMessage(
                argThat(result ->
                        result.orderId().equals(orderId)
                                && result.paymentStatus().equals("APPROVED")
                )
        );
    }

    @Test
    void shouldRejectPaymentWhenPaymentIntentFailed() {

        Event event = createEvent();

        when(event.getType()).thenReturn("payment_intent.payment_failed");
        when(event.getId()).thenReturn("evt_test_123");

        PaymentIntent intent = createPaymentIntent();

        when(repository.findByPaymentIntentId(paymentIntentId))
                .thenReturn(Optional.of(payment));

        webhookService.process(event, intent);

        assertEquals(PaymentStatus.REJECTED, payment.getStatus());

        verify(repository).save(payment);

        verify(paymentProducer).sendPaymentProcessedMessage(
                argThat(result ->
                        result.orderId().equals(orderId)
                                && result.paymentStatus().equals("REJECTED")
                )
        );
    }

    @Test
    void shouldIgnoreUnsupportedEventType() {

        Event event = createEvent();

        when(event.getType()).thenReturn("payment_intent.created");

        PaymentIntent intent = createPaymentIntent();

        when(repository.findByPaymentIntentId(paymentIntentId))
                .thenReturn(Optional.of(payment));

        webhookService.process(event, intent);

        assertEquals(PaymentStatus.PENDING, payment.getStatus());

        verify(repository, never()).save(any(Payment.class));

        verifyNoInteractions(paymentProducer);
    }

    @Test
    void shouldIgnoreDuplicateEventWhenPaymentIsAlreadyApproved() {

        Event event = createEvent();

        when(event.getType()).thenReturn("payment_intent.succeeded");

        PaymentIntent intent = createPaymentIntent();

        payment.setStatus(PaymentStatus.APPROVED);

        when(repository.findByPaymentIntentId(paymentIntentId))
                .thenReturn(Optional.of(payment));

        webhookService.process(event, intent);

        assertEquals(PaymentStatus.APPROVED, payment.getStatus());

        verify(repository, never()).save(any(Payment.class));

        verifyNoInteractions(paymentProducer);
    }

    @Test
    void shouldIgnoreDuplicateEventWhenPaymentIsAlreadyRejected() {

        Event event = createEvent();

        when(event.getType()).thenReturn("payment_intent.payment_failed");

        PaymentIntent intent = createPaymentIntent();

        payment.setStatus(PaymentStatus.REJECTED);

        when(repository.findByPaymentIntentId(paymentIntentId))
                .thenReturn(Optional.of(payment));

        webhookService.process(event, intent);

        assertEquals(PaymentStatus.REJECTED, payment.getStatus());

        verify(repository, never()).save(any(Payment.class));

        verifyNoInteractions(paymentProducer);
    }

    @Test
    void shouldThrowExceptionWhenPaymentDoesNotExist() {

        Event event = createEvent();

        PaymentIntent intent = createPaymentIntent();

        when(repository.findByPaymentIntentId(paymentIntentId))
                .thenReturn(Optional.empty());

        assertThrows(
                IllegalArgumentException.class,
                () -> webhookService.process(event, intent)
        );

        verify(repository, never()).save(any(Payment.class));

        verifyNoInteractions(paymentProducer);
    }
}
