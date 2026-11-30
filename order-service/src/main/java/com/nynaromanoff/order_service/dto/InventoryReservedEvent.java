package com.nynaromanoff.order_service.dto;

import java.util.UUID;

public record InventoryReservedEvent(
        UUID orderId
) {}
