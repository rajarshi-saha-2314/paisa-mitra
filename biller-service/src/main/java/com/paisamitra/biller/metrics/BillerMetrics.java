package com.paisamitra.biller.metrics;

import com.paisamitra.biller.payment.BillerPaymentRepository;
import com.paisamitra.biller.payment.PaymentStatus;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

import java.util.function.LongSupplier;

/**
 * Biller health for Grafana:
 * <ul>
 *   <li>{@code paisamitra_biller_payments_unknown}: payments the reconciliation poller is still chasing</li>
 *   <li>{@code paisamitra_biller_payments_stuck}: dead-lettered or unresolved for 24 h (ops attention)</li>
 *   <li>{@code paisamitra_biller_dlq_received_total}: dispatches that exhausted every JMS redelivery. The DLQ is
 *       drained immediately (each message becomes an UNKNOWN + stuck payment), so its depth stays ~0; this counter
 *       is what shows a biller outage.</li>
 * </ul>
 */
@Component
public class BillerMetrics {

    private final Counter deadLettered;

    public BillerMetrics(MeterRegistry registry, BillerPaymentRepository payments) {
        Gauge.builder("paisamitra.biller.payments.unknown", () -> safe(() -> payments.countByStatus(PaymentStatus.UNKNOWN)))
                .description("Biller payments with an unconfirmed outcome").register(registry);
        Gauge.builder("paisamitra.biller.payments.stuck", () -> safe(payments::countByStuckTrue))
                .description("Dead-lettered or long-unresolved biller payments").register(registry);
        this.deadLettered = Counter.builder("paisamitra.biller.dlq.received")
                .description("Dispatch messages that reached DLQ.biller.dispatch").register(registry);
    }

    public void deadLettered() {
        deadLettered.increment();
    }

    private static double safe(LongSupplier count) {
        try {
            return count.getAsLong();
        } catch (RuntimeException e) {
            return Double.NaN;
        }
    }
}
