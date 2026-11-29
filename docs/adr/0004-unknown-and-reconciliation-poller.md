# ADR 0004: UNKNOWN state plus reconciliation poller, never blind retry

**Status:** accepted (Phase 4)

## Context
When a biller call times out *after* the biller received it, we can't know whether the customer's bill was paid. Retrying might pay twice. Refunding might give money away for a bill that was paid.

## Decision
- The outcome becomes **UNKNOWN**. The money stays in `BILLER_SUSPENSE`, and the agent's screen says "confirming with the biller, do not pay again".
- biller-service's `StatusPoller` asks the biller's status API with backoff. Status `SUCCESS` → COMPLETED. `FAILED` or `NOT_FOUND` (never paid) → FAILED → REVERSED (refunded to float).
- DLQ'd dispatches also become UNKNOWN and are flagged `stuck`, so they **heal themselves** when the biller comes back. Ops can see them (web: Stuck / UNKNOWN payments; Grafana).

## Consequences
- No double payments and no wrongful refunds, at the cost of a delay of minutes for affected transactions.
- Tests: `UnknownStatusReconciliationIT`, `BillerRetryAndDlqIT`, `BillPaymentProcessorTest`. Demo: `scripts/demo.sh` step 4 and the Chaos panel's "Timeouts → UNKNOWN" preset.
