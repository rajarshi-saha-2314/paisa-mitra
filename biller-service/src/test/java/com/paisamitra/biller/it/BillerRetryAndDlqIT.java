package com.paisamitra.biller.it;

import com.paisamitra.biller.it.AbstractBillerIT.StubBiller.Reply;
import com.paisamitra.common.events.BillerDispatchMessage;
import com.paisamitra.common.events.BillerResultMessage;
import com.paisamitra.common.events.BillerResultMessage.Status;
import com.paisamitra.common.events.BillerType;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Resume claim R7: JMS retries for flaky billers, DLQ when they never recover, and no double payments. */
class BillerRetryAndDlqIT extends AbstractBillerIT {

    @Test
    void unreachableBillerIsRetriedViaRedeliveryUntilItAnswers() {
        STUB.on("/electricity/pay", call -> call <= 2
                ? new Reply(503, "{\"error\":\"busy\"}", 0)                       // first two attempts: never reached
                : Reply.ok("{\"status\":\"SUCCESS\",\"billerRef\":\"B-77\"}"));
        BillerDispatchMessage m = dispatch(BillerType.ELECTRICITY, "1234567890");

        send(m);
        BillerResultMessage result = awaitResult(m.txnId(), 20_000);

        assertThat(result.status()).isEqualTo(Status.SUCCESS);
        assertThat(result.billerTxnId()).isEqualTo("B-77");
        assertThat(STUB.calls("/electricity/pay")).isEqualTo(3);
        assertThat(payment(m.txnId())).containsEntry("status", "SUCCESS").containsEntry("attempts", 3);
    }

    @org.springframework.beans.factory.annotation.Autowired io.micrometer.core.instrument.MeterRegistry registry;

    @Test
    void permanentlyUnreachableBillerGoesToDlqThenSelfHealsViaThePoller() {
        double deadBefore = registry.get("paisamitra.biller.dlq.received").counter().count();
        STUB.on("/dth/pay", call -> new Reply(503, "{\"error\":\"down\"}", 0));
        BillerDispatchMessage m = dispatch(BillerType.DTH, "1234567890");

        send(m);
        BillerResultMessage dead = awaitResult(m.txnId(), 30_000);
        assertThat(dead.status()).isEqualTo(Status.UNKNOWN);                          // DLQ → UNKNOWN, never guessed
        assertThat(STUB.calls("/dth/pay")).isEqualTo(5);                              // max-delivery-attempts
        assertThat(payment(m.txnId())).containsEntry("status", "UNKNOWN").containsEntry("stuck", true);
        assertThat(registry.get("paisamitra.biller.dlq.received").counter().count()).isEqualTo(deadBefore + 1);
        assertThat(registry.get("paisamitra.biller.payments.stuck").gauge().value()).isGreaterThanOrEqualTo(1);

        // Biller comes back and has no record of the payment → it was never paid → FAILED (ledger refunds).
        STUB.on("/dth/status/" + m.reference(), call -> Reply.ok("{\"status\":\"NOT_FOUND\"}"));
        BillerResultMessage resolved = awaitResult(m.txnId(), 20_000);
        assertThat(resolved.status()).isEqualTo(Status.FAILED);
        assertThat(payment(m.txnId())).containsEntry("status", "FAILED").containsEntry("stuck", false);
    }

    @Test
    void definitiveRejectionIsNotRetried() {
        STUB.on("/recharge/pay", call -> Reply.ok("{\"code\":1,\"error\":\"Invalid number\"}"));
        BillerDispatchMessage m = dispatch(BillerType.RECHARGE, "9812345678");

        send(m);
        BillerResultMessage result = awaitResult(m.txnId(), 20_000);

        assertThat(result.status()).isEqualTo(Status.FAILED);
        assertThat(result.failureReason()).isEqualTo("Invalid number");
        assertThat(STUB.calls("/recharge/pay")).isEqualTo(1);
    }

    @Test
    void duplicateDispatchReplaysTheResultWithoutPayingTwice() {
        STUB.on("/electricity/pay", call -> Reply.ok("{\"status\":\"SUCCESS\",\"billerRef\":\"B-1\"}"));
        BillerDispatchMessage m = dispatch(BillerType.ELECTRICITY, "1234567890");

        send(m);
        assertThat(awaitResult(m.txnId(), 20_000).status()).isEqualTo(Status.SUCCESS);
        send(m);   // the ledger's outbox may deliver twice
        assertThat(awaitResult(m.txnId(), 20_000).status()).isEqualTo(Status.SUCCESS);

        assertThat(STUB.calls("/electricity/pay")).isEqualTo(1);
    }
}
