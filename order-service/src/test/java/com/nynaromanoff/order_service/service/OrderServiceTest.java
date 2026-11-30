package com.nynaromanoff.order_service.service;

import com.nynaromanoff.order_service.client.CustomerClient;
import com.nynaromanoff.order_service.dto.*;
import com.nynaromanoff.order_service.producer.OrderProducer;
import com.nynaromanoff.order_service.model.Order;
import com.nynaromanoff.order_service.model.OrderStatus;
import com.nynaromanoff.order_service.repository.OrderRepository;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OrderServiceTest {

    @Mock
    private OrderRepository repository;

    @Mock
    private OrderProducer orderProducer;

    @Mock
    private RestClient productRestClient;

    @Mock
    private CustomerClient customerClient;

    @InjectMocks
    private OrderService orderService;

    private UUID orderId;
    private Order order;

    @BeforeEach
    void setUp() {
        orderId = UUID.randomUUID();

        order = Order.builder()
                .id(orderId)
                .totalValue(new BigDecimal("299.90"))
                .status(OrderStatus.PENDING)
                .build();

        TransactionSynchronizationManager.initSynchronization();
    }

    @AfterEach
    void tearDown() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    private void simulateCommit() {
        List<TransactionSynchronization> synchronizations =
                TransactionSynchronizationManager.getSynchronizations();

        synchronizations.forEach(
                TransactionSynchronization::afterCommit
        );
    }

    // ==========================================
    // handleInventoryReserved()
    // ==========================================

    @Test
    void handleInventoryReserved_ShouldConfirmOrder() {

        when(repository.findByIdWithLock(orderId))
                .thenReturn(Optional.of(order));

        InventoryReservedEvent event =
                new InventoryReservedEvent(orderId);

        orderService.handleInventoryReserved(event);

        assertEquals(OrderStatus.CONFIRMED, order.getStatus());

        verify(repository).save(order);
    }

    @Test
    void handleInventoryReserved_ShouldNotPublishPaymentBeforeCommit() {

        when(repository.findByIdWithLock(orderId))
                .thenReturn(Optional.of(order));

        InventoryReservedEvent event =
                new InventoryReservedEvent(orderId);

        orderService.handleInventoryReserved(event);

        // O callback deve estar registrado, mas ainda não executado.
        assertFalse(
                TransactionSynchronizationManager.getSynchronizations()
                        .isEmpty()
        );

        verify(orderProducer, never())
                .sendPaymentRequestedMessage(any());

        assertEquals(OrderStatus.CONFIRMED, order.getStatus());
    }

    @Test
    void handleInventoryReserved_ShouldPublishPaymentAfterCommit() {

        when(repository.findByIdWithLock(orderId))
                .thenReturn(Optional.of(order));

        InventoryReservedEvent event =
                new InventoryReservedEvent(orderId);

        orderService.handleInventoryReserved(event);

        // Antes do commit, não pode existir publicação.
        verify(orderProducer, never())
                .sendPaymentRequestedMessage(any());

        // Executa os callbacks registrados.
        simulateCommit();

        ArgumentCaptor<PaymentRequestedEvent> captor =
                ArgumentCaptor.forClass(PaymentRequestedEvent.class);

        verify(orderProducer, times(1))
                .sendPaymentRequestedMessage(captor.capture());

        PaymentRequestedEvent publishedEvent = captor.getValue();

        assertEquals(orderId, publishedEvent.orderId());

        assertEquals(
                new BigDecimal("299.90"),
                publishedEvent.totalValue()
        );
    }

    @Test
    void handleInventoryReserved_ShouldIgnoreDuplicateEvent() {

        order.setStatus(OrderStatus.CONFIRMED);

        when(repository.findByIdWithLock(orderId))
                .thenReturn(Optional.of(order));

        InventoryReservedEvent event =
                new InventoryReservedEvent(orderId);

        orderService.handleInventoryReserved(event);

        simulateCommit();

        verify(repository, never()).save(any(Order.class));

        verify(orderProducer, never())
                .sendPaymentRequestedMessage(any());

        assertEquals(OrderStatus.CONFIRMED, order.getStatus());
    }

    @Test
    void handleInventoryReserved_ShouldNotPublishPaymentWhenOrderDoesNotExist() {

        when(repository.findByIdWithLock(orderId))
                .thenReturn(Optional.empty());

        InventoryReservedEvent event =
                new InventoryReservedEvent(orderId);

        orderService.handleInventoryReserved(event);

        simulateCommit();

        verify(orderProducer, never())
                .sendPaymentRequestedMessage(any());
    }

    // ==========================================
    // handleInventoryReservationFailed()
    // ==========================================

    @Test
    void handleInventoryReservationFailed_ShouldCancelOrder() {

        when(repository.findByIdWithLock(orderId))
                .thenReturn(Optional.of(order));

        InventoryReservationFailedEvent event =
                new InventoryReservationFailedEvent(
                        orderId,
                        "Estoque insuficiente"
                );

        orderService.handleInventoryReservationFailed(event);

        assertEquals(OrderStatus.CANCELED, order.getStatus());

        verify(repository).save(order);
    }

    @Test
    void handleInventoryReservationFailed_ShouldNeverRequestPayment() {

        when(repository.findByIdWithLock(orderId))
                .thenReturn(Optional.of(order));

        InventoryReservationFailedEvent event =
                new InventoryReservationFailedEvent(
                        orderId,
                        "Estoque insuficiente"
                );

        orderService.handleInventoryReservationFailed(event);

        simulateCommit();

        verify(orderProducer, never())
                .sendPaymentRequestedMessage(any());

        assertEquals(OrderStatus.CANCELED, order.getStatus());
    }

    @Test
    void handleInventoryReservationFailed_ShouldIgnoreDuplicateEvent() {

        order.setStatus(OrderStatus.CANCELED);

        when(repository.findByIdWithLock(orderId))
                .thenReturn(Optional.of(order));

        InventoryReservationFailedEvent event =
                new InventoryReservationFailedEvent(
                        orderId,
                        "Estoque insuficiente"
                );

        orderService.handleInventoryReservationFailed(event);

        verify(repository, never()).save(any(Order.class));

        verify(orderProducer, never())
                .sendPaymentRequestedMessage(any());

        assertEquals(OrderStatus.CANCELED, order.getStatus());
    }

    @Test
    void handleInventoryReservationFailed_ShouldNotUpdateWhenOrderDoesNotExist() {

        when(repository.findByIdWithLock(orderId))
                .thenReturn(Optional.empty());

        InventoryReservationFailedEvent event =
                new InventoryReservationFailedEvent(
                        orderId,
                        "Estoque insuficiente"
                );

        orderService.handleInventoryReservationFailed(event);

        verify(repository, never()).save(any(Order.class));

        verify(orderProducer, never())
                .sendPaymentRequestedMessage(any());
    }

    // ==========================================
// updateOrderStatus()
// ==========================================

    @Test
    void updateOrderStatus_ShouldCancelOrderWhenPaymentIsRejected() {

        when(repository.findById(orderId))
                .thenReturn(Optional.of(order));

        PaymentProcessedEvent event =
                new PaymentProcessedEvent(orderId, "REJECTED");

        orderService.updateOrderStatus(event);

        assertEquals(OrderStatus.CANCELED, order.getStatus());

        verify(repository).save(order);

        // O evento ainda não pode ser publicado antes do commit.
        verify(orderProducer, never())
                .sendOrderFailedMessage(any());
    }

    @Test
    void updateOrderStatus_ShouldPublishOrderFailedAfterCommit() {

        when(repository.findById(orderId))
                .thenReturn(Optional.of(order));

        PaymentProcessedEvent event =
                new PaymentProcessedEvent(orderId, "REJECTED");

        orderService.updateOrderStatus(event);

        // Antes do commit, não pode publicar.
        verify(orderProducer, never())
                .sendOrderFailedMessage(any());

        // Simula a confirmação da transação.
        simulateCommit();

        ArgumentCaptor<OrderFailedEvent> captor =
                ArgumentCaptor.forClass(OrderFailedEvent.class);

        verify(orderProducer, times(1))
                .sendOrderFailedMessage(captor.capture());

        OrderFailedEvent publishedEvent = captor.getValue();

        assertEquals(orderId, publishedEvent.orderId());
    }

    @Test
    void updateOrderStatus_ShouldNotPublishOrderFailedWhenPaymentIsApproved() {

        when(repository.findById(orderId))
                .thenReturn(Optional.of(order));

        PaymentProcessedEvent event =
                new PaymentProcessedEvent(orderId, "APPROVED");

        orderService.updateOrderStatus(event);

        simulateCommit();

        assertEquals(OrderStatus.APPROVED, order.getStatus());

        verify(repository).save(order);

        verify(orderProducer, never())
                .sendOrderFailedMessage(any());
    }

    @Test
    void updateOrderStatus_ShouldNotPublishOrderFailedWhenOrderDoesNotExist() {

        when(repository.findById(orderId))
                .thenReturn(Optional.empty());

        PaymentProcessedEvent event =
                new PaymentProcessedEvent(orderId, "REJECTED");

        orderService.updateOrderStatus(event);

        simulateCommit();

        verify(repository, never()).save(any(Order.class));

        verify(orderProducer, never())
                .sendOrderFailedMessage(any());
    }
}
