package com.nynaromanoff.order_service.integration;

import com.nynaromanoff.order_service.config.RabbitMQConfig;
import com.nynaromanoff.order_service.dto.InventoryReservedEvent;
import com.nynaromanoff.order_service.dto.PaymentRequestedEvent;
import com.nynaromanoff.order_service.model.Order;
import com.nynaromanoff.order_service.model.OrderStatus;
import com.nynaromanoff.order_service.repository.OrderRepository;
import com.nynaromanoff.order_service.integration.support.IntegrationTestcontainers;

import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.FanoutExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.springframework.test.context.TestConstructor;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@SpringBootTest
@ActiveProfiles("test")
@Testcontainers
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
class InventoryReservedIntegrationTest extends IntegrationTestcontainers {

    private final RabbitTemplate rabbitTemplate;
    private final RabbitAdmin rabbitAdmin;
    private final OrderRepository orderRepository;

    InventoryReservedIntegrationTest(
            RabbitTemplate rabbitTemplate,
            RabbitAdmin rabbitAdmin,
            OrderRepository orderRepository
    ) {
        this.rabbitTemplate = rabbitTemplate;
        this.rabbitAdmin = rabbitAdmin;
        this.orderRepository = orderRepository;
    }



    @Test
    void duplicateInventoryReservedEvent_ShouldPublishPaymentOnlyOnce() throws Exception {

        Order order = Order.builder()
                .items(new ArrayList<>())
                .totalValue(new BigDecimal("299.90"))
                .status(OrderStatus.PENDING)
                .createdAt(LocalDateTime.now())
                .customerId(UUID.randomUUID())
                .deliveryStreet("Rua dos Testes")
                .deliveryNumber("123")
                .deliveryZipCode("01000-000")
                .build();

        Order savedOrder = orderRepository.saveAndFlush(order);
        UUID orderId = savedOrder.getId();

        String paymentQueueName = "order.integration.idempotency." + UUID.randomUUID();

        Queue paymentQueue = new Queue(
                paymentQueueName,
                false,
                false,
                false
        );

        rabbitAdmin.declareQueue(paymentQueue);

        rabbitAdmin.declareBinding(
                BindingBuilder.bind(paymentQueue)
                        .to(new FanoutExchange(
                                RabbitMQConfig.PAYMENT_REQUESTED_EXCHANGE
                        ))
        );

        try {
            InventoryReservedEvent event =
                    new InventoryReservedEvent(orderId);

            // Primeira entrega: deve confirmar o pedido e solicitar pagamento.
            rabbitTemplate.convertAndSend(
                    RabbitMQConfig.INVENTORY_RESERVED_EXCHANGE,
                    "",
                    event
            );

            await()
                    .atMost(Duration.ofSeconds(10))
                    .untilAsserted(() -> {
                        Order updatedOrder = orderRepository.findById(orderId)
                                .orElseThrow();

                        assertThat(updatedOrder.getStatus())
                                .isEqualTo(OrderStatus.CONFIRMED);
                    });

            Object firstPayment = rabbitTemplate.receiveAndConvert(
                    paymentQueueName,
                    5000
            );

            assertThat(firstPayment)
                    .as("A primeira confirmação deve solicitar pagamento")
                    .isNotNull()
                    .isInstanceOf(PaymentRequestedEvent.class);

            // Segunda entrega: deve ser ignorada por causa do status CONFIRMED.
            rabbitTemplate.convertAndSend(
                    RabbitMQConfig.INVENTORY_RESERVED_EXCHANGE,
                    "",
                    event
            );

            // Aguarda o processamento da segunda mensagem.
            await()
                    .atMost(Duration.ofSeconds(10))
                    .untilAsserted(() -> {
                        Order updatedOrder = orderRepository.findById(orderId)
                                .orElseThrow();

                        assertThat(updatedOrder.getStatus())
                                .isEqualTo(OrderStatus.CONFIRMED);
                    });

            Object duplicatePayment = rabbitTemplate.receiveAndConvert(
                    paymentQueueName,
                    1500
            );

            assertThat(duplicatePayment)
                    .as("Uma confirmação duplicada não pode solicitar outro pagamento")
                    .isNull();

        } finally {
            rabbitAdmin.deleteQueue(paymentQueueName);
            orderRepository.deleteById(orderId);
        }
    }


    @Test
    void shouldConfirmOrderAndPublishPaymentRequestedWhenInventoryIsReserved() {

        // Arrange
        BigDecimal totalValue = new BigDecimal("299.90");

        Order order = Order.builder()
                .items(new ArrayList<>())
                .totalValue(totalValue)
                .status(OrderStatus.PENDING)
                .createdAt(LocalDateTime.now())
                .customerId(UUID.randomUUID())
                .deliveryStreet("Rua de Teste")
                .deliveryNumber("123")
                .deliveryZipCode("01000-000")
                .build();

        Order savedOrder = orderRepository.saveAndFlush(order);
        UUID orderId = savedOrder.getId();

        String paymentQueueName =
                "order.integration.payment-requested." + UUID.randomUUID();

        Queue paymentQueue =
                new Queue(paymentQueueName, false, false, true);

        try {
            // Fila temporária para capturar o evento de pagamento
            rabbitAdmin.declareQueue(paymentQueue);

            rabbitAdmin.declareBinding(
                    BindingBuilder
                            .bind(paymentQueue)
                            .to(new FanoutExchange(
                                    RabbitMQConfig.PAYMENT_REQUESTED_EXCHANGE
                            ))
            );

            // Act: publica o evento real no RabbitMQ
            InventoryReservedEvent event =
                    new InventoryReservedEvent(orderId);

            rabbitTemplate.convertAndSend(
                    RabbitMQConfig.INVENTORY_RESERVED_EXCHANGE,
                    "",
                    event
            );

            // Assert 1: aguarda o listener atualizar o pedido no PostgreSQL
            await()
                    .atMost(Duration.ofSeconds(15))
                    .untilAsserted(() -> {
                        Order updatedOrder = orderRepository
                                .findById(orderId)
                                .orElseThrow();

                        assertThat(updatedOrder.getStatus())
                                .isEqualTo(OrderStatus.CONFIRMED);
                    });

            // Assert 2: aguarda a publicação do evento de pagamento
            AtomicReference<Object> receivedMessage =
                    new AtomicReference<>();

            await()
                    .atMost(Duration.ofSeconds(15))
                    .pollInterval(Duration.ofMillis(100))
                    .until(() -> {
                        Object message =
                                rabbitTemplate.receiveAndConvert(paymentQueueName);

                        if (message != null) {
                            receivedMessage.set(message);
                        }

                        return receivedMessage.get() != null;
                    });

            assertThat(receivedMessage.get())
                    .isInstanceOf(PaymentRequestedEvent.class);

            PaymentRequestedEvent paymentEvent =
                    (PaymentRequestedEvent) receivedMessage.get();

            assertThat(paymentEvent.orderId())
                    .isEqualTo(orderId);

            assertThat(paymentEvent.totalValue())
                    .isEqualByComparingTo(totalValue);

        } finally {
            // Limpa somente os recursos criados por este teste
            rabbitAdmin.deleteQueue(paymentQueueName);
            orderRepository.deleteById(orderId);
        }
    }
}
