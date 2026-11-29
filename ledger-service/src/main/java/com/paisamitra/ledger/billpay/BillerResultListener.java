package com.paisamitra.ledger.billpay;

import com.paisamitra.common.events.BillerResultMessage;
import com.paisamitra.common.events.JmsQueues;
import org.springframework.jms.annotation.JmsListener;
import org.springframework.stereotype.Component;

@Component
public class BillerResultListener {

    private final BillResultService results;

    public BillerResultListener(BillResultService results) {
        this.results = results;
    }

    /** Transacted session: if applying fails (e.g. DB unavailable), the result is redelivered, not lost. */
    @JmsListener(destination = JmsQueues.BILLER_RESULT)
    public void onResult(BillerResultMessage result) {
        results.apply(result);
    }
}
