# ADR 0007: Reconcile against the ledger API, settle only MATCHED, look one day across

**Status:** accepted (Phase 6, cross-day window Phase 9)

## Context
Every night each biller sends a settlement file. We must pay each biller exactly what both sides agree on, flag everything else for ops, and never pay twice.

## Decision
- settlement-service never reads the ledger's database. It fetches completed bill payments through `/internal/v1/bill-payments` and posts through idempotent internal endpoints, whose `external_ref` is unique: `SETTLE-<biller>-<date>`, `PAYOUT-<agent>-<period>`.
- The Spring Batch `billerReconJob` runs per biller and day: prepare → fetch the CSV → snapshot the ledger → match (chunked) → find what the file is missing. Each reference is classified MATCHED, AMOUNT_MISMATCH, MISSING_OURS or MISSING_THEIRS. Exceptions go to an ops queue, and RESOLVED exceptions stay resolved across reruns.
- **Settlement pays only MATCHED totals.**
- **Cross-midnight (Phase 9):** our ledger dates a payment when it starts; the biller dates it when it's paid (same day or later).
  - A file row missing from our day D is looked up in our D−1. If found, it's MATCHED on D and paid with D.
  - A ledger row missing from the file is looked up in the biller's D+1 file. If found, it's CARRIED_OVER: no exception, and it's paid when D+1 matches it.
  - A D−1 MISSING_THEIRS exception that D later matches is resolved automatically.

## Consequences
- Each service owns its own database, and reruns are safe at every level.
- Tests: `BillerReconJobIT` (including `crossMidnightPayments…`), `SettlementJobIT`, `CommissionPayoutJobIT`, `LedgerInternalApiIT`.
