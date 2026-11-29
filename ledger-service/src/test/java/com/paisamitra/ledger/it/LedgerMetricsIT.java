package com.paisamitra.ledger.it;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** The business metrics behind the Grafana dashboard (Phase 9). */
class LedgerMetricsIT extends AbstractLedgerIT {

    @Autowired MeterRegistry registry;

    private double finished(String type, String state) {
        Counter c = registry.find("paisamitra.transactions.finished").tags("type", type, "state", state).counter();
        return c == null ? 0 : c.count();
    }

    private double gauge(String name) {
        return registry.get(name).gauge().value();
    }

    @Test
    void countsFinishedTransactionsAfterCommitAndTracksLowFloatAgentsLive() {
        double topUpsBefore = finished("FLOAT_TOPUP", "COMPLETED");
        double lowBefore = gauge("paisamitra.agents.low.float");
        UUID agent = UUID.randomUUID();

        topUps.topUp(OPS_USER, agent, 150_000);   // Rs 1,500: below the Rs 2,000 low-float line

        assertThat(finished("FLOAT_TOPUP", "COMPLETED")).isEqualTo(topUpsBefore + 1);
        assertThat(gauge("paisamitra.agents.low.float")).isEqualTo(lowBefore + 1);

        topUps.topUp(OPS_USER, agent, 100_000);   // Rs 2,500: healthy again

        assertThat(finished("FLOAT_TOPUP", "COMPLETED")).isEqualTo(topUpsBefore + 2);
        assertThat(gauge("paisamitra.agents.low.float")).isEqualTo(lowBefore);
        assertThat(gauge("paisamitra.transactions.unknown")).isGreaterThanOrEqualTo(0);
    }

    @Autowired com.paisamitra.ledger.billpay.BillPayService billPay;
    @Autowired com.paisamitra.ledger.billpay.BillResultService billResults;

    @Test
    void aBillTheBillerRejectsCountsOnceAsReversedNotAlsoAsFailed() {
        double failed = finished("BILL_PAY", "FAILED");
        double reversed = finished("BILL_PAY", "REVERSED");
        UUID agent = UUID.randomUUID();
        topUps.topUp(OPS_USER, agent, 500_000);
        var txn = billPay.initiate(agent, "JIO_PREPAID", "9812345678", 29_900, null);
        UUID txnId = jdbc.queryForObject("select id from transactions where reference = ?", UUID.class, txn.reference());

        billResults.apply(new com.paisamitra.common.events.BillerResultMessage(txnId, txn.reference(),
                com.paisamitra.common.events.BillerResultMessage.Status.FAILED, null, "Invalid number", java.time.Instant.now()));

        assertThat(jdbc.queryForObject("select state from transactions where id = ?", String.class, txnId)).isEqualTo("REVERSED");
        assertThat(finished("BILL_PAY", "REVERSED")).isEqualTo(reversed + 1);
        assertThat(finished("BILL_PAY", "FAILED")).isEqualTo(failed);
    }

    @Test
    void aRejectedTransactionIsNotCounted() {
        double before = finished("CASH_IN", "COMPLETED");
        UUID agentWithNoFloat = UUID.randomUUID();
        UUID customer = UUID.randomUUID();
        identity.setTier(customer, com.paisamitra.ledger.limits.KycTier.MIN_KYC);

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> cashIns.cashIn(agentWithNoFloat, customer, 10_000));

        assertThat(finished("CASH_IN", "COMPLETED")).isEqualTo(before);
    }
}
