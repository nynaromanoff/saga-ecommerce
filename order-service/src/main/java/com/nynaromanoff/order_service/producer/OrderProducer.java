package com.nynaromanoff.order_service.producer;

import com.nynaromanoff.order_service.config.RabbitMQConfig;
import com.nynaromanoff.order_service.dto.OrderCreatedEvent;
import com.nynaromanoff.order_service.dto.OrderFailedEvent;
import com.nynaromanoff.order_service.dto.PaymentRequestedEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

@Component
@Slf4j
public class OrderProducer {

    private final RabbitTemplate rabbitTemplate;

    public OrderProducer(RabbitTemplate rabbitTemplate) {
        this.rabbitTemplate = rabbitTemplate;
    }

    public void sendOrderCreatedMessage(OrderCreatedEvent event) {
        log.info(
                "📢 [RabbitMQ] Publicando pedido criado. ID: {}",
                event.getOrderId()
        );

        rabbitTemplate.convertAndSend(
                RabbitMQConfig.ORDER_EXCHANGE,
                "",
                event
        );
    }

    public void sendPaymentRequestedMessage(PaymentRequestedEvent event) {
        log.info(
                "💳 [RabbitMQ] Solicitando pagamento para o pedido: {}",
                event.orderId()
        );

        rabbitTemplate.convertAndSend(
                RabbitMQConfig.PAYMENT_REQUESTED_EXCHANGE,
                "",
                event
        );
    }

    public void sendOrderFailedMessage(OrderFailedEvent event) {
        log.info(
                "⚠️ [RabbitMQ] Publicando falha do pedido. ID: {}",
                event.orderId()
        );

        rabbitTemplate.convertAndSend(
                RabbitMQConfig.ORDER_FAILED_EXCHANGE,
                "",
                event
        );
    }
}