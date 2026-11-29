package com.paisamitra.biller.jms;

import com.paisamitra.biller.payment.BillerPayment;
import com.paisamitra.common.events.BillerResultMessage;
import com.paisamitra.common.events.BillerResultMessage.Status;
import com.paisamitra.common.events.JmsQueues;
import org.springframework.jms.core.JmsTemplate;
import org.springframework.stereotype.Component;

import java.time.Clock;

/** Tells the ledger what happened. Safe to repeat: the ledger applies results idempotently by txnId. */
@Component
public class ResultPublisher {

    private final JmsTemplate jms;
    private final Clock clock;

    public ResultPublisher(JmsTemplate jms, Clock clock) {
        this.jms = jms;
        this.clock = clock;
    }

    public void publish(BillerPayment p) {
        Status status = switch (p.getStatus()) {
            case SUCCESS -> Status.SUCCESS;
            case FAILED -> Status.FAILED;
            default -> Status.UNKNOWN;
        };
        jms.convertAndSend(JmsQueues.BILLER_RESULT, new BillerResultMessage(p.getTxnId(), p.getReference(), status,
                p.getBillerTxnId(), p.getFailureReason(), clock.instant()));
    }
}
