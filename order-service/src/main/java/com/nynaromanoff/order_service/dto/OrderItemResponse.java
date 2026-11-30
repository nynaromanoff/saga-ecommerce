package com.nynaromanoff.order_service.dto;

import java.math.BigDecimal;

public record OrderItemResponse(
        String productSku,
        Integer quantity,
        BigDecimal price
) {
}
