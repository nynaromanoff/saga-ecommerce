package com.nynaromanoff.inventory_service.dto;

import java.util.UUID;

public record InventoryReservedEvent(
        UUID orderId
) {}