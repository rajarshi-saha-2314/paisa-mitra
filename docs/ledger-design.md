# Ledger design (ledger-service, Phase 2)

> Status: **APPROVED (2026-11-29) and implemented.** RBI-style KYC limits chosen.

## 1. Sign convention

Every entry stores **signed paise**: **debit = +**, **credit = −**. Each journal's entries sum to **exactly 0**.
Each account type has a **normal side**. The displayed balance is `signedBalance × (debit-normal ? +1 : −1)`, so a wallet holding ₹500 shows `+50000`.

## 2. Chart of accounts

| Account type | Kind | Normal side | One per | Can go negative? |
|---|---|---|---|---|
| `AGENT_FLOAT` | Liability: e-money the platform owes the agent | Credit | agent | **No** |
| `CUSTOMER_WALLET` | Liability: e-money owed to the customer | Credit | customer | **No** |
| `BANK_SETTLEMENT` | Asset: the platform's bank account | Debit | system | Yes |
| `BILLER_SUSPENSE` | Liability: bill money awaiting the biller's outcome (Phase 4) | Credit | system | No |
| `BILLER_PAYABLE` | Liability: owed to one biller (Phase 4). One account **per biller** (owner = UUID derived from the biller code); the shared system row seeded in V1 was removed in V4 and a CHECK forbids it | Credit | per biller | No |
| `COMMISSION_EXPENSE` | Expense (Phase 4) | Debit | system | Yes |
| `AGENT_COMMISSION_PAYABLE` | Liability (Phase 4) | Credit | agent | No |

