
package com.nynaromanoff.inventory_service.service;

import com.nynaromanoff.inventory_service.dto.ItemDTO;
import com.nynaromanoff.inventory_service.dto.OrderCreatedEvent;
import com.nynaromanoff.inventory_service.model.InventoryReservation;
import com.nynaromanoff.inventory_service.model.ProductInventory;
import com.nynaromanoff.inventory_service.model.ReservationStatus;
import com.nynaromanoff.inventory_service.repository.InventoryRepository;
import com.nynaromanoff.inventory_service.repository.InventoryReservationRepository;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "spring.rabbitmq.listener.simple.auto-startup=false",
        "spring.rabbitmq.listener.direct.auto-startup=false"
})
class InventoryIdempotencyTest {

    private static final String TEST_SKU = "IDEMPOTENCY-TEST";

    @Autowired
    private InventoryService inventoryService;

    @Autowired
    private InventoryRepository inventoryRepository;

    @Autowired
    private InventoryReservationRepository reservationRepository;

    private UUID orderId;

    @BeforeEach
    void setUp() {

        orderId = UUID.randomUUID();

        // Remove somente o SKU exclusivo deste teste.
        inventoryRepository.findByProductSkuIgnoreCase(TEST_SKU)
                .ifPresent(inventoryRepository::delete);

        ProductInventory inventory = ProductInventory.builder()
                .productSku(TEST_SKU)
                .availableQuantity(10)
                .build();

        inventoryRepository.saveAndFlush(inventory);
    }

    @AfterEach
    void tearDown() {

        // Remove somente a reserva criada pelo teste.
        reservationRepository.findByOrderId(orderId)
                .ifPresent(reservationRepository::delete);

        // Remove somente o SKU exclusivo do teste.
        inventoryRepository.findByProductSkuIgnoreCase(TEST_SKU)
                .ifPresent(inventoryRepository::delete);
    }

    @Test
    void shouldReserveStockOnlyOnceWhenSameOrderIsProcessedTwice() {

        OrderCreatedEvent event = createOrderEvent(orderId);

        // Primeira entrega.
        InventoryReservation firstReservation =
                inventoryService.consumerOrderCreatedEvent(event);

        // Segunda entrega: mesmo pedido.
        InventoryReservation secondReservation =
                inventoryService.consumerOrderCreatedEvent(event);

        ProductInventory inventory = findTestInventory();

        assertEquals(
                8,
                inventory.getAvailableQuantity(),
                "O estoque deve ser descontado apenas uma vez."
        );

        assertEquals(
                firstReservation.getId(),
                secondReservation.getId(),
                "As duas entregas devem retornar a mesma reserva."
        );

        assertEquals(
                ReservationStatus.RESERVED,
                secondReservation.getStatus()
        );

        assertEquals(
                1,
                reservationRepository.countByOrderId(orderId),
                "Deve existir somente uma reserva para o pedido."
        );
    }

    @Test
    void shouldCreateOnlyOneReservationWhenSameOrderIsProcessedSimultaneously()
            throws Exception {

        int numberOfThreads = 2;

        CountDownLatch ready = new CountDownLatch(numberOfThreads);
        CountDownLatch start = new CountDownLatch(1);

        ExecutorService executor =
                Executors.newFixedThreadPool(numberOfThreads);

        try {

            OrderCreatedEvent event = createOrderEvent(orderId);

            Future<InventoryReservation> first = executor.submit(() ->
                    processSimultaneously(event, ready, start)
            );

            Future<InventoryReservation> second = executor.submit(() ->
                    processSimultaneously(event, ready, start)
            );

            assertTrue(
                    ready.await(10, TimeUnit.SECONDS),
                    "As duas threads deveriam estar prontas."
            );

            // Libera as duas threads praticamente ao mesmo tempo.
            start.countDown();

            InventoryReservation firstReservation =
                    first.get(20, TimeUnit.SECONDS);

            InventoryReservation secondReservation =
                    second.get(20, TimeUnit.SECONDS);

            ProductInventory inventory = findTestInventory();

            assertEquals(
                    8,
                    inventory.getAvailableQuantity(),
                    "O estoque deve ser descontado uma única vez."
            );

            assertEquals(
                    firstReservation.getId(),
                    secondReservation.getId(),
                    "As duas threads devem recuperar a mesma reserva."
            );

            assertEquals(
                    1,
                    reservationRepository.countByOrderId(orderId),
                    "Deve existir somente uma reserva para o pedido."
            );

            assertEquals(
                    ReservationStatus.RESERVED,
                    firstReservation.getStatus()
            );

            assertEquals(
                    ReservationStatus.RESERVED,
                    secondReservation.getStatus()
            );

        } finally {
            start.countDown();
            executor.shutdownNow();
        }
    }

    private InventoryReservation processSimultaneously(
            OrderCreatedEvent event,
            CountDownLatch ready,
            CountDownLatch start
    ) throws InterruptedException {

        ready.countDown();

        start.await();

        return inventoryService.consumerOrderCreatedEvent(event);
    }

    private OrderCreatedEvent createOrderEvent(UUID id) {

        return OrderCreatedEvent.builder()
                .orderId(id)
                .items(List.of(
                        new ItemDTO(TEST_SKU, 2)
                ))
                .totalValue(BigDecimal.valueOf(200))
                .build();
    }

    private ProductInventory findTestInventory() {

        return inventoryRepository
                .findByProductSkuIgnoreCase(TEST_SKU)
                .orElseThrow();
    }
}

