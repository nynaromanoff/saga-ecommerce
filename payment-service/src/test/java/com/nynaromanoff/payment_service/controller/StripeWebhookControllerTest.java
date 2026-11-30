package com.nynaromanoff.payment_service.controller;

import com.nynaromanoff.payment_service.service.StripeWebhookService;

import com.stripe.exception.SignatureVerificationException;
import com.stripe.model.Event;
import com.stripe.model.PaymentIntent;
import com.stripe.model.StripeObject;
import com.stripe.net.Webhook;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.util.ReflectionTestUtils;

import com.stripe.model.EventDataObjectDeserializer;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class StripeWebhookControllerTest {

    private static final String WEBHOOK_SECRET = "whsec_test";
    private static final String PAYLOAD = "{\"id\":\"evt_test_123\"}";
    private static final String SIGNATURE = "test_signature";

    @Mock
    private StripeWebhookService webhookService;

    @InjectMocks
    private StripeWebhookController webhookController;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(
                webhookController,
                "webhookSecret",
                WEBHOOK_SECRET
        );
    }

    @Test
    void shouldReturnBadRequestWhenSignatureIsMissing() {

        ResponseEntity<Void> response =
                webhookController.receiveWebhook(PAYLOAD, null);

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());

        verifyNoInteractions(webhookService);
    }

    @Test
    void shouldReturnBadRequestWhenSignatureIsInvalid() {

        SignatureVerificationException exception =
                mock(SignatureVerificationException.class);

        try (MockedStatic<Webhook> webhookMock = mockStatic(Webhook.class)) {

            webhookMock.when(() ->
                    Webhook.constructEvent(
                            PAYLOAD,
                            SIGNATURE,
                            WEBHOOK_SECRET
                    )
            ).thenThrow(exception);

            ResponseEntity<Void> response =
                    webhookController.receiveWebhook(PAYLOAD, SIGNATURE);

            assertEquals(
                    HttpStatus.BAD_REQUEST,
                    response.getStatusCode()
            );

            verifyNoInteractions(webhookService);
        }
    }

    @Test
    void shouldIgnoreUnsupportedEventType() {

        Event event = mock(Event.class);

        when(event.getType()).thenReturn("payment_intent.created");

        try (MockedStatic<Webhook> webhookMock = mockStatic(Webhook.class)) {

            webhookMock.when(() ->
                    Webhook.constructEvent(
                            PAYLOAD,
                            SIGNATURE,
                            WEBHOOK_SECRET
                    )
            ).thenReturn(event);

            ResponseEntity<Void> response =
                    webhookController.receiveWebhook(PAYLOAD, SIGNATURE);

            assertEquals(HttpStatus.OK, response.getStatusCode());

            verifyNoInteractions(webhookService);

            verify(event, never()).getDataObjectDeserializer();
        }
    }

    @Test
    void shouldProcessPaymentIntentSuccessfully() throws Exception {

        Event event = mock(Event.class);
        PaymentIntent intent = mock(PaymentIntent.class);

        EventDataObjectDeserializer deserializer =
                mock(EventDataObjectDeserializer.class);

        when(event.getType()).thenReturn("payment_intent.succeeded");

        when(event.getDataObjectDeserializer())
                .thenReturn(deserializer);

        when(deserializer.getObject())
                .thenReturn(Optional.of(intent));

        try (MockedStatic<Webhook> webhookMock = mockStatic(Webhook.class)) {

            webhookMock.when(() ->
                    Webhook.constructEvent(
                            PAYLOAD,
                            SIGNATURE,
                            WEBHOOK_SECRET
                    )
            ).thenReturn(event);

            ResponseEntity<Void> response =
                    webhookController.receiveWebhook(PAYLOAD, SIGNATURE);

            assertEquals(HttpStatus.OK, response.getStatusCode());

            verify(webhookService).process(event, intent);
        }
    }

    @Test
    void shouldReturnBadRequestWhenEventObjectIsNotPaymentIntent() {

        Event event = mock(Event.class);

        EventDataObjectDeserializer deserializer =
                mock(EventDataObjectDeserializer.class);

        StripeObject stripeObject = mock(StripeObject.class);

        when(event.getType()).thenReturn("payment_intent.succeeded");

        when(event.getDataObjectDeserializer())
                .thenReturn(deserializer);

        when(deserializer.getObject())
                .thenReturn(Optional.of(stripeObject));

        try (MockedStatic<Webhook> webhookMock = mockStatic(Webhook.class)) {

            webhookMock.when(() ->
                    Webhook.constructEvent(
                            PAYLOAD,
                            SIGNATURE,
                            WEBHOOK_SECRET
                    )
            ).thenReturn(event);

            ResponseEntity<Void> response =
                    webhookController.receiveWebhook(PAYLOAD, SIGNATURE);

            assertEquals(
                    HttpStatus.BAD_REQUEST,
                    response.getStatusCode()
            );

            verifyNoInteractions(webhookService);
        }
    }

    @Test
    void shouldReturnInternalServerErrorWhenProcessingFails() throws Exception {

        Event event = mock(Event.class);
        PaymentIntent intent = mock(PaymentIntent.class);

        EventDataObjectDeserializer deserializer =
                mock(EventDataObjectDeserializer.class);

        when(event.getType()).thenReturn("payment_intent.succeeded");

        when(event.getDataObjectDeserializer())
                .thenReturn(deserializer);

        when(deserializer.getObject())
                .thenReturn(Optional.of(intent));

        doThrow(new RuntimeException("Falha no processamento"))
                .when(webhookService)
                .process(event, intent);

        try (MockedStatic<Webhook> webhookMock = mockStatic(Webhook.class)) {

            webhookMock.when(() ->
                    Webhook.constructEvent(
                            PAYLOAD,
                            SIGNATURE,
                            WEBHOOK_SECRET
                    )
            ).thenReturn(event);

            ResponseEntity<Void> response =
                    webhookController.receiveWebhook(PAYLOAD, SIGNATURE);

            assertEquals(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    response.getStatusCode()
            );

            verify(webhookService).process(event, intent);
        }
    }
}
