package com.nynaromanoff.inventory_service.consumer;

import com.nynaromanoff.inventory_service.config.RabbitMQConfig;
import com.nynaromanoff.inventory_service.dto.OrderFailedEvent;
import com.nynaromanoff.inventory_service.service.InventoryService;

import lombok.extern.slf4j.Slf4j;

import org.springframework.amqp.rabbit.annotation.Exchange;
import org.springframework.amqp.rabbit.annotation.Queue;
import org.springframework.amqp.rabbit.annotation.QueueBinding;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

@Component
@Slf4j
public class OrderFailedConsumer {

    private final InventoryService inventoryService;

    public OrderFailedConsumer(InventoryService inventoryService) {
        this.inventoryService = inventoryService;
    }

    @RabbitListener(bindings = @QueueBinding(
            value = @Queue(
                    value = RabbitMQConfig.ORDER_FAILED_QUEUE,
                    durable = "true"
            ),
            exchange = @Exchange(
                    value = RabbitMQConfig.ORDER_FAILED_EXCHANGE,
                    type = "fanout",
                    durable = "true"
            )
    ))
    public void consumeOrderFailedEvent(OrderFailedEvent event) {

        log.info(
                "[Inventory] Evento ORDER_FAILED recebido. Pedido: {}",
                event.orderId()
        );

        inventoryService.compensateReservation(event.orderId());

        log.info(
                "[Inventory] Compensação processada. Pedido: {}",
                event.orderId()
        );
    }
}