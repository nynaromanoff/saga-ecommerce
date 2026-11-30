
package com.nynaromanoff.order_service.integration;

import com.nynaromanoff.order_service.config.RabbitMQConfig;
import com.nynaromanoff.order_service.dto.InventoryReservationFailedEvent;
import com.nynaromanoff.order_service.integration.support.IntegrationTestcontainers;
import com.nynaromanoff.order_service.model.Order;
import com.nynaromanoff.order_service.model.OrderStatus;
import com.nynaromanoff.order_service.repository.OrderRepository;

import org.junit.jupiter.api.Test;

import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.FanoutExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestConstructor;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@SpringBootTest
@ActiveProfiles("test")
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
class InventoryReservationFailedIntegrationTest
        extends IntegrationTestcontainers {

    private final RabbitTemplate rabbitTemplate;
    private final RabbitAdmin rabbitAdmin;
    private final OrderRepository orderRepository;

    InventoryReservationFailedIntegrationTest(
            RabbitTemplate rabbitTemplate,
            RabbitAdmin rabbitAdmin,
            OrderRepository orderRepository
    ) {
        this.rabbitTemplate = rabbitTemplate;
        this.rabbitAdmin = rabbitAdmin;
        this.orderRepository = orderRepository;
    }

    @Test
    void duplicateInventoryReservationFailedEvent_ShouldNotChangeCanceledOrder() {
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

        // Pedido auxiliar para confirmar que o evento duplicado foi processado.
        Order barrierOrder = Order.builder()
                .items(new ArrayList<>())
                .totalValue(new BigDecimal("150.00"))
                .status(OrderStatus.PENDING)
                .createdAt(LocalDateTime.now())
                .customerId(UUID.randomUUID())
                .deliveryStreet("Rua dos Testes")
                .deliveryNumber("456")
                .deliveryZipCode("01000-000")
                .build();

        Order savedBarrierOrder = orderRepository.saveAndFlush(barrierOrder);
        UUID barrierOrderId = savedBarrierOrder.getId();

        String paymentQueueName =
                "order.integration.idempotency.failed." + UUID.randomUUID();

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
            InventoryReservationFailedEvent event =
                    new InventoryReservationFailedEvent(
                            orderId,
                            "Estoque insuficiente"
                    );

            // Primeiro evento: deve cancelar o pedido.
            rabbitTemplate.convertAndSend(
                    "",
                    RabbitMQConfig.ORDER_INVENTORY_RESERVATION_FAILED_QUEUE,
                    event
            );

            await()
                    .atMost(Duration.ofSeconds(15))
                    .untilAsserted(() -> {
                        Order updatedOrder = orderRepository.findById(orderId)
                                .orElseThrow();

                        assertThat(updatedOrder.getStatus())
                                .isEqualTo(OrderStatus.CANCELED);
                    });

            // Segundo evento: mesma mensagem, mesmo pedido.
            rabbitTemplate.convertAndSend(
                    "",
                    RabbitMQConfig.ORDER_INVENTORY_RESERVATION_FAILED_QUEUE,
                    event
            );

            // Evento auxiliar enviado depois da duplicata.
            // Como a fila utiliza um consumidor, ele funciona como barreira:
            // quando este pedido for cancelado, a duplicata anterior já foi processada.
            rabbitTemplate.convertAndSend(
                    "",
                    RabbitMQConfig.ORDER_INVENTORY_RESERVATION_FAILED_QUEUE,
                    new InventoryReservationFailedEvent(
                            barrierOrderId,
                            "Evento auxiliar de sincronização"
                    )
            );

            await()
                    .atMost(Duration.ofSeconds(15))
                    .untilAsserted(() -> {
                        Order updatedBarrierOrder =
                                orderRepository.findById(barrierOrderId)
                                        .orElseThrow();

                        assertThat(updatedBarrierOrder.getStatus())
                                .isEqualTo(OrderStatus.CANCELED);
                    });

            // O pedido original continua cancelado.
            Order finalOrder = orderRepository.findById(orderId)
                    .orElseThrow();

            assertThat(finalOrder.getStatus())
                    .isEqualTo(OrderStatus.CANCELED);

            // Nenhum dos eventos deve gerar solicitação de pagamento.
            Object paymentMessage =
                    rabbitTemplate.receiveAndConvert(paymentQueueName, 1500);

            assertThat(paymentMessage).isNull();

        } finally {
            rabbitAdmin.deleteQueue(paymentQueueName);
            orderRepository.deleteById(orderId);
            orderRepository.deleteById(barrierOrderId);
        }
    }

    @Test
    void shouldCancelOrderAndNotPublishPaymentWhenInventoryReservationFails() {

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
            rabbitAdmin.declareQueue(paymentQueue);

            rabbitAdmin.declareBinding(
                    BindingBuilder
                            .bind(paymentQueue)
                            .to(new FanoutExchange(
                                    RabbitMQConfig.PAYMENT_REQUESTED_EXCHANGE
                            ))
            );

            InventoryReservationFailedEvent event =
                    new InventoryReservationFailedEvent(
                            orderId,
                            "Insufficient stock"
                    );

            rabbitTemplate.convertAndSend(
                    "",
                    RabbitMQConfig.ORDER_INVENTORY_RESERVATION_FAILED_QUEUE,
                    event
            );

            await()
                    .atMost(Duration.ofSeconds(15))
                    .untilAsserted(() -> {
                        Order updatedOrder = orderRepository
                                .findById(orderId)
                                .orElseThrow();

                        assertThat(updatedOrder.getStatus())
                                .isEqualTo(OrderStatus.CANCELED);
                    });

            Object receivedMessage =
                    rabbitTemplate.receiveAndConvert(
                            paymentQueueName,
                            1500
                    );

            assertThat(receivedMessage)
                    .as("Nenhum pagamento deve ser solicitado quando a reserva falha")
                    .isNull();

        } finally {
            rabbitAdmin.deleteQueue(paymentQueueName);
            orderRepository.deleteById(orderId);
        }
    }
}
