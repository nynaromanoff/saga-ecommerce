package com.nynaromanoff.payment_service.consumer;

import com.nynaromanoff.payment_service.config.RabbitMQConfig;
import com.nynaromanoff.payment_service.dto.OrderCreatedEvent;
import com.nynaromanoff.payment_service.exception.PermanentPaymentException;
import com.nynaromanoff.payment_service.exception.TransientPaymentException;
import com.nynaromanoff.payment_service.service.PaymentService;

import org.junit.jupiter.api.Test;

import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;
import org.testcontainers.utility.DockerImageName;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

@SpringBootTest(properties = {
        "spring.rabbitmq.listener.simple.auto-startup=true",
        "spring.rabbitmq.listener.simple.retry.enabled=true",
        "spring.rabbitmq.listener.simple.retry.max-retries=2",
        "spring.rabbitmq.listener.simple.retry.initial-interval=2000ms",
        "spring.rabbitmq.listener.simple.retry.multiplier=2.0",
        "spring.rabbitmq.listener.simple.retry.max-interval=10000ms",
        "spring.rabbitmq.listener.simple.default-requeue-rejected=false"
})
@Testcontainers
class OrderCreatedConsumerIntegrationTest {

    @Container
    static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer("postgres:17-alpine")
                    .withDatabaseName("payment_test")
                    .withUsername("test")
                    .withPassword("test");

    @Container
    static final RabbitMQContainer RABBITMQ =
            new RabbitMQContainer(
                    DockerImageName.parse("rabbitmq:3.13-management-alpine")
            );

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {

        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);

        registry.add("spring.rabbitmq.host", RABBITMQ::getHost);
        registry.add(
                "spring.rabbitmq.port",
                () -> RABBITMQ.getMappedPort(5672)
        );

        registry.add("spring.rabbitmq.username", () -> "guest");
        registry.add("spring.rabbitmq.password", () -> "guest");
    }

    @Autowired
    private RabbitTemplate rabbitTemplate;

    @MockitoBean
    private PaymentService paymentService;


    @Test
    void shouldRetryThreeTimesAndSendMessageToDeadLetterQueue()
            throws Exception {

        // Arrange
        UUID orderId = UUID.randomUUID();

        OrderCreatedEvent event = new OrderCreatedEvent(
                orderId,
                new BigDecimal("150.00")
        );

        AtomicInteger attempts = new AtomicInteger(0);

        CountDownLatch threeAttempts = new CountDownLatch(3);

        doAnswer(invocation -> {

            attempts.incrementAndGet();

            threeAttempts.countDown();

            throw new TransientPaymentException(
                    "Falha temporária simulada no processamento do pagamento",
                    new RuntimeException("Erro Temporário simulado")
            );

        }).when(paymentService)
                .processOrderCreatedEvent(any(OrderCreatedEvent.class));

        // Act
        rabbitTemplate.convertAndSend(
                RabbitMQConfig.ORDER_EXCHANGE,
                "",
                event
        );

        // Aguarda as três execuções
        assertTrue(
                threeAttempts.await(30, TimeUnit.SECONDS),
                "O consumidor não realizou as três tentativas esperadas"
        );

        // Aguarda a mensagem chegar à DLQ
        Message deadLetterMessage = rabbitTemplate.receive(
                RabbitMQConfig.PAYMENT_ORDER_DLQ,
                15000
        );

        // Assert
        assertNotNull(
                deadLetterMessage,
                "A mensagem não foi encontrada na DLQ"
        );

        assertEquals(
                3,
                attempts.get(),
                "O pagamento deveria ter sido tentado exatamente três vezes"
        );

        assertTrue(
                deadLetterMessage.getMessageProperties()
                        .getHeaders()
                        .containsKey("x-death"),
                "A mensagem deveria conter o histórico de Dead Letter"
        );
    }


    @Test
    void shouldSendPermanentFailureDirectlyToDeadLetterQueue()
            throws Exception {

        // Arrange
        UUID orderId = UUID.randomUUID();

        OrderCreatedEvent event = new OrderCreatedEvent(
                orderId,
                new BigDecimal("150.00")
        );

        AtomicInteger attempts = new AtomicInteger(0);

        doAnswer(invocation -> {

            attempts.incrementAndGet();

            throw new PermanentPaymentException(
                    "Falha permanente simulada",
                    new RuntimeException("Dados inválidos")
            );

        }).when(paymentService)
                .processOrderCreatedEvent(any(OrderCreatedEvent.class));

        // Act
        rabbitTemplate.convertAndSend(
                RabbitMQConfig.ORDER_EXCHANGE,
                "",
                event
        );

        // Aguarda a mensagem chegar à DLQ
        Message deadLetterMessage = rabbitTemplate.receive(
                RabbitMQConfig.PAYMENT_ORDER_DLQ,
                15000
        );

        // Assert
        assertNotNull(
                deadLetterMessage,
                "A mensagem deveria ser encaminhada diretamente para a DLQ"
        );

        assertEquals(
                1,
                attempts.get(),
                "Uma falha permanente não deveria provocar novas tentativas"
        );

        assertTrue(
                deadLetterMessage.getMessageProperties()
                        .getHeaders()
                        .containsKey("x-death"),
                "A mensagem deveria conter o histórico de Dead Letter"
        );
    }


    @Test
    void shouldSendUnknownExceptionDirectlyToDeadLetterQueue()
            throws Exception {

        // Arrange
        UUID orderId = UUID.randomUUID();

        OrderCreatedEvent event = new OrderCreatedEvent(
                orderId,
                new BigDecimal("150.00")
        );

        AtomicInteger attempts = new AtomicInteger(0);

        doAnswer(invocation -> {

            attempts.incrementAndGet();

            throw new IllegalStateException(
                    "Exceção desconhecida simulada"
            );

        }).when(paymentService)
                .processOrderCreatedEvent(any(OrderCreatedEvent.class));

        // Act
        rabbitTemplate.convertAndSend(
                RabbitMQConfig.ORDER_EXCHANGE,
                "",
                event
        );

        // Aguarda a mensagem chegar à DLQ
        Message deadLetterMessage = rabbitTemplate.receive(
                RabbitMQConfig.PAYMENT_ORDER_DLQ,
                15000
        );

        // Assert
        assertNotNull(
                deadLetterMessage,
                "A mensagem deveria ser encaminhada diretamente para a DLQ"
        );

        assertEquals(
                1,
                attempts.get(),
                "Uma exceção desconhecida não deveria provocar novas tentativas"
        );

        assertTrue(
                deadLetterMessage.getMessageProperties()
                        .getHeaders()
                        .containsKey("x-death"),
                "A mensagem deveria conter o histórico de Dead Letter"
        );
    }


}
