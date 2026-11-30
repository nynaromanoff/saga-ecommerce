package com.nynaromanoff.inventory_service.service;

import com.nynaromanoff.inventory_service.dto.ItemDTO;
import com.nynaromanoff.inventory_service.dto.OrderCreatedEvent;
import com.nynaromanoff.inventory_service.dto.OrderFailedEvent;
import com.nynaromanoff.inventory_service.model.InventoryReservation;
import com.nynaromanoff.inventory_service.model.ProductInventory;
import com.nynaromanoff.inventory_service.model.ReservationStatus;
import com.nynaromanoff.inventory_service.repository.InventoryRepository;
import com.nynaromanoff.inventory_service.repository.InventoryReservationRepository;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

@SpringBootTest
class OrderFailedConsumerTest {

    private static final String TEST_SKU = "ORDER-FAILED-TEST";

    private static final String ORDER_FAILED_EXCHANGE =
            "order.v1.failed-order";

    private static final String ORDER_FAILED_QUEUE =
            "order.failed.inventory-queue";

    @Autowired
    private InventoryService inventoryService;

    @Autowired
    private RabbitTemplate rabbitTemplate;

    @Autowired
    private InventoryRepository inventoryRepository;

    @Autowired
    private InventoryReservationRepository reservationRepository;

    private UUID orderId;

    @BeforeEach
    void setUp() {

        orderId = UUID.randomUUID();

        inventoryRepository.findByProductSkuIgnoreCase(TEST_SKU)
                .ifPresent(inventoryRepository::delete);

        ProductInventory inventory = ProductInventory.builder()
                .productSku(TEST_SKU)
                .availableQuantity(10)
                .build();

        inventoryRepository.save(inventory);
    }

    @AfterEach
    void tearDown() {

        reservationRepository.findByOrderId(orderId)
                .ifPresent(reservationRepository::delete);

        inventoryRepository.findByProductSkuIgnoreCase(TEST_SKU)
                .ifPresent(inventoryRepository::delete);
    }

    @Test
    void shouldConsumeOrderFailedEventAndCompensateStockIdempotently()
            throws InterruptedException {

        // Arrange: cria a reserva de estoque.
        createReservation();

        assertEquals(8, getAvailableQuantity());

        OrderFailedEvent event = new OrderFailedEvent(orderId);

        // Act: publica duas mensagens de falha no RabbitMQ.
        rabbitTemplate.convertAndSend(
                ORDER_FAILED_EXCHANGE,
                "",
                event
        );

        rabbitTemplate.convertAndSend(
                ORDER_FAILED_EXCHANGE,
                "",
                event
        );

        // Aguarda o Inventory Service consumir e processar.
        awaitCompensation();

        // Assert: verifica o resultado no banco.
        ProductInventory inventory = getInventory();

        InventoryReservation reservation = reservationRepository
                .findByOrderId(orderId)
                .orElseThrow();

        assertEquals(10, inventory.getAvailableQuantity());

        assertEquals(
                ReservationStatus.COMPENSATED,
                reservation.getStatus()
        );

        assertEquals(1, reservationRepository.countByOrderId(orderId));
    }

    private void createReservation() {

        OrderCreatedEvent event = OrderCreatedEvent.builder()
                .orderId(orderId)
                .items(List.of(
                        new ItemDTO(TEST_SKU, 2)
                ))
                .totalValue(new BigDecimal("100.00"))
                .build();

        // A reserva é criada pelo fluxo real do InventoryService.
        // Para isso, injetamos o serviço abaixo.
        InventoryReservation reservation =
                inventoryService.consumerOrderCreatedEvent(event);

        assertEquals(
                ReservationStatus.RESERVED,
                reservation.getStatus()
        );
    }

    private void awaitCompensation() throws InterruptedException {

        long timeout = System.currentTimeMillis() + 15000;

        while (System.currentTimeMillis() < timeout) {

            InventoryReservation reservation = reservationRepository
                    .findByOrderId(orderId)
                    .orElse(null);

            ProductInventory inventory = getInventory();

            if (reservation != null
                    && reservation.getStatus() == ReservationStatus.COMPENSATED
                    && inventory.getAvailableQuantity() == 10) {

                // Dá tempo para a segunda mensagem duplicada
                // ser processada pelo listener.
                Thread.sleep(500);

                return;
            }

            Thread.sleep(100);
        }

        fail("O Inventory Service não compensou o estoque dentro do tempo esperado.");
    }

    private ProductInventory getInventory() {
        return inventoryRepository
                .findByProductSkuIgnoreCase(TEST_SKU)
                .orElseThrow();
    }

    private int getAvailableQuantity() {
        return getInventory().getAvailableQuantity();
    }
}