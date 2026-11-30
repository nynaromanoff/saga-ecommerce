package com.nynaromanoff.payment_service.config;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.FanoutExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RabbitMQConfig {

    public static final String ORDER_EXCHANGE =
            "order.v1.order-created";

    public static final String PAYMENT_EXCHANGE =
            "payment.v1.payment-processed";

    public static final String PAYMENT_ORDER_QUEUE =
            "payment.v1.receive-order";

    public static final String PAYMENT_ORDER_DLX =
            "payment.v1.receive-order.dlx";

    public static final String PAYMENT_ORDER_DLQ =
            "payment.v1.receive-order.dlq";

    @Bean
    public FanoutExchange orderExchange() {
        return new FanoutExchange(ORDER_EXCHANGE);
    }

    @Bean
    public FanoutExchange paymentExchange() {
        return new FanoutExchange(PAYMENT_EXCHANGE);
    }

    @Bean
    public FanoutExchange paymentOrderDeadLetterExchange() {
        return new FanoutExchange(PAYMENT_ORDER_DLX);
    }

    @Bean
    public Queue paymentOrderQueue() {
        return QueueBuilder
                .durable(PAYMENT_ORDER_QUEUE)
                .deadLetterExchange(PAYMENT_ORDER_DLX)
                .build();
    }

    @Bean
    public Queue paymentOrderDeadLetterQueue() {
        return QueueBuilder
                .durable(PAYMENT_ORDER_DLQ)
                .build();
    }

    @Bean
    public Binding bindingPaymentOrder() {
        return BindingBuilder
                .bind(paymentOrderQueue())
                .to(orderExchange());
    }

    @Bean
    public Binding bindingPaymentOrderDeadLetter() {
        return BindingBuilder
                .bind(paymentOrderDeadLetterQueue())
                .to(paymentOrderDeadLetterExchange());
    }

    @Bean
    public RabbitAdmin rabbitAdmin(ConnectionFactory connectionFactory) {
        RabbitAdmin rabbitAdmin = new RabbitAdmin(connectionFactory);
        rabbitAdmin.setAutoStartup(true);
        return rabbitAdmin;
    }

    @Bean
    public JacksonJsonMessageConverter messageConverter() {
        return new JacksonJsonMessageConverter();
    }
}
