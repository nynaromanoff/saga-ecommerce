package com.nynaromanoff.payment_service.service;

import com.nynaromanoff.payment_service.dto.OrderCreatedEvent;
import com.nynaromanoff.payment_service.exception.PermanentPaymentException;
import com.nynaromanoff.payment_service.exception.TransientPaymentException;
import com.nynaromanoff.payment_service.model.Payment;
import com.nynaromanoff.payment_service.model.PaymentStatus;
import com.nynaromanoff.payment_service.observability.PaymentMetrics;
import com.nynaromanoff.payment_service.repository.PaymentRepository;

import com.stripe.model.PaymentIntent;

import io.micrometer.core.instrument.Timer;

import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Service
@Slf4j
public class PaymentService {

    private final PaymentRepository repository;
    private final StripeService stripeService;
    private final PaymentOrderLockService orderLockService;
    private final PaymentMetrics paymentMetrics;

    public PaymentService(
            PaymentRepository repository,
            StripeService stripeService,
            PaymentOrderLockService orderLockService,
            PaymentMetrics paymentMetrics
    ) {
        this.repository = repository;
        this.stripeService = stripeService;
        this.orderLockService = orderLockService;
        this.paymentMetrics = paymentMetrics;
    }

    @Transactional(rollbackFor = Exception.class)
    public void processOrderCreatedEvent(OrderCreatedEvent event) throws Exception {

        Timer.Sample sample = paymentMetrics.startProcessing();

        try {
            orderLockService.acquireLock(event.orderId());

            if (repository.findByOrderId(event.orderId()).isPresent()) {
                log.info(
                        "Pagamento já existe para o pedido {}. Evento ignorado.",
                        event.orderId()
                );
                return;
            }

            if (event.totalValue() == null || event.totalValue().signum() <= 0) {
                throw new PermanentPaymentException(
                        "Valor inválido no evento do pedido " + event.orderId()
                );
            }

            PaymentIntent intent = stripeService.createPaymentIntent(
                    event.totalValue(),
                    event.orderId()
            );

            Payment payment = Payment.builder()
                    .orderId(event.orderId())
                    .value(event.totalValue())
                    .status(PaymentStatus.PENDING)
                    .paymentIntentId(intent.getId())
                    .createdAt(LocalDateTime.now())
                    .build();

            repository.save(payment);

            paymentMetrics.incrementProcessed();

            log.info(
                    "Pagamento pendente criado. orderId={}, paymentId={}, intentId={}",
                    event.orderId(),
                    payment.getId(),
                    intent.getId()
            );

        } catch (TransientPaymentException exception) {

            paymentMetrics.incrementFailed();
            paymentMetrics.incrementTransientFailure();

            log.error(
                    "Falha temporária ao processar pagamento do pedido {}",
                    event.orderId(),
                    exception
            );

            throw exception;

        } catch (PermanentPaymentException exception) {

            paymentMetrics.incrementFailed();
            paymentMetrics.incrementPermanentFailure();

            log.error(
                    "Falha permanente ao processar pagamento do pedido {}",
                    event.orderId(),
                    exception
            );

            throw exception;

        } catch (Exception exception) {

            paymentMetrics.incrementFailed();

            log.error(
                    "Erro inesperado ao processar pagamento do pedido {}",
                    event.orderId(),
                    exception
            );

            throw exception;

        } finally {
            paymentMetrics.stopProcessing(sample);
        }
    }
}
