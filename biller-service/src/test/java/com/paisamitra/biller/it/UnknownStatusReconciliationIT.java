package com.paisamitra.biller.it;

import com.paisamitra.biller.it.AbstractBillerIT.StubBiller.Reply;
import com.paisamitra.common.events.BillerDispatchMessage;
import com.paisamitra.common.events.BillerResultMessage.Status;
import com.paisamitra.common.events.BillerType;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Resume claim R8: a payment whose outcome is unclear (the biller answered too late) is NEVER re-sent;
 * it becomes UNKNOWN and the reconciliation poller asks the biller until it gets a definitive answer.
 */
class UnknownStatusReconciliationIT extends AbstractBillerIT {

    @Test
    void timedOutPaymentBecomesUnknownThenResolvesToSuccessWithoutAnyRetry() {
        // The biller takes 2 s (our read timeout is 1 s): it processed the payment, we just never heard back.
        STUB.on("/recharge/pay", call -> new Reply(200, "{\"code\":0,\"operatorRef\":\"OP-5\"}", 2_000));
        BillerDispatchMessage m = dispatch(BillerType.RECHARGE, "9812345678");
        STUB.on("/recharge/status/" + m.reference(), call -> call < 3
                ? Reply.ok("{\"status\":\"PENDING\"}")
                : Reply.ok("{\"status\":\"SUCCESS\"}"));

        send(m);
        assertThat(awaitResult(m.txnId(), 20_000).status()).isEqualTo(Status.UNKNOWN);
        assertThat(awaitResult(m.txnId(), 20_000).status()).isEqualTo(Status.SUCCESS);

        assertThat(STUB.calls("/recharge/pay")).as("ambiguous payment must never be re-sent").isEqualTo(1);
        assertThat(STUB.calls("/recharge/status/" + m.reference())).isGreaterThanOrEqualTo(3);
        assertThat(payment(m.txnId())).containsEntry("status", "SUCCESS");
    }

    @Test
    void unknownPaymentThatTheBillerRejectedResolvesToFailed() {
        STUB.on("/electricity/pay", call -> new Reply(500, "{}", 0));   // 5xx after sending: ambiguous
        BillerDispatchMessage m = dispatch(BillerType.ELECTRICITY, "1234567890");
        STUB.on("/electricity/status/" + m.reference(), call -> Reply.ok("{\"status\":\"FAILED\"}"));

        send(m);
        assertThat(awaitResult(m.txnId(), 20_000).status()).isEqualTo(Status.UNKNOWN);
        assertThat(awaitResult(m.txnId(), 20_000).status()).isEqualTo(Status.FAILED);
        assertThat(STUB.calls("/electricity/pay")).isEqualTo(1);
    }
}
