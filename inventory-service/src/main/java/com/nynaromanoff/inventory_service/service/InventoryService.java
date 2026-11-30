package com.nynaromanoff.inventory_service.service;

import com.nynaromanoff.inventory_service.dto.*;
import com.nynaromanoff.inventory_service.model.InventoryReservation;
import com.nynaromanoff.inventory_service.model.InventoryReservationItem;
import com.nynaromanoff.inventory_service.model.ProductInventory;
import com.nynaromanoff.inventory_service.model.ReservationStatus;
import com.nynaromanoff.inventory_service.producer.InventoryEventPublisher;
import com.nynaromanoff.inventory_service.repository.InventoryRepository;
import com.nynaromanoff.inventory_service.repository.InventoryReservationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.*;

@Service
public class InventoryService {

    private static final Logger log =
            LoggerFactory.getLogger(InventoryService.class);

    private final InventoryRepository repository;
    private final InventoryReservationRepository reservationRepository;
    private final InventoryEventPublisher eventPublisher;

    public InventoryService(
            InventoryRepository repository,
            InventoryReservationRepository reservationRepository, InventoryEventPublisher eventPublisher
    ) {
        this.repository = repository;
        this.reservationRepository = reservationRepository;
        this.eventPublisher = eventPublisher;
    }

    @Transactional
    public InventoryReservation consumerOrderCreatedEvent(OrderCreatedEvent event) {

        if (event == null || event.orderId() == null) {
            throw new IllegalArgumentException(
                    "Evento ou ID do pedido inválido."
            );
        }

        int inserted = reservationRepository.insertIfAbsent(
                UUID.randomUUID(),
                event.orderId()
        );

        InventoryReservation reservation = reservationRepository
                .findByOrderIdWithLock(event.orderId())
                .orElseThrow(() -> new IllegalStateException(
                        "Não foi possível recuperar a reserva do pedido: "
                                + event.orderId()
                ));

        if (reservation.getStatus() == ReservationStatus.CANCELLED) {
            log.warn(
                    "[Inventory] Reserva ignorada: pedido já cancelado. Pedido: {}",
                    event.orderId()
            );

            return reservation;
        }

        if (inserted == 0) {
            log.info(
                    "Evento ORDER_CREATED duplicado ignorado. Pedido: {} | Status: {}",
                    event.orderId(),
                    reservation.getStatus()
            );

            return reservation;
        }

        if (reservation.getStatus() != ReservationStatus.RESERVED) {
            log.warn(
                    "[Inventory] Reserva não iniciada. Pedido: {} | Status: {}",
                    event.orderId(),
                    reservation.getStatus()
            );

            return reservation;
        }

        if (event.items() == null || event.items().isEmpty()) {
            throw new IllegalArgumentException(
                    "O pedido não possui itens."
            );
        }

        Map<String, Integer> requestedQuantities = new TreeMap<>();

        for (var item : event.items()) {

            if (item.productSku() == null || item.productSku().isBlank()) {
                throw new IllegalArgumentException("SKU inválido.");
            }

            if (item.quantity() == null || item.quantity() <= 0) {
                throw new IllegalArgumentException(
                        "Quantidade inválida para o SKU: "
                                + item.productSku()
                );
            }

            String sku = item.productSku()
                    .trim()
                    .toUpperCase(Locale.ROOT);

            try {
                requestedQuantities.merge(
                        sku,
                        item.quantity(),
                        Math::addExact
                );
            } catch (ArithmeticException exception) {
                throw new IllegalArgumentException(
                        "Quantidade excede o limite permitido para o SKU: "
                                + sku,
                        exception
                );
            }
        }

        log.info(
                "Iniciando reserva de estoque para o pedido: {}",
                event.orderId()
        );

        Map<String, ProductInventory> lockedInventories =
                new LinkedHashMap<>();

        for (String sku : requestedQuantities.keySet()) {

            Optional<ProductInventory> inventoryOptional =
                    repository.findByProductSkuWithLock(sku);

            if (inventoryOptional.isEmpty()) {

                reservation.setStatus(ReservationStatus.REJECTED);

                String reason = "Produto não encontrado no estoque: " + sku;
                reservation.setFailureReason(reason);

                publishAfterCommit(() ->
                        eventPublisher.publishInventoryReservationFailed(
                                new InventoryReservationFailedEvent(
                                        event.orderId(),
                                        reason
                                )
                        )
                );

                return reservation;
            }

            lockedInventories.put(sku, inventoryOptional.get());
        }

        for (var entry : requestedQuantities.entrySet()) {

            String sku = entry.getKey();
            int requestedQuantity = entry.getValue();

            ProductInventory inventory = lockedInventories.get(sku);

            if (inventory.getAvailableQuantity() == null
                    || inventory.getAvailableQuantity() < requestedQuantity) {

                reservation.setStatus(ReservationStatus.REJECTED);

                String reason = "Estoque insuficiente para o SKU: " + sku;
                reservation.setFailureReason(reason);

                publishAfterCommit(() ->
                        eventPublisher.publishInventoryReservationFailed(
                                new InventoryReservationFailedEvent(
                                        event.orderId(),
                                        reason
                                )
                        )
                );

                return reservation;
            }
        }

        for (var entry : requestedQuantities.entrySet()) {

            String sku = entry.getKey();
            int quantity = entry.getValue();

            ProductInventory inventory = lockedInventories.get(sku);

            inventory.setAvailableQuantity(
                    inventory.getAvailableQuantity() - quantity
            );

            InventoryReservationItem reservationItem =
                    InventoryReservationItem.builder()
                            .productSku(sku)
                            .quantity(quantity)
                            .build();

            reservation.addItem(reservationItem);

            log.info(
                    "Estoque reservado. SKU: {} | Quantidade: {} | Saldo: {}",
                    sku,
                    quantity,
                    inventory.getAvailableQuantity()
            );
        }

        repository.saveAll(lockedInventories.values());

        reservation.setStatus(ReservationStatus.RESERVED);

        publishAfterCommit(() ->
                eventPublisher.publishInventoryReserved(
                        new InventoryReservedEvent(event.orderId())
                )
        );

        return reservation;
    }

