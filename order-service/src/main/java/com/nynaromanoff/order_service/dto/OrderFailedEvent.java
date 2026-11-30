package com.nynaromanoff.order_service.dto;

import java.util.UUID;

public record OrderFailedEvent(
        UUID orderId
) {}