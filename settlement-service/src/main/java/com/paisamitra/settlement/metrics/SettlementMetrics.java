package com.paisamitra.settlement.metrics;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * {@code paisamitra_recon_exceptions_open}: reconciliation exceptions waiting for ops. Spring Batch also publishes
 * its own {@code spring_batch_job_*} timers (job duration and outcome) automatically.
 */
@Component
public class SettlementMetrics {

    public SettlementMetrics(MeterRegistry registry, JdbcTemplate jdbc) {
        Gauge.builder("paisamitra.recon.exceptions.open", () -> {
                    try {
                        Long n = jdbc.queryForObject("select count(*) from recon_exceptions where status = 'OPEN'", Long.class);
                        return n == null ? 0 : n;
                    } catch (RuntimeException e) {
                        return Double.NaN;
                    }
                })
                .description("Reconciliation exceptions not yet resolved by ops")
                .register(registry);
    }
}
