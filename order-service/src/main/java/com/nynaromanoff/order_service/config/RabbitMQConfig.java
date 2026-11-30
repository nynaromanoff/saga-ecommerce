package com.nynaromanoff.order_service.config;

import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RabbitMQConfig {

    public static final String ORDER_EXCHANGE =
            "order.v1.order-created";

    public static final String ORDER_PAYMENT_RESPONSE_QUEUE =
            "order.v1.payment-response";

    public static final String PAYMENT_EXCHANGE =
            "payment.v1.payment-processed";

    public static final String ORDER_FAILED_EXCHANGE =
            "order.v1.failed-order";

    public static final String PAYMENT_REQUESTED_EXCHANGE =
            "order.v1.payment-requested";

    // Respostas do Inventory Service
    public static final String INVENTORY_RESERVED_EXCHANGE =
            "inventory.v1.inventory-reserved";

    public static final String INVENTORY_RESERVATION_FAILED_EXCHANGE =
            "inventory.v1.inventory-reservation-failed";

    public static final String ORDER_INVENTORY_RESERVED_QUEUE =
            "order.v1.inventory-reserved";

    public static final String ORDER_INVENTORY_RESERVATION_FAILED_QUEUE =
            "order.v1.inventory-reservation-failed";

    @Bean
    public FanoutExchange orderExchange() {
        return new FanoutExchange(ORDER_EXCHANGE);
    }

    @Bean
    public FanoutExchange paymentExchange() {
        return new FanoutExchange(PAYMENT_EXCHANGE);
    }

    @Bean
    public FanoutExchange orderFailedExchange() {
        return new FanoutExchange(ORDER_FAILED_EXCHANGE);
    }

    @Bean
    public FanoutExchange paymentRequestedExchange() {
        return new FanoutExchange(PAYMENT_REQUESTED_EXCHANGE);
    }

    @Bean
    public FanoutExchange inventoryReservedExchange() {
        return new FanoutExchange(INVENTORY_RESERVED_EXCHANGE);
    }

    @Bean
    public FanoutExchange inventoryReservationFailedExchange() {
        return new FanoutExchange(
                INVENTORY_RESERVATION_FAILED_EXCHANGE
        );
    }

    // Fila de resposta do Payment Service
    @Bean
    public Queue orderPaymentResponseQueue() {
        return new Queue(ORDER_PAYMENT_RESPONSE_QUEUE, true);
    }

    @Bean
    public Binding bindingPayment() {
        return BindingBuilder
                .bind(orderPaymentResponseQueue())
                .to(paymentExchange());
    }

    // Fila de estoque reservado
    @Bean
    public Queue orderInventoryReservedQueue() {
        return new Queue(ORDER_INVENTORY_RESERVED_QUEUE, true);
    }

    @Bean
    public Binding bindingInventoryReserved() {
        return BindingBuilder
                .bind(orderInventoryReservedQueue())
                .to(inventoryReservedExchange());
    }

    // Fila de falha na reserva de estoque
    @Bean
    public Queue orderInventoryReservationFailedQueue() {
        return new Queue(
                ORDER_INVENTORY_RESERVATION_FAILED_QUEUE,
                true
        );
    }

    @Bean
    public Binding bindingInventoryReservationFailed() {
        return BindingBuilder
                .bind(orderInventoryReservationFailedQueue())
                .to(inventoryReservationFailedExchange());
    }

    @Bean
    public RabbitAdmin rabbitAdmin(
            ConnectionFactory connectionFactory
    ) {
        RabbitAdmin admin = new RabbitAdmin(connectionFactory);
        admin.setAutoStartup(true);
        return admin;
    }

    @Bean
    public Jackson2JsonMessageConverter messageConverter() {
        return new Jackson2JsonMessageConverter();
    }
}
