package com.nynaromanoff.payment_service.observability;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;

import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

@Component
public class PaymentMetrics {

    private final Counter processedPayments;
    private final Counter failedPayments;
    private final Counter transientFailures;
    private final Counter permanentFailures;

    private final Timer processingDuration;

    public PaymentMetrics(MeterRegistry registry) {

        this.processedPayments = Counter.builder("payment.processed")
                .description("Quantidade de pagamentos processados com sucesso")
                .register(registry);

        this.failedPayments = Counter.builder("payment.failed")
                .description("Quantidade de falhas no processamento de pagamentos")
                .register(registry);

        this.transientFailures = Counter.builder("payment.transient.failures")
                .description("Quantidade de falhas temporárias")
                .register(registry);

        this.permanentFailures = Counter.builder("payment.permanent.failures")
                .description("Quantidade de falhas permanentes")
                .register(registry);

        this.processingDuration = Timer.builder("payment.processing.duration")
                .description("Tempo de processamento dos pagamentos")
                .publishPercentileHistogram()
                .register(registry);
    }

    public void incrementProcessed() {
        processedPayments.increment();
    }

    public void incrementFailed() {
        failedPayments.increment();
    }

    public void incrementTransientFailure() {
        transientFailures.increment();
    }

    public void incrementPermanentFailure() {
        permanentFailures.increment();
    }

    public Timer.Sample startProcessing() {
        return Timer.start();
    }

    public void stopProcessing(Timer.Sample sample) {
        sample.stop(processingDuration);
    }
}
