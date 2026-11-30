package com.nynaromanoff.payment_service.service;

import com.nynaromanoff.payment_service.dto.OrderCreatedEvent;
import com.nynaromanoff.payment_service.exception.PermanentPaymentException;
import com.nynaromanoff.payment_service.model.Payment;
import com.nynaromanoff.payment_service.model.PaymentStatus;
import com.nynaromanoff.payment_service.observability.PaymentMetrics;
import com.nynaromanoff.payment_service.repository.PaymentRepository;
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
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PaymentServiceTest {

    @Mock
    private PaymentRepository repository;

    @Mock
    private StripeService stripeService;

    @Mock
    private PaymentOrderLockService orderLockService;

    @InjectMocks
    private PaymentService paymentService;

    @Mock
    private PaymentMetrics paymentMetrics;

    private UUID orderId;
    private BigDecimal totalValue;

    @BeforeEach
    void setUp() {
        orderId = UUID.randomUUID();
        totalValue = new BigDecimal("150.00");
    }

    @Test
    void shouldIgnoreDuplicateOrderCreatedEvent() throws Exception {

        OrderCreatedEvent event =
                new OrderCreatedEvent(orderId, totalValue);

        Payment existingPayment = Payment.builder()
                .orderId(orderId)
                .value(totalValue)
                .status(PaymentStatus.PENDING)
                .paymentIntentId("pi_existing")
                .build();

        when(repository.findByOrderId(orderId))
                .thenReturn(Optional.of(existingPayment));

        paymentService.processOrderCreatedEvent(event);

        verify(orderLockService).acquireLock(orderId);

        verify(stripeService, never())
                .createPaymentIntent(any(), any());

        verify(repository, never()).save(any(Payment.class));
    }

    @Test
    void shouldCreatePaymentWhenOrderHasNoExistingPayment() throws Exception {

        UUID orderId = UUID.randomUUID();
        BigDecimal totalValue = new BigDecimal("199.90");

        OrderCreatedEvent event = new OrderCreatedEvent(
                orderId,
                totalValue
        );

        paymentService = new PaymentService(
                repository,
                stripeService,
                orderLockService,
                paymentMetrics
        );

        PaymentIntent paymentIntent = mock(PaymentIntent.class);

        when(repository.findByOrderId(orderId))
                .thenReturn(Optional.empty());

        when(stripeService.createPaymentIntent(totalValue, orderId))
                .thenReturn(paymentIntent);

        when(paymentIntent.getId())
                .thenReturn("pi_test_123");

        paymentService.processOrderCreatedEvent(event);

        verify(orderLockService, times(1))
                .acquireLock(orderId);

        verify(repository, times(1))
                .findByOrderId(orderId);

        verify(stripeService, times(1))
                .createPaymentIntent(totalValue, orderId);

        verify(repository, times(1))
                .save(argThat(payment ->
                        payment.getOrderId().equals(orderId)
                                && payment.getValue().compareTo(totalValue) == 0
                                && payment.getStatus() == PaymentStatus.PENDING
                                && payment.getPaymentIntentId().equals("pi_test_123")
                ));
    }


    @Test
    void shouldRejectInvalidPaymentValue() {

        OrderCreatedEvent event = new OrderCreatedEvent(
                UUID.randomUUID(),
                BigDecimal.ZERO
        );

        assertThrows(
                PermanentPaymentException.class,
                () -> paymentService.processOrderCreatedEvent(event)
        );

        verify(stripeService, never())
                .createPaymentIntent(any(), any());

        verify(repository, never())
                .save(any(Payment.class));

        verify(paymentMetrics).incrementFailed();

        verify(paymentMetrics).incrementPermanentFailure();
    }



}
