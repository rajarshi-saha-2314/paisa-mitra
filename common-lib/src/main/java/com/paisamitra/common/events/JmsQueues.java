package com.paisamitra.common.events;

/**
 * JMS destinations (defined in infra/artemis/broker.xml) and the logical type ids carried in the
 * {@value #TYPE_PROPERTY} message property. Logical ids, not Java class names, so services can evolve
 * their packages independently.
 */
public final class JmsQueues {

    public static final String BILLER_DISPATCH = "biller.dispatch";
    public static final String BILLER_RESULT = "biller.result";
    public static final String BILLER_DISPATCH_DLQ = "DLQ.biller.dispatch";

    public static final String TYPE_PROPERTY = "_type";
    public static final String TYPE_DISPATCH = "BillerDispatch";
    public static final String TYPE_RESULT = "BillerResult";

    private JmsQueues() {
    }
}
