# ADR 0003: Optimistic locking for agent float

**Status:** accepted (Phase 2)

## Context
One agent's float is debited by cash-ins and bill payments that can arrive concurrently: two phones, retries, the result listener. A lost update would let the float go negative. In other words, money would be created.

## Decision
- `Account` carries a JPA `@Version`. A concurrent update fails with `ObjectOptimisticLockingFailureException`, and `RetryingTransactionExecutor` reruns the whole transaction up to 3 times with 10–50 ms of random jitter. `hibernate.order_updates` gives a fixed lock order, avoiding deadlocks.
- Defence in depth: a database `CHECK (allow_negative OR balance * normal_sign >= 0)` makes an overdraft impossible even if application code had a bug.
- If the retries are exhausted, the client gets `409 CONCURRENT_UPDATE` with `Retry-After`. The web client's idempotent-submit hook retries with the same key.

## Consequences
- There are no long-held row locks in the normal case, and contention is rare per agent.
- Tests: `ConcurrentFloatOverdraftIT` (parallel debits never overdraw), `ZeroSumInvariantIT` (1,000 random concurrent transactions; ledger sums to 0).
