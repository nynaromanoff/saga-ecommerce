package com.nynaromanoff.payment_service.service;

import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.PreparedStatement;
import java.util.UUID;

@Service
public class PaymentOrderLockService {

    private final JdbcTemplate jdbcTemplate;

    public PaymentOrderLockService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void acquireLock(UUID orderId) {

        jdbcTemplate.execute((ConnectionCallback<Void>) connection -> {

            try (PreparedStatement statement = connection.prepareStatement(
                    """
                    SELECT pg_advisory_xact_lock(
                        hashtextextended(?, 0)
                    )
                    """
            )) {

                statement.setString(1, orderId.toString());
                statement.execute();
            }
            return null;
        });
    }
}
