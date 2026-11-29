# ADR 0006: Signed integer paise and normal balances

**Status:** accepted (Phase 2)

## Context
Money must never drift: no floating-point rounding, and no journal that creates or destroys value.

## Decision
- All amounts are `long` **paise**, end to end (database `BIGINT`, Java `long`, JSON integers). Clients parse "12.50" with string arithmetic, never `parseFloat`.
- Journal entries are **signed** (debit `+`, credit `−`), so a balanced journal sums to exactly 0.
- Each account has a normal side: +1 for debit-normal assets and expenses, −1 for credit-normal liabilities.
  - Agent float and customer wallets are **liabilities** (we owe them), so they are credit-normal.
  - Displayed balance = `balance × normal_sign`.
- Balance is enforced three ways: in `PostingService`, by a deferred database constraint trigger, and by the `ZeroSumInvariantIT` test.

## Consequences
- The bookkeeping is standard, and an accountant can read it. Every flow's postings are documented in [ledger-design.md](../ledger-design.md).
- Biller payables are kept **per biller**. V4 removed an unused shared system account and added a CHECK so it can't return.
