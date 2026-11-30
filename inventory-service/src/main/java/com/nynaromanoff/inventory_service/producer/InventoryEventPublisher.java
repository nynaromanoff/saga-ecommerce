package com.nynaromanoff.inventory_service.producer;

import com.nynaromanoff.inventory_service.config.RabbitMQConfig;
import com.nynaromanoff.inventory_service.dto.InventoryReservedEvent;
import com.nynaromanoff.inventory_service.dto.InventoryReservationFailedEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

@Component
@Slf4j
public class InventoryEventPublisher {

    private final RabbitTemplate rabbitTemplate;

    public InventoryEventPublisher(RabbitTemplate rabbitTemplate) {
        this.rabbitTemplate = rabbitTemplate;
    }

    public void publishInventoryReserved(InventoryReservedEvent event) {
        log.info(
                "[RabbitMQ] Publicando INVENTORY_RESERVED. Pedido: {}",
                event.orderId()
        );

        rabbitTemplate.convertAndSend(
                RabbitMQConfig.INVENTORY_RESERVED_EXCHANGE,
                "",
                event
        );
    }

    public void publishInventoryReservationFailed(
            InventoryReservationFailedEvent event
    ) {
        log.info(
                "[RabbitMQ] Publicando INVENTORY_RESERVATION_FAILED. Pedido: {} | Motivo: {}",
                event.orderId(),
                event.reason()
        );

        rabbitTemplate.convertAndSend(
                RabbitMQConfig.INVENTORY_RESERVATION_FAILED_EXCHANGE,
                "",
                event
        );
    }
}
