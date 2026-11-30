package com.nynaromanoff.order_service.dto;

import java.math.BigDecimal;
import java.util.UUID;

public record PaymentRequestedEvent(
        UUID orderId,
        BigDecimal totalValue
) {}