package com.nynaromanoff.inventory_service.model;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.Check;
import org.hibernate.annotations.UuidGenerator;

import java.util.UUID;

@Entity
@Table(
        name = "inventories",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uk_inventory_product_sku",
                        columnNames = "product_sku"
                )
        }
)
@Check(
        name = "chk_inventory_available_quantity",
        constraints = "available_quantity >= 0"
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ProductInventory {

    @Id
    @UuidGenerator
    private UUID id;

    @Column(
            name = "product_sku",
            nullable = false,
            length = 255
    )
    private String productSku;

    @Column(
            name = "available_quantity",
            nullable = false
    )
    private Integer availableQuantity;
}
