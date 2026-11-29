package com.paisamitra.ledger.metrics;

import com.paisamitra.ledger.txn.TxnState;
import com.paisamitra.ledger.txn.TxnType;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Business metrics for Grafana (scraped from /actuator/prometheus on the Docker network only):
 * <ul>
 *   <li>{@code paisamitra_transactions_finished_total{type,state}}: transactions reaching their END state (no further
 *       transition allowed; a rejected bill pay counts once, as REVERSED), counted
 *       after commit so rolled-back attempts don't inflate it</li>
 *   <li>{@code paisamitra_transactions_unknown}: bill payments waiting for the biller's answer right now</li>
 *   <li>{@code paisamitra_agents_low_float}: agents below the low-float threshold right now</li>
 * </ul>
 * Gauges are read from the database at scrape time (two indexed counts every scrape interval).
 */
@Component
public class LedgerMetrics {

    private final MeterRegistry registry;

    public LedgerMetrics(MeterRegistry registry, JdbcTemplate jdbc,
                         @Value("${paisamitra.low-float.threshold-paise:200000}") long lowFloatThresholdPaise) {
        this.registry = registry;
        Gauge.builder("paisamitra.transactions.unknown",
                        () -> count(jdbc, "select count(*) from transactions where state = 'UNKNOWN'"))
                .description("Bill payments whose outcome the biller has not confirmed yet")
                .register(registry);
        Gauge.builder("paisamitra.agents.low.float", () -> count(jdbc, """
                        select count(*) from accounts
                        where account_type = 'AGENT_FLOAT' and balance_paise * normal_sign < ?""", lowFloatThresholdPaise))
                .description("Agents whose float is below the low-float threshold")
                .register(registry);
    }

    public void finished(TxnType type, TxnState state) {
        Runnable count = () -> registry.counter("paisamitra.transactions.finished",
                "type", type.name(), "state", state.name()).increment();
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    count.run();
                }
            });
        } else {
            count.run();
        }
    }

    private static double count(JdbcTemplate jdbc, String sql, Object... args) {
        try {
            Long n = jdbc.queryForObject(sql, Long.class, args);
            return n == null ? 0 : n;
        } catch (RuntimeException e) {
            return Double.NaN;   // DB briefly unavailable: show a gap, never a misleading zero
        }
    }
}
