package com.paisamitra.common.events;

import java.time.Instant;
import java.util.UUID;

/**
 * ledger-service → biller-service on JMS queue {@value JmsQueues#BILLER_DISPATCH}: "pay this bill".
 * Sent at least once (transactional outbox), so consumers must be idempotent on {@code txnId}.
 *
 * @param reference our transaction reference, also sent to the biller as its idempotency key
 */
public record BillerDispatchMessage(
        UUID txnId,
        String reference,
        String billerCode,
        BillerType billerType,
        String accountRef,
        long amountPaise,
        UUID agentId,
        Instant requestedAt) {
}
