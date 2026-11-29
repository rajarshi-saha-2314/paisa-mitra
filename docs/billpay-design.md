# Bill-payment design (Phase 4)

> Status: **APPROVED (2026-11-29)**: outbox, failure rules, commission + per-biller payable, defaults.

## 1. Flow

```
agent ──POST /api/v1/ledger/bill-payments──▶ ledger-service
   ledger, ONE DB transaction:
     validate biller + account number (biller-service /internal), create txn
     post  Dr AGENT_FLOAT / Cr BILLER_SUSPENSE           ← funds blocked: agent can't double-spend them
     state INITIATED → FUNDS_BLOCKED, write OUTBOX row (BillerDispatchMessage)
   OutboxRelay (every 500 ms): send to JMS biller.dispatch, mark published, state → SENT_TO_BILLER
biller-service DispatchListener (biller.dispatch):
     idempotent on txnId → BillerAdapterFactory → adapter (circuit breaker + timeout) → mock-billers
     → publishes BillerResultMessage on biller.result
ledger BillerResultListener (biller.result), idempotent on txnId:
     SUCCESS → Dr BILLER_SUSPENSE / Cr BILLER_PAYABLE  +  Dr COMMISSION_EXPENSE / Cr AGENT_COMMISSION_PAYABLE → COMPLETED
     FAILED  → Dr BILLER_SUSPENSE / Cr AGENT_FLOAT (reversal) → FAILED → REVERSED
     UNKNOWN → state UNKNOWN (no posting; money stays safely in suspense) … later SUCCESS or FAILED
```

## 2. State machine (BILL_PAY)

```
INITIATED → FUNDS_BLOCKED → SENT_TO_BILLER ─┬→ COMPLETED            (= SUCCESS)
                                            ├→ FAILED → REVERSED
                                            └→ UNKNOWN ─┬→ COMPLETED
                                                        └→ FAILED → REVERSED
```
`COMPLETED` is used as the success state for every transaction type (one success state across the API).
A result can also arrive while the txn is still `FUNDS_BLOCKED` (the relay marked it sent after the biller
already answered), so `FUNDS_BLOCKED → COMPLETED/FAILED/UNKNOWN` is allowed too.

## 3. Getting the message out reliably: transactional outbox

The block posting and the "please pay" message must be all-or-nothing. With a plain `jmsTemplate.send()` after
commit, a broker hiccup at that moment loses the message: the customer's money sits in suspense forever.
**Outbox:** the message is written to an `outbox` table in the SAME DB transaction as the posting; a relay
publishes it to Artemis and marks it sent. At-least-once delivery + idempotent consumers (txnId) = effectively once.
The same outbox carries SNS events in Phase 5.

## 4. Failure classification (biller-service) — the key money-safety rule

| What happened at the biller call | Meaning | Action |
|---|---|---|
| Biller replies SUCCESS | paid | result SUCCESS |
| Biller replies FAILED (e.g. invalid consumer no.) | definitely not paid | result FAILED → reversal |
| Connection refused / circuit breaker OPEN / HTTP 503 before acceptance | **request never reached the biller** | throw → JMS **redelivery** with backoff (2 s, 4 s, 8 s, 16 s; 5 attempts) |
| Read **timeout** / 5xx after the request was sent | **ambiguous: it may have been paid** | **never retry the payment**; save as UNKNOWN, result UNKNOWN, poller queries `/status/{ref}` |
| 5 redeliveries exhausted → `DLQ.biller.dispatch` | biller unreachable | DlqListener records the payment as UNKNOWN + `stuck=true` (ops sees it); poller keeps asking `/status` and resolves it when the biller is back (`NOT_FOUND` ⇒ never paid ⇒ FAILED ⇒ reversal) |

Double-payment protection: every `/pay` call carries our transaction reference; mock-billers (like real BBPS
billers) treat it as an idempotency key, so even a duplicate request can't pay twice.

## 5. Reconciliation poller (biller-service)

`@Scheduled` every 10 s: picks UNKNOWN payments whose `next_poll_at` is due (`FOR UPDATE SKIP LOCKED`, safe with
several instances), calls `/status/{ref}`; SUCCESS/FAILED → publishes the final result; still pending → backoff
(30 s, 1 m, 2 m, 4 m … capped at 15 m). After 24 h unresolved → `stuck=true` (ops alert in Phase 5).

## 6. Commission (Strategy: `CommissionRule` per biller type), posted on SUCCESS

| Biller type | Rule |
|---|---|
| ELECTRICITY | 0.5 % of amount, min ₹2, max ₹25 |
| DTH | flat ₹5 |
| RECHARGE | 2 % of amount, max ₹20 |

Integer arithmetic in paise, rounding **down** (never overpay commission). Paid out to agents by Phase 6's
`CommissionPayoutJob` (Dr AGENT_COMMISSION_PAYABLE / Cr AGENT_FLOAT).

**Biller payable per biller:** `BILLER_PAYABLE` accounts are opened per biller (owner = biller id) instead of
one shared account, so Phase 6 settles each biller exactly what we owe it. `BILLER_SUSPENSE` stays a single system account.

## 7. Components

- **mock-billers** (8090): `POST /{type}/pay {reference, accountRef, amountPaise}` → `SUCCESS | FAILED`,
  idempotent on `reference`; `GET /{type}/status/{reference}` → `SUCCESS | FAILED | PENDING | NOT_FOUND`;
  chaos `PUT /chaos {latencyMs, failureRate, unavailableRate, timeoutRate}` adjustable at runtime
  (`timeoutRate`: the biller *does* process the payment but answers too late, which is the realistic UNKNOWN case). In-memory store.
  Daily report CSV comes in Phase 6.
- **biller-service** (8083, biller_db): `billers` catalogue (seeded: BSES_DELHI electricity, TATA_PLAY DTH,
  JIO_PREPAID recharge), `biller_payments` (txn_id UNIQUE, status, attempts, next_poll_at, stuck);
  `BillerAdapter` + Electricity/Dth/Recharge adapters (**Adapter**), `BillerAdapterFactory` (**Factory**),
  `BillerValidationStrategy` per type (**Strategy**: 10–12 digit consumer no., 10-digit DTH id, valid mobile);
  Resilience4j circuit breaker per biller type (50 % failures over 20 calls → open 30 s) + 5 s read timeout.
  Internal API for ledger: `GET /internal/v1/billers/{code}`, `POST /internal/v1/billers/{code}/validate`.
  Public: `GET /api/v1/billers` (catalogue, any logged-in user), `GET /api/v1/billers/payments?status=` (OPS).
- **ledger-service**: `BillPayService`, `outbox` table + `OutboxRelay`, `BillerResultListener`, `CommissionRule`s.
- **api-gateway**: new route `/api/v1/billers/**` → biller-service.
- **Messages** (`common-lib/events`, JSON on JMS):
  `BillerDispatchMessage(txnId, reference, billerCode, billerType, accountRef, amountPaise, agentId, requestedAt)`,
  `BillerResultMessage(txnId, reference, status SUCCESS|FAILED|UNKNOWN, billerTxnId, failureReason, occurredAt)`.

## 8. Tests

Adapter unit tests with Spring's `MockRestServiceServer` (no WireMock dependency); `BillerRetryAndDlqIT`
(Testcontainers Artemis: transient failures retried, then DLQ → UNKNOWN+stuck); `UnknownStatusReconciliationIT`
(timeout → UNKNOWN → poller → SUCCESS/FAILED); `BillPayEndToEndIT` (success, failure→reversal, unknown→resolved,
asserting ledger balances and zero-sum); `OutboxRelayIT`; commission rule unit tests.
