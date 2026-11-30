package com.nynaromanoff.inventory_service.dto;

import java.util.UUID;

public record OrderFailedEvent(
        UUID orderId
) {}