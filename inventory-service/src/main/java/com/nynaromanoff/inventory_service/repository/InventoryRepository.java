package com.nynaromanoff.inventory_service.repository;

import com.nynaromanoff.inventory_service.model.ProductInventory;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface InventoryRepository extends JpaRepository<ProductInventory, UUID> {

    Optional<ProductInventory> findByProductSku(String productSku);

    Optional<ProductInventory> findByProductSkuIgnoreCase(String productSku);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
        SELECT inventory
        FROM ProductInventory inventory
        WHERE LOWER(inventory.productSku) = LOWER(:productSku)
    """)
    Optional<ProductInventory> findByProductSkuWithLock(
            @Param("productSku") String productSku
    );
}
