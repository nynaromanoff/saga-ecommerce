package com.nynaromanoff.order_service.dto;

import com.nynaromanoff.order_service.model.OrderStatus;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public record OrderResponse(
        UUID orderId,
        List<OrderItemResponse> items,
        BigDecimal totalValue,
        OrderStatus status,
        LocalDateTime createdAt,
        String deliveryStreet,
        String deliveryNumber,
        String deliveryZipCode
) {
}
