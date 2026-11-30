package com.nynaromanoff.payment_service.service;

import com.nynaromanoff.payment_service.dto.OrderCreatedEvent;
import com.nynaromanoff.payment_service.model.Payment;
import com.nynaromanoff.payment_service.repository.PaymentRepository;
import com.stripe.model.PaymentIntent;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@SpringBootTest(properties = {
        "spring.rabbitmq.listener.simple.auto-startup=false"
})
@Testcontainers
class PaymentServiceConcurrencyIntegrationTest {

    @Container
    static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer("postgres:17-alpine")
                    .withDatabaseName("payment_test")
                    .withUsername("test")
                    .withPassword("test");

    @DynamicPropertySource
    static void configureDatabase(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name",
                () -> "org.postgresql.Driver");
    }

    @Autowired
    private PaymentService paymentService;

    @Autowired
    private PaymentRepository repository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private StripeService stripeService;

    @BeforeEach
    void cleanDatabase() {
        repository.deleteAll();
        reset(stripeService);
    }

    @Test
    void shouldPreventDuplicatePaymentIntentWhenTwoEventsAreProcessedConcurrently()
            throws Exception {

        // Arrange
        UUID orderId = UUID.randomUUID();
        BigDecimal totalValue = new BigDecimal("150.00");

        OrderCreatedEvent event = new OrderCreatedEvent(
                orderId,
                totalValue
        );

        PaymentIntent paymentIntent = mock(PaymentIntent.class);

        when(paymentIntent.getId())
                .thenReturn("pi_concurrency_test");

        CountDownLatch stripeCallStarted = new CountDownLatch(1);
        CountDownLatch allowStripeToFinish = new CountDownLatch(1);
        CountDownLatch secondThreadStarted = new CountDownLatch(1);

        when(stripeService.createPaymentIntent(totalValue, orderId))
                .thenAnswer(invocation -> {

                    stripeCallStarted.countDown();

                    boolean released = allowStripeToFinish.await(
                            10,
                            TimeUnit.SECONDS
                    );

                    if (!released) {
                        throw new IllegalStateException(
                                "Timeout aguardando liberação do Stripe simulado."
                        );
                    }

                    return paymentIntent;
                });

        ExecutorService executor = Executors.newFixedThreadPool(2);

        try {

            // Act - primeira thread
            Future<?> firstExecution = executor.submit(() -> {
                paymentService.processOrderCreatedEvent(event);
                return null;
            });

            assertTrue(
                    stripeCallStarted.await(10, TimeUnit.SECONDS),
                    "A primeira thread não chegou ao Stripe."
            );

            // Act - segunda thread
            Future<?> secondExecution = executor.submit(() -> {
                secondThreadStarted.countDown();

                paymentService.processOrderCreatedEvent(event);

                return null;
            });

            assertTrue(
                    secondThreadStarted.await(10, TimeUnit.SECONDS),
                    "A segunda thread não foi iniciada."
            );

            // Confirma que a segunda thread está esperando
            // pelo advisory lock no PostgreSQL.
            assertTrue(
                    waitForAdvisoryLock(),
                    "A segunda thread não ficou aguardando o advisory lock."
            );

            // Libera a primeira thread para finalizar o pagamento.
            allowStripeToFinish.countDown();

            firstExecution.get(15, TimeUnit.SECONDS);
            secondExecution.get(15, TimeUnit.SECONDS);

        } finally {
            allowStripeToFinish.countDown();
            executor.shutdownNow();
            executor.awaitTermination(5, TimeUnit.SECONDS);
        }

        // Assert - apenas um pagamento deve existir
        assertEquals(
                1L,
                repository.count(),
                "Deveria existir apenas um pagamento no banco."
        );

        Payment savedPayment = repository.findByOrderId(orderId)
                .orElseThrow();

        assertEquals(orderId, savedPayment.getOrderId());
        assertEquals(
                0,
                totalValue.compareTo(savedPayment.getValue())
        );

        verify(stripeService, times(1))
                .createPaymentIntent(totalValue, orderId);

    }

    private boolean waitForAdvisoryLock() throws InterruptedException {

        long timeout = System.nanoTime()
                + TimeUnit.SECONDS.toNanos(5);

        while (System.nanoTime() < timeout) {

            Integer waitingLocks = jdbcTemplate.queryForObject(
                    """
                    SELECT COUNT(*)
                    FROM pg_locks
                    WHERE locktype = 'advisory'
                      AND granted = false
                    """,
                    Integer.class
            );

            if (waitingLocks != null && waitingLocks > 0) {
                return true;
            }

            Thread.sleep(25);
        }

        return false;
    }
}
