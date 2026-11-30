package com.nynaromanoff.inventory_service.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import com.nynaromanoff.inventory_service.model.InventoryReservation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface InventoryReservationRepository
        extends JpaRepository<InventoryReservation, UUID> {

    Optional<InventoryReservation> findByOrderId(UUID orderId);

    @Modifying
    @Query(value = """
        INSERT INTO inventory_reservations (
            id,
            order_id,
            status,
            created_at
        )
        VALUES (
            :id,
            :orderId,
            'RESERVED',
            CURRENT_TIMESTAMP
        )
        ON CONFLICT (order_id) DO NOTHING
        """, nativeQuery = true)
    int insertIfAbsent(@Param("id") UUID id, @Param("orderId") UUID orderId);

    long countByOrderId(UUID orderId);


    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
    SELECT reservation
    FROM InventoryReservation reservation
    WHERE reservation.orderId = :orderId
    """)
    Optional<InventoryReservation> findByOrderIdWithLock(@Param("orderId") UUID orderId);


    @Modifying
    @Query(value = """
    INSERT INTO inventory_reservations (
        id,
        order_id,
        status,
        created_at
    )
    VALUES (
        :id,
        :orderId,
        'CANCELLED',
        CURRENT_TIMESTAMP
    )
    ON CONFLICT (order_id) DO NOTHING
    """, nativeQuery = true)
    int insertCancelledIfAbsent(@Param("id") UUID id, @Param("orderId") UUID orderId);

}
