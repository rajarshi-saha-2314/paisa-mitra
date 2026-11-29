package com.paisamitra.biller.jms;

import com.paisamitra.biller.payment.BillPaymentProcessor;
import com.paisamitra.common.events.BillerDispatchMessage;
import com.paisamitra.common.events.JmsQueues;
import org.springframework.jms.annotation.JmsListener;
import org.springframework.stereotype.Component;

@Component
public class DispatchListener {

    private final BillPaymentProcessor processor;

    public DispatchListener(BillPaymentProcessor processor) {
        this.processor = processor;
    }

    /** Transacted session: an exception here means "not consumed": Artemis redelivers (see broker.xml). */
    @JmsListener(destination = JmsQueues.BILLER_DISPATCH)
    public void onDispatch(BillerDispatchMessage message) {
        processor.process(message);
    }
}
