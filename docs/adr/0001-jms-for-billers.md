# ADR 0001: JMS (Artemis) between ledger and biller-service

**Status:** accepted (Phase 4)

## Context
Biller APIs are slow and flaky: seconds of latency, 503s, timeouts. Calling them synchronously from the ledger would hold database transactions and agent requests hostage, and a crash mid-call would lose track of the payment.

## Decision
- The ledger blocks the funds and writes a dispatch row to a **transactional outbox** in the same database transaction, then answers `202`.
- A relay publishes the row to the Artemis queue `biller.dispatch`. biller-service consumes it inside a JMS transaction and replies on `biller.result`.
- Artemis redelivers with backoff (5 attempts, 2 s doubling, 30 s cap), then moves the message to `DLQ.biller.dispatch`.
- **Only "never reached" failures are retried** (connect error, 503, open circuit). A response timeout after the biller may have accepted the payment is **UNKNOWN**: never retried, owned by the reconciliation poller (ADR 0004).

## Consequences
- Agents get an immediate answer, and the UI follows the transaction until it's final.
- No payment is lost on a crash (outbox + JMS), and none is paid twice: `biller_payments` is unique per transaction, and in-flight duplicates become UNKNOWN.
- More moving parts (broker, relay, two queues). Tests: `BillPayEndToEndIT`, `BillerRetryAndDlqIT`, `BillPaymentProcessorTest`.
