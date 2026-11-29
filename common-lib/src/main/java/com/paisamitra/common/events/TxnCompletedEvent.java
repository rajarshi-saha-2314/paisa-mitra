package com.paisamitra.common.events;

import java.time.Instant;
import java.util.UUID;

/**
 * ledger-service → SNS topic {@value Topics#TXN_EVENTS} → notify-sms / notify-push / audit-log.
 * Carries IDs only, never phone numbers or names: personal data stays in identity-service.
 * Delivered at least once; consumers de-duplicate on {@code eventId}.
 *
 * @param type       FLOAT_TOPUP | CASH_IN | CASH_OUT | BILL_PAY
 * @param outcome    COMPLETED, or REVERSED (a failed bill payment refunded to the agent)
 * @param customerId null when no customer is involved (top-up, walk-in bill payment)
 * @param billerCode bill payments only
 */
public record TxnCompletedEvent(
        UUID eventId,
        UUID txnId,
        String reference,
        String type,
        String outcome,
        long amountPaise,
        UUID agentId,
        UUID customerId,
        String billerCode,
        Instant occurredAt) {
}
