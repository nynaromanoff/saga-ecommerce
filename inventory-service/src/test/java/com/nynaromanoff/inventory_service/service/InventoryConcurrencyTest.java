package com.nynaromanoff.inventory_service.service;

import com.nynaromanoff.inventory_service.dto.ItemDTO;
import com.nynaromanoff.inventory_service.dto.OrderCreatedEvent;
import com.nynaromanoff.inventory_service.model.ProductInventory;
import com.nynaromanoff.inventory_service.repository.InventoryRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import com.nynaromanoff.inventory_service.model.InventoryReservation;
import com.nynaromanoff.inventory_service.model.ReservationStatus;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class InventoryConcurrencyTest {

    private static final String TEST_SKU = "SWITCH-2";

    @Autowired
    private InventoryService inventoryService;

    @Autowired
    private InventoryRepository inventoryRepository;

    @BeforeEach
    void setUp() {
        inventoryRepository
                .findByProductSkuIgnoreCase(TEST_SKU)
                .ifPresent(inventoryRepository::delete);

        ProductInventory inventory = ProductInventory.builder()
                .productSku(TEST_SKU)
                .availableQuantity(1)
                .build();

        inventoryRepository.saveAndFlush(inventory);
    }

    @Test
    void shouldNotAllowTwoOrdersToReserveTheSameLastUnit()
            throws Exception {

        int numberOfThreads = 2;

        CountDownLatch ready = new CountDownLatch(numberOfThreads);
        CountDownLatch start = new CountDownLatch(1);

        ExecutorService executor =
                Executors.newFixedThreadPool(numberOfThreads);

        try {
            OrderCreatedEvent eventA = createOrderEvent();
            OrderCreatedEvent eventB = createOrderEvent();

            Future<Boolean> orderA = executor.submit(() ->
                    attemptReservation(eventA, ready, start)
            );

            Future<Boolean> orderB = executor.submit(() ->
                    attemptReservation(eventB, ready, start)
            );
            assertTrue(
                    ready.await(10, TimeUnit.SECONDS),
                    "As duas threads deveriam estar prontas."
            );

            start.countDown();

            boolean orderASucceeded =
                    orderA.get(15, TimeUnit.SECONDS);

            boolean orderBSucceeded =
                    orderB.get(15, TimeUnit.SECONDS);

            int successfulReservations =
                    (orderASucceeded ? 1 : 0)
                            + (orderBSucceeded ? 1 : 0);

            int failedReservations =
                    (!orderASucceeded ? 1 : 0)
                            + (!orderBSucceeded ? 1 : 0);

            assertEquals(
                    1,
                    successfulReservations,
                    "Exatamente um pedido deve conseguir reservar o estoque."
            );

            assertEquals(
                    1,
                    failedReservations,
                    "O outro pedido deve falhar por falta de estoque."
            );

            ProductInventory finalInventory = inventoryRepository
                    .findByProductSkuIgnoreCase(TEST_SKU)
                    .orElseThrow();

            assertEquals(
                    0,
                    finalInventory.getAvailableQuantity(),
                    "O estoque final deve ser zero."
            );

            assertTrue(
                    finalInventory.getAvailableQuantity() >= 0,
                    "O estoque nunca pode ficar negativo."
            );

        } finally {
            start.countDown();

            executor.shutdown();

            if (!executor.awaitTermination(10, TimeUnit.SECONDS)) {
                executor.shutdownNow();
            }
        }
    }

    private boolean attemptReservation(
            OrderCreatedEvent event,
            CountDownLatch ready,
            CountDownLatch start
    ) throws InterruptedException {

        ready.countDown();
        start.await();

        InventoryReservation reservation =
                inventoryService.consumerOrderCreatedEvent(event);

        return reservation.getStatus() == ReservationStatus.RESERVED;
    }

    private OrderCreatedEvent createOrderEvent() {
        return OrderCreatedEvent.builder()
                .orderId(UUID.randomUUID())
                .items(List.of(
                        new ItemDTO(TEST_SKU, 1)
                ))
                .totalValue(BigDecimal.valueOf(100))
                .build();
    }
}
