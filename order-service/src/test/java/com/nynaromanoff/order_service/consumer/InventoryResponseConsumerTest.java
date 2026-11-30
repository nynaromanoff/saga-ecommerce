package com.nynaromanoff.order_service.consumer;

import com.nynaromanoff.order_service.dto.InventoryReservedEvent;
import com.nynaromanoff.order_service.dto.InventoryReservationFailedEvent;
import com.nynaromanoff.order_service.service.OrderService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.UUID;

import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class InventoryResponseConsumerTest {

    @Mock
    private OrderService orderService;

    @InjectMocks
    private InventoryResponseConsumer inventoryResponseConsumer;

    @BeforeEach
    void setUp() {
        // Mockito inicializa os mocks através da extensão.
    }

    @Test
    void consumeInventoryReserved_ShouldForwardEventToOrderService() {

        // Arrange
        UUID orderId = UUID.randomUUID();

        InventoryReservedEvent event =
                new InventoryReservedEvent(orderId);

        // Act
        inventoryResponseConsumer.consumeInventoryReserved(event);

        // Assert
        verify(orderService, times(1))
                .handleInventoryReserved(event);

        verifyNoMoreInteractions(orderService);
    }

    @Test
    void consumeInventoryReservationFailed_ShouldForwardEventToOrderService() {

        // Arrange
        UUID orderId = UUID.randomUUID();
        String reason = "Estoque insuficiente";

        InventoryReservationFailedEvent event =
                new InventoryReservationFailedEvent(
                        orderId,
                        reason
                );

        // Act
        inventoryResponseConsumer.consumeInventoryReservationFailed(event);

        // Assert
        verify(orderService, times(1))
                .handleInventoryReservationFailed(event);

        verifyNoMoreInteractions(orderService);
    }
}
