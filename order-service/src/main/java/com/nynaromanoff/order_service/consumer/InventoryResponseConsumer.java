package com.nynaromanoff.order_service.consumer;

import com.nynaromanoff.order_service.config.RabbitMQConfig;
import com.nynaromanoff.order_service.dto.InventoryReservedEvent;
import com.nynaromanoff.order_service.dto.InventoryReservationFailedEvent;
import com.nynaromanoff.order_service.service.OrderService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

@Component
@Slf4j
public class InventoryResponseConsumer {

    private final OrderService orderService;

    public InventoryResponseConsumer(OrderService orderService) {
        this.orderService = orderService;
    }

    @RabbitListener(
            queues = RabbitMQConfig.ORDER_INVENTORY_RESERVED_QUEUE
    )
    public void consumeInventoryReserved(
            InventoryReservedEvent event
    ) {
        log.info(
                "📦 [Order] Estoque reservado para o pedido: {}",
                event.orderId()
        );

        orderService.handleInventoryReserved(event);
    }

    @RabbitListener(
            queues = RabbitMQConfig.ORDER_INVENTORY_RESERVATION_FAILED_QUEUE
    )
    public void consumeInventoryReservationFailed(
            InventoryReservationFailedEvent event
    ) {
        log.warn(
                "⚠️ [Order] Falha na reserva de estoque. Pedido: {} | Motivo: {}",
                event.orderId(),
                event.reason()
        );

        orderService.handleInventoryReservationFailed(event);
    }
}