    @Transactional
    public void initializeProductInventory(ProductCreatedEvent event) {

        if (repository.findByProductSku(event.getSku()).isPresent()) {
            return;
        }

        ProductInventory inventory = ProductInventory.builder()
                .productSku(event.getSku().toUpperCase(Locale.ROOT))
                .availableQuantity(10)
                .build();

        repository.save(inventory);
    }

    @Transactional
    public Optional<ProductInventory> updateProductQuantity(
            String sku,
            UpdateQuantityDTO dto
    ) {
        return repository.findByProductSku(sku.toUpperCase(Locale.ROOT))
                .map(inventory -> {
                    inventory.setAvailableQuantity(dto.quantity());
                    return repository.save(inventory);
                });
    }

    @Transactional
    public void compensateReservation(UUID orderId) {

        if (orderId == null) {
            throw new IllegalArgumentException(
                    "ID do pedido inválido para compensação."
            );
        }

        log.info(
                "Iniciando compensação de estoque para o pedido: {}",
                orderId
        );

        reservationRepository.insertCancelledIfAbsent(
                UUID.randomUUID(),
                orderId
        );

        InventoryReservation reservation = reservationRepository
                .findByOrderIdWithLock(orderId)
                .orElseThrow(() -> new IllegalStateException(
                        "Não foi possível recuperar o registro do pedido: "
                                + orderId
                ));

        if (reservation.getStatus() == ReservationStatus.CANCELLED) {

            log.info(
                    "[Inventory] Pedido marcado como CANCELLED. " +
                            "Nenhum estoque precisava ser devolvido. Pedido: {}",
                    orderId
            );

            return;
        }

        /*
         * Compensação já realizada anteriormente.
         */
        if (reservation.getStatus() == ReservationStatus.COMPENSATED) {

            log.info(
                    "Compensação duplicada ignorada. Pedido: {}",
                    orderId
            );

            return;
        }

        if (reservation.getStatus() == ReservationStatus.REJECTED) {

            log.info(
                    "Compensação ignorada: pedido {} teve reserva rejeitada.",
                    orderId
            );

            return;
        }

        if (reservation.getStatus() != ReservationStatus.RESERVED) {
            throw new IllegalStateException(
                    "Status inválido para compensação: "
                            + reservation.getStatus()
            );
        }

        if (reservation.getItems() == null
                || reservation.getItems().isEmpty()) {

            throw new IllegalStateException(
                    "A reserva não possui itens para compensar: " + orderId
            );
        }

        Map<String, Integer> quantitiesToReturn = new TreeMap<>();

        for (InventoryReservationItem item : reservation.getItems()) {

            if (item.getProductSku() == null
                    || item.getProductSku().isBlank()
                    || item.getQuantity() == null
                    || item.getQuantity() <= 0) {

                throw new IllegalStateException(
                        "Item inválido na reserva do pedido: " + orderId
                );
            }

            try {
                quantitiesToReturn.merge(
                        item.getProductSku(),
                        item.getQuantity(),
                        Math::addExact
                );
            } catch (ArithmeticException exception) {
                throw new IllegalStateException(
                        "Quantidade inválida para compensação do SKU: "
                                + item.getProductSku(),
                        exception
                );
            }
        }

        Map<String, ProductInventory> lockedInventories =
                new LinkedHashMap<>();

        for (String sku : quantitiesToReturn.keySet()) {

            ProductInventory inventory = repository
                    .findByProductSkuWithLock(sku)
                    .orElseThrow(() -> new IllegalStateException(
                            "Produto não encontrado durante compensação: " + sku
                    ));

            lockedInventories.put(sku, inventory);
        }

        for (var entry : quantitiesToReturn.entrySet()) {

            String sku = entry.getKey();
            int quantity = entry.getValue();

            ProductInventory inventory = lockedInventories.get(sku);

            if (inventory.getAvailableQuantity() == null) {
                throw new IllegalStateException(
                        "Estoque inválido durante compensação do SKU: " + sku
                );
            }

            try {
                Math.addExact(
                        inventory.getAvailableQuantity(),
                        quantity
                );
            } catch (ArithmeticException exception) {
                throw new IllegalStateException(
                        "Estoque excede o limite permitido para o SKU: " + sku,
                        exception
                );
            }
        }

        for (var entry : quantitiesToReturn.entrySet()) {

            String sku = entry.getKey();
            int quantity = entry.getValue();

            ProductInventory inventory = lockedInventories.get(sku);

            int updatedQuantity = Math.addExact(
                    inventory.getAvailableQuantity(),
                    quantity
            );

            inventory.setAvailableQuantity(updatedQuantity);

            log.info(
                    "Estoque devolvido. SKU: {} | Quantidade: {} | Saldo: {}",
                    sku,
                    quantity,
                    updatedQuantity
            );
        }

        repository.saveAll(lockedInventories.values());

        reservation.setStatus(ReservationStatus.COMPENSATED);

        log.info(
                "Compensação concluída com sucesso para o pedido: {}",
                orderId
        );
    }

    private void publishAfterCommit(Runnable action) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new IllegalStateException(
                    "Não existe uma transação ativa para registrar a publicação do evento."
            );
        }

        TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        action.run();
                    }
                }
        );
    }
}
