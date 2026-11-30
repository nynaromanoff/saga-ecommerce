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
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest(properties = {
        "spring.rabbitmq.listener.simple.auto-startup=false",
        "spring.rabbitmq.listener.direct.auto-startup=false"
})
class InventoryCompensationTest {

    private static final String TEST_SKU = "COMPENSATION-TEST";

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
    void shouldCompensateOnlyOnceWhenExecutedTwice() {

        // Arrange
        createReservation();

        assertEquals(8, getAvailableQuantity());

        // Act
        inventoryService.compensateReservation(orderId);
        inventoryService.compensateReservation(orderId);

        // Assert
        ProductInventory inventory = getInventory();

        InventoryReservation updatedReservation = reservationRepository
                .findByOrderId(orderId)
                .orElseThrow();

        assertEquals(10, inventory.getAvailableQuantity());
        assertEquals(
                ReservationStatus.COMPENSATED,
                updatedReservation.getStatus()
        );
        assertEquals(1, reservationRepository.countByOrderId(orderId));
    }

    @Test
    void shouldCompensateOnlyOnceWhenExecutedSimultaneously() throws Exception {

        // Arrange
        createReservation();

        assertEquals(8, getAvailableQuantity());

        CountDownLatch startLatch = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);

        try {
            Callable<Void> task = () -> {
                startLatch.await();
                inventoryService.compensateReservation(orderId);
                return null;
            };

            Future<Void> first = executor.submit(task);
            Future<Void> second = executor.submit(task);

            // Libera as duas threads para executar a compensação.
            startLatch.countDown();

            first.get(20, TimeUnit.SECONDS);
            second.get(20, TimeUnit.SECONDS);

        } finally {
            executor.shutdownNow();
        }

        // Assert
        ProductInventory inventory = getInventory();

        InventoryReservation updatedReservation = reservationRepository
                .findByOrderId(orderId)
                .orElseThrow();

        assertEquals(10, inventory.getAvailableQuantity());
        assertEquals(
                ReservationStatus.COMPENSATED,
                updatedReservation.getStatus()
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

        InventoryReservation reservation =
                inventoryService.consumerOrderCreatedEvent(event);

        assertEquals(
                ReservationStatus.RESERVED,
                reservation.getStatus()
        );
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
