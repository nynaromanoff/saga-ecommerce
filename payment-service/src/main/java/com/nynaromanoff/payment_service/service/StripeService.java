
package com.nynaromanoff.payment_service.service;

import com.nynaromanoff.payment_service.exception.PermanentPaymentException;
import com.nynaromanoff.payment_service.exception.TransientPaymentException;

import com.stripe.Stripe;
import com.stripe.exception.ApiConnectionException;
import com.stripe.exception.ApiException;
import com.stripe.exception.RateLimitException;
import com.stripe.exception.StripeException;
import com.stripe.model.PaymentIntent;
import com.stripe.net.RequestOptions;
import com.stripe.param.PaymentIntentCreateParams;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.UUID;

@Service
@Slf4j
public class StripeService {

    @Value("${stripe.secret-key}")
    private String secretKey;

    @PostConstruct
    public void init() {
        Stripe.apiKey = secretKey;
    }

    public PaymentIntent createPaymentIntent(
            BigDecimal value,
            UUID orderId
    ) {

        if (value == null || value.signum() <= 0) {
            throw new PermanentPaymentException(
                    "O valor do pagamento deve ser maior que zero."
            );
        }

        if (orderId == null) {
            throw new PermanentPaymentException(
                    "O identificador do pedido não pode ser nulo."
            );
        }

        final long amountInCents;

        try {
            amountInCents = value.movePointRight(2).longValueExact();
        } catch (ArithmeticException exception) {
            throw new PermanentPaymentException(
                    "O valor do pagamento possui precisão ou tamanho inválido.",
                    exception
            );
        }

        PaymentIntentCreateParams params =
                PaymentIntentCreateParams.builder()
                        .setAmount(amountInCents)
                        .setCurrency("brl")
                        .setAutomaticPaymentMethods(
                                PaymentIntentCreateParams
                                        .AutomaticPaymentMethods
                                        .builder()
                                        .setEnabled(true)
                                        .build()
                        )
                        .putMetadata("order_id", orderId.toString())
                        .build();

        // Mantém a chave determinística para evitar PaymentIntents duplicados.
        String idempotencyKey = "payment-intent-order-" + orderId;

        RequestOptions requestOptions = RequestOptions.builder()
                .setIdempotencyKey(idempotencyKey)
                .build();

        try {

            PaymentIntent intent = PaymentIntent.create(
                    params,
                    requestOptions
            );

            log.info(
                    "[Stripe] PaymentIntent criado: orderId={}, intentId={}, status={}",
                    orderId,
                    intent.getId(),
                    intent.getStatus()
            );

            return intent;

        } catch (ApiConnectionException exception) {

            throw new TransientPaymentException(
                    "Falha de conexão ao comunicar com o Stripe.",
                    exception
            );

        } catch (RateLimitException exception) {

            throw new TransientPaymentException(
                    "Limite de requisições do Stripe atingido.",
                    exception
            );

        } catch (StripeException exception) {

            throw classifyStripeException(
                    "Falha ao criar PaymentIntent no Stripe.",
                    exception
            );
        }
    }

    public PaymentIntent retrievePaymentIntent(
            String paymentIntentId
    ) {

        if (paymentIntentId == null || paymentIntentId.isBlank()) {
            throw new PermanentPaymentException(
                    "O identificador do PaymentIntent não pode ser vazio."
            );
        }

        try {
            return PaymentIntent.retrieve(paymentIntentId);

        } catch (ApiConnectionException exception) {

            throw new TransientPaymentException(
                    "Falha de conexão ao consultar PaymentIntent no Stripe.",
                    exception
            );

        } catch (RateLimitException exception) {

            throw new TransientPaymentException(
                    "Limite de requisições do Stripe atingido durante a consulta.",
                    exception
            );

        } catch (StripeException exception) {

            throw classifyStripeException(
                    "Falha ao consultar PaymentIntent no Stripe.",
                    exception
            );
        }
    }

    private RuntimeException classifyStripeException(
            String message,
            StripeException exception
    ) {

        Integer statusCode = exception.getStatusCode();

        if (statusCode != null && statusCode >= 500) {

            return new TransientPaymentException(
                    message + " Erro HTTP: " + statusCode,
                    exception
            );
        }

        if (exception instanceof ApiException && statusCode == null) {

            log.error(
                    "[Stripe] Erro de API sem código HTTP: {}",
                    exception.getMessage()
            );
        }

        log.error(
                "[Stripe] Falha permanente. statusCode={}, message={}",
                statusCode,
                exception.getMessage()
        );

        return new PermanentPaymentException(
                message + " Erro: " + exception.getMessage(),
                exception
        );
    }
}