`AGENT_CASH` (the physical cash in the agent's drawer) is a **memo** figure, not a ledger account: the platform never holds that cash, so it isn't posted. It can be derived for the UI later.

## 3. Phase 2 postings (₹500 = 50000)

| Transaction | Entries | Effect |
|---|---|---|
| **Float top-up** (agent deposits money into the platform's bank; recorded by OPS) | `BANK_SETTLEMENT +50000`, `AGENT_FLOAT −50000` | Agent can now serve ₹500 of cash-ins |
| **Cash-in** (customer hands the agent cash) | `AGENT_FLOAT +50000`, `CUSTOMER_WALLET −50000` | Agent float ↓, wallet ↑ |
| **Cash-out** (OTP-consented; agent hands over cash) | `CUSTOMER_WALLET +50000`, `AGENT_FLOAT −50000` | Wallet ↓, agent float ↑ |

**What can overdraw:** a cash-in can overdraw the **agent's float**, and a cash-out can overdraw the **customer's wallet**. Note: CLAUDE.md describes `ConcurrentFloatOverdraftIT` as "parallel cash-outs", but under these postings cash-outs *increase* float. The test therefore uses **parallel cash-ins** against a small float, and a sibling test uses parallel cash-outs against a small wallet. Same guarantee, correct direction.

## 4. Schema (ledger_db)

```
accounts         id UUID PK, account_type, owner_id UUID NULL (null = system account),
                 balance_paise BIGINT (signed), allow_negative BOOL, version BIGINT, created_at
                 UNIQUE (account_type, owner_id); system accounts unique per type
                 CHECK (allow_negative OR display balance >= 0)        <- DB backstop against overdraft

transactions     id UUID PK, reference UNIQUE ("TXN-20261129-000123"), type (FLOAT_TOPUP|CASH_IN|CASH_OUT),
                 state, agent_id, customer_id NULL, amount_paise > 0, initiated_by, created_at, updated_at, version
txn_state_history id, txn_id, from_state, to_state, reason, created_at        (append-only)

journals         id UUID PK, txn_id FK, description, created_at
journal_entries  id UUID PK, journal_id FK, account_id FK, amount_paise BIGINT <> 0, created_at
                 + DEFERRED constraint trigger: SUM(amount_paise) per journal = 0 at COMMIT
                 + journals/entries append-only (trigger), like kyc_events
```

**Belt and braces for "every journal balances":**
1. `PostingService` refuses to write an unbalanced journal (code).
2. A **deferred constraint trigger** rejects the commit if any journal doesn't sum to 0 (database).
3. `ZeroSumInvariantIT` asserts it after 1,000 random concurrent transactions (test).

## 5. Concurrency: optimistic locking

- `accounts.version` is a JPA `@Version`. Two transactions that read the same float and both try to debit it: the second UPDATE matches 0 rows, giving `OptimisticLockException`. The whole transaction (re-read balance → re-check limits → post) is **retried up to 3 times** with 10–50 ms random backoff, then `409 CONCURRENT_UPDATE`.
- Accounts are always updated in a **fixed order (by id)**, so two transactions can't deadlock on each other's rows.
- The balance check happens **inside** the retried transaction, against the freshly read balance, so an overdraft can't slip through between "check" and "debit". The DB CHECK constraint is the last line of defence.

## 6. Transaction state machine (Phase 2 part)

```
FLOAT_TOPUP:  INITIATED → COMPLETED
CASH_IN:      INITIATED → COMPLETED                      (rejected requests roll back entirely: no txn row, no entries)
CASH_OUT:     INITIATED → AWAITING_OTP → COMPLETED
                                       ↘ FAILED          (OTP attempts exceeded / expired, insufficient wallet at confirm)
```
`TxnStateMachine` holds the allowed transitions per type. Every transition is persisted in `txn_state_history`. Bill-pay states (§4.3 of CLAUDE.md) are added in Phase 4.

Cash-out funds are checked at initiation (fast feedback) and **enforced at confirmation** (authoritative, under optimistic locking). No hold is placed during the 5-minute OTP window; a hold (block-then-debit) arrives with bill pay in Phase 4, where funds really must be reserved while the biller responds.

## 7. KYC limits (Strategy: `LimitPolicy` per tier)

The tier comes from identity-service (`GET /internal/v1/customers/{id}/kyc`) on every transaction, so an upgrade takes effect immediately.

| Rule | MIN_KYC | FULL_KYC |
|---|---|---|
| Max wallet balance | ₹10,000 | ₹2,00,000 |
| Max single cash-in | ₹10,000 | ₹50,000 |
| Cash-out allowed? | **No** (RBI: no cash withdrawal from minimum-KYC wallets) | Yes |
| Max single cash-out | n/a | ₹10,000 |
| Max cash-out per day | n/a | ₹25,000 |

Errors: `422 KYC_LIMIT_EXCEEDED` (with `limit` and `tier`), `422 CASH_OUT_REQUIRES_FULL_KYC`, `422 INSUFFICIENT_FLOAT`, `422 INSUFFICIENT_BALANCE`.

## 8. Idempotency (`@Idempotent` + `IdempotencyAspect`, Redis)

- Required header `Idempotency-Key` (UUID) on every money-moving POST; missing → `400 IDEMPOTENCY_KEY_REQUIRED`.
- Redis key `idem:{callerId}:{key}`, scoped per caller so keys can't collide across users. TTL 24 h.
- `SET NX` stores `IN_PROGRESS` + a request **fingerprint** (SHA-256 of method + path + body).
  - Same key, still in progress → `409 IDEMPOTENCY_IN_PROGRESS` + `Retry-After: 1`
  - Same key, different fingerprint → `422 IDEMPOTENCY_KEY_REUSED`
  - Same key, completed → the **stored response is replayed** (same status + body) with header `Idempotent-Replayed: true`
- Stored: 2xx and deterministic 4xx business results. **Not stored:** 5xx and transient 409s (the key is released so the client can retry).

## 9. REST API (base `/api/v1/ledger`, JWT verified via identity's JWKS)

| Method | Path | Who | Purpose |
|---|---|---|---|
| POST | `/float-topups` | OPS, ADMIN | `{agentId, amountPaise}` → `201` txn |
| POST | `/cash-ins` | AGENT | `{customerId, amountPaise}` → `201` txn (COMPLETED) |
| POST | `/cash-outs` | AGENT | `{customerId, amountPaise}` → `202` txn (AWAITING_OTP); identity sends the OTP |
| POST | `/cash-outs/{reference}/confirm` | AGENT (the same agent) | `{otp}` → `200` txn (COMPLETED) |
| GET | `/agents/me/float` | AGENT | `{balancePaise}` |
| GET | `/agents/me/commission?limit=50` | AGENT | `{accruedPaise, earnedThisMonthPaise, recent:[{reference, type, billerCode, amountPaise, at}]}`; read from the agent's AGENT_COMMISSION_PAYABLE entries: accruals `+`, monthly payouts `−`. Month = IST (Phase 7) |
| GET | `/customers/me/wallet` | CUSTOMER | `{balancePaise, kycTier}` |
| GET | `/transactions/{reference}` | the agent / customer involved, OPS, ADMIN | txn + state history |
| GET | `/transactions?page=` | AGENT (own), CUSTOMER (own), OPS/ADMIN (all) | paged history |

Transaction response: `{reference, type, state, amountPaise, agentId, customerId, createdAt, updatedAt}`.

ledger → identity calls use Spring's `RestClient` with `X-Internal-Token`, 2 s connect / 3 s read timeouts. If identity is down, the transaction fails cleanly (`503 IDENTITY_UNAVAILABLE`) with nothing posted.

## 10. Tests

Unit: `PostingServiceTest` (Mockito), `LedgerRulesTest` (account normal sides, KYC limit strategies, state-machine transitions), `HttpIdentityClientTest`. Testcontainers ITs: `ZeroSumInvariantIT` (1,000 random concurrent txns → global sum 0, every account balance = sum of its entries), `ConcurrentFloatOverdraftIT`, `IdempotencyIT` (same key ×10 concurrently → one posting), `CashOutOtpIT` (identity replaced by an in-memory fake with the same OTP contract), and `LedgerApiIT` (roles, limits, DB triggers). The real identity HTTP contract is tested via `MockRestServiceServer` (no new dependency).
