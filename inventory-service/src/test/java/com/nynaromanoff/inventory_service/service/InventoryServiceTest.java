package com.nynaromanoff.inventory_service.service;

import com.nynaromanoff.inventory_service.dto.InventoryReservedEvent;
import com.nynaromanoff.inventory_service.dto.ItemDTO;
import com.nynaromanoff.inventory_service.dto.OrderCreatedEvent;
import com.nynaromanoff.inventory_service.model.InventoryReservation;
import com.nynaromanoff.inventory_service.model.InventoryReservationItem;
import com.nynaromanoff.inventory_service.model.ProductInventory;
import com.nynaromanoff.inventory_service.model.ReservationStatus;
import com.nynaromanoff.inventory_service.producer.InventoryEventPublisher;
import com.nynaromanoff.inventory_service.repository.InventoryRepository;
import com.nynaromanoff.inventory_service.repository.InventoryReservationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.mockito.MockitoAnnotations;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class InventoryServiceTest {

    @Mock
    private InventoryRepository inventoryRepository;

    @Mock
    private InventoryReservationRepository reservationRepository;

    @Mock
    private InventoryEventPublisher eventPublisher;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);

        inventoryService = new InventoryService(
                inventoryRepository,
                reservationRepository,
                eventPublisher
        );
    }

    @InjectMocks
    private InventoryService inventoryService;

    private InventoryReservation createReservation(
            UUID orderId,
            ReservationStatus status
    ) {
        InventoryReservation reservation = InventoryReservation.builder()
                .id(UUID.randomUUID())
                .orderId(orderId)
                .status(status)
                .build();

        return reservation;
    }

    private ProductInventory createInventory(String sku, int quantity) {
        return ProductInventory.builder()
                .id(UUID.randomUUID())
                .productSku(sku)
                .availableQuantity(quantity)
                .build();
    }

    private OrderCreatedEvent createOrderEvent(UUID orderId) {
        ItemDTO item = new ItemDTO("NOTE-GAMER-01", 3);

        return new OrderCreatedEvent(
                orderId,
                List.of(item),
                new BigDecimal("15000.00")
        );
    }

    @Test
    @DisplayName("Deve reservar estoque com sucesso ao receber ORDER_CREATED")
    void deductStockFromOrder_Success() {

        UUID orderId = UUID.randomUUID();

        OrderCreatedEvent event = createOrderEvent(orderId);

        InventoryReservation reservation = createReservation(
                orderId,
                ReservationStatus.RESERVED
        );

        ProductInventory inventory = createInventory(
                "NOTE-GAMER-01",
                10
        );

        when(reservationRepository.insertIfAbsent(
                any(UUID.class),
                eq(orderId)
        )).thenReturn(1);

        when(reservationRepository.findByOrderIdWithLock(orderId))
                .thenReturn(Optional.of(reservation));

        when(inventoryRepository.findByProductSkuWithLock("NOTE-GAMER-01"))
                .thenReturn(Optional.of(inventory));

        TransactionSynchronizationManager.initSynchronization();

        try {

            InventoryReservation result =
                    inventoryService.consumerOrderCreatedEvent(event);

            assertEquals(7, inventory.getAvailableQuantity());

            assertEquals(
                    ReservationStatus.RESERVED,
                    result.getStatus()
            );

            assertEquals(1, reservation.getItems().size());

            assertEquals(
                    "NOTE-GAMER-01",
                    reservation.getItems().get(0).getProductSku()
            );

            verify(inventoryRepository, times(1))
                    .saveAll(anyCollection());

            // Antes do commit, o publisher ainda não deve ser chamado.
            verify(eventPublisher, never())
                    .publishInventoryReserved(any());

            // Simula a confirmação da transação.
            for (TransactionSynchronization synchronization :
                    TransactionSynchronizationManager.getSynchronizations()) {
                synchronization.afterCommit();
            }

            verify(eventPublisher, times(1))
                    .publishInventoryReserved(
                            new InventoryReservedEvent(orderId)
                    );

        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    @DisplayName("ORDER_FAILED sem reserva deve criar registro CANCELLED")
    void compensateReservation_WithoutReservation_ShouldCreateCancelled() {

        UUID orderId = UUID.randomUUID();

        InventoryReservation cancelledReservation = createReservation(
                orderId,
                ReservationStatus.CANCELLED
        );

        when(reservationRepository.insertCancelledIfAbsent(
                any(UUID.class),
                eq(orderId)
        )).thenReturn(1);

        when(reservationRepository.findByOrderIdWithLock(orderId))
                .thenReturn(Optional.of(cancelledReservation));

        inventoryService.compensateReservation(orderId);

        assertEquals(
                ReservationStatus.CANCELLED,
                cancelledReservation.getStatus()
        );

        verify(reservationRepository, times(1))
                .insertCancelledIfAbsent(any(UUID.class), eq(orderId));

        verifyNoInteractions(inventoryRepository);
    }

    @Test
    @DisplayName("Não deve reservar estoque quando ORDER_CREATED chegar após cancelamento")
    void consumerOrderCreatedEvent_AfterCancellation_ShouldNotReserveStock() {

        UUID orderId = UUID.randomUUID();

        OrderCreatedEvent event = createOrderEvent(orderId);

        InventoryReservation cancelledReservation = createReservation(
                orderId,
                ReservationStatus.CANCELLED
        );

        when(reservationRepository.insertIfAbsent(
                any(UUID.class),
                eq(orderId)
        )).thenReturn(0);

        when(reservationRepository.findByOrderIdWithLock(orderId))
                .thenReturn(Optional.of(cancelledReservation));

        InventoryReservation result =
                inventoryService.consumerOrderCreatedEvent(event);

        assertEquals(
                ReservationStatus.CANCELLED,
                result.getStatus()
        );

        verifyNoInteractions(inventoryRepository);

    }

    @Test
    @DisplayName("Deve devolver estoque quando ORDER_FAILED chegar após reserva")
    void compensateReservation_WithReservedStock_ShouldReturnStock() {

        UUID orderId = UUID.randomUUID();

        InventoryReservation reservation = createReservation(
                orderId,
                ReservationStatus.RESERVED
        );

        InventoryReservationItem item =
                InventoryReservationItem.builder()
                        .productSku("NOTE-GAMER-01")
                        .quantity(3)
                        .build();

        reservation.addItem(item);

        ProductInventory inventory = createInventory(
                "NOTE-GAMER-01",
                7
        );

        when(reservationRepository.insertCancelledIfAbsent(
                any(UUID.class),
                eq(orderId)
        )).thenReturn(0);

        when(reservationRepository.findByOrderIdWithLock(orderId))
                .thenReturn(Optional.of(reservation));

        when(inventoryRepository.findByProductSkuWithLock("NOTE-GAMER-01"))
                .thenReturn(Optional.of(inventory));

        inventoryService.compensateReservation(orderId);

        assertEquals(10, inventory.getAvailableQuantity());

        assertEquals(
                ReservationStatus.COMPENSATED,
                reservation.getStatus()
        );

        verify(inventoryRepository, times(1))
                .saveAll(anyCollection());
    }

    @Test
    @DisplayName("Não deve devolver estoque novamente quando a reserva já estiver COMPENSATED")
    void compensateReservation_AlreadyCompensated_ShouldIgnore() {

        UUID orderId = UUID.randomUUID();

        InventoryReservation reservation = createReservation(
                orderId,
                ReservationStatus.COMPENSATED
        );

        when(reservationRepository.insertCancelledIfAbsent(
                any(UUID.class),
                eq(orderId)
        )).thenReturn(0);

        when(reservationRepository.findByOrderIdWithLock(orderId))
                .thenReturn(Optional.of(reservation));

        inventoryService.compensateReservation(orderId);

        assertEquals(
                ReservationStatus.COMPENSATED,
                reservation.getStatus()
        );

        verifyNoInteractions(inventoryRepository);
    }

    @Test
    @DisplayName("Não deve devolver estoque quando a reserva estiver REJECTED")
    void compensateReservation_RejectedReservation_ShouldIgnore() {

        UUID orderId = UUID.randomUUID();

        InventoryReservation reservation = createReservation(
                orderId,
                ReservationStatus.REJECTED
        );

        when(reservationRepository.insertCancelledIfAbsent(
                any(UUID.class),
                eq(orderId)
        )).thenReturn(0);

        when(reservationRepository.findByOrderIdWithLock(orderId))
                .thenReturn(Optional.of(reservation));

        inventoryService.compensateReservation(orderId);

        assertEquals(
                ReservationStatus.REJECTED,
                reservation.getStatus()
        );

        verifyNoInteractions(inventoryRepository);
    }

    @Test
    @DisplayName("Não deve compensar quando o ID do pedido for nulo")
    void compensateReservation_NullOrderId_ShouldThrowException() {

        assertThrows(
                IllegalArgumentException.class,
                () -> inventoryService.compensateReservation(null)
        );

        verifyNoInteractions(
                reservationRepository,
                inventoryRepository
        );
    }
}
