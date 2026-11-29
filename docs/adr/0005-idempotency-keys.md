# ADR 0005: Client-generated Idempotency-Key, Redis-backed

**Status:** accepted (Phase 2, client side Phase 7–8)

## Context
On patchy rural networks an agent taps "Pay", sees a spinner, and taps again. The first request may already have succeeded.

## Decision
- **Server:** every money-moving endpoint requires `Idempotency-Key` (the `@Idempotent` aspect).
  - Redis `SET NX` reserves the key as IN_PROGRESS (60 s TTL). The completed response is stored for 24 h and replayed with `Idempotent-Replayed: true`.
  - Reusing a key with a different body (fingerprint mismatch) → `422 IDEMPOTENCY_KEY_REUSED`.
  - A duplicate while the first is still running → `409 IDEMPOTENCY_IN_PROGRESS` + `Retry-After`.
  - 5xx and transient 409 responses aren't stored, so the key is released for a retry.
- **Clients:** one key per *logical submission*, not per HTTP request.
  - The web `useIdempotentSubmit` hook and the mobile outbox reuse the key across timeouts, 5xx and in-progress replies.
  - They generate a new key only after a definite answer, or when the user edits the form.

## Consequences
- A double tap or an automatic retry is charged exactly once, and the client can safely retry anything ambiguous.
- Tests: `IdempotencyIT` (same key ×10 concurrently → one posting), web `useIdempotentSubmit.test.ts`, mobile `queue.test.ts`. Demo: `scripts/demo.sh` step 1.
