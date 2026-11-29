package com.paisamitra.common.events;

import java.time.Instant;
import java.util.UUID;

/**
 * ledger-service → SNS topic {@value Topics#OPS_ALERTS} → low-float-alerts. Raised once when a debit takes an
 * agent's float from at-or-above the threshold to below it (not on every later transaction).
 *
 * @param txnId the transaction whose debit crossed the threshold
 */
public record LowFloatEvent(
        UUID eventId,
        UUID agentId,
        long balancePaise,
        long thresholdPaise,
        UUID txnId,
        Instant occurredAt) {
}
