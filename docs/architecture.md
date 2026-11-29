# Architecture

PaisaMitra is a set of Spring Boot services behind one gateway. Each service owns its own PostgreSQL database, and none reads another's. Services talk over HTTP (synchronous, with an internal token), JMS (biller work) and SNS→SQS (notifications).

```mermaid
flowchart LR
    subgraph Clients
        WEB["Web dashboard<br/>React · Vercel"]
        APP["Customer app<br/>React Native · APK"]
    end
    NGROK(["ngrok static domain<br/>(only public entry)"])
    WEB --> NGROK
    APP --> NGROK
    NGROK --> GW

    subgraph Docker["Docker Compose (developer machine)"]
        GW["api-gateway :8080<br/>JWT · rate limit · CORS<br/>/internal/** denied"]
        ID["identity-service<br/>agents · customers · KYC<br/>JWT/JWKS · OTP · MPIN"]
        LED["ledger-service<br/>double-entry ledger<br/>idempotency · limits · outbox"]
        BIL["biller-service<br/>adapters · circuit breaker<br/>reconciliation poller"]
        SET["settlement-service<br/>Spring Batch: recon ·<br/>settlement · payout"]
        NOT["notification-service<br/>SMS · push · audit · alerts"]
        MB["mock-billers<br/>chaos + daily CSV"]

        PG[("PostgreSQL<br/>1 DB per service")]
        RD[("Redis<br/>idempotency · OTP ·<br/>refresh tokens · rate limits")]
        MQ{{"Artemis JMS<br/>biller.dispatch / result<br/>+ DLQ"}}
        LS{{"LocalStack<br/>SNS topics → SQS queues<br/>+ DLQs"}}
    end

    GW --> ID & LED & BIL & SET & NOT
    LED -- "OTP, KYC (internal)" --> ID
    LED -- "outbox → dispatch" --> MQ
    MQ --> BIL
    BIL -- result --> MQ
    MQ --> LED
    BIL -- "pay / status" --> MB
    LED -- "outbox → TxnCompleted, LowFloat" --> LS
    LS --> NOT
    NOT -- "contact (internal)" --> ID
    SET -- "bill payments, settle, payout (internal)" --> LED
    SET -- "daily CSV" --> MB
    SET -- "biller list (internal)" --> BIL
```

The observability stack (`make observe`) adds Prometheus, which scrapes every service's `/actuator/prometheus` on the Docker network, and Grafana. The gateway's actuator lives on a private management port, so the tunnel never exposes it.

## Key flows

### Cash-in (synchronous)
Agent → gateway → ledger. Inside one database transaction, the ledger:
- checks the Idempotency-Key in Redis;
- checks the customer's KYC limits with identity (Strategy per tier);
- posts **Dr AGENT_FLOAT / Cr CUSTOMER_WALLET**. Both are liabilities: the agent's float shrinks and the customer's wallet grows;
- sets COMPLETED.

The outbox then publishes `TxnCompleted` to SNS, and the customer gets an SMS receipt in their language.

### Cash-out with OTP consent
1. `POST /cash-outs` → AWAITING_OTP. identity texts the customer an OTP that is bound to customer, transaction reference and amount.
2. The customer reads it out to the agent, and `POST /cash-outs/{ref}/confirm` verifies and consumes it atomically (a Lua script).
3. The ledger posts **Dr CUSTOMER_WALLET / Cr AGENT_FLOAT**, and the agent hands over the cash.

An expired, already-used, missing or brute-forced OTP each gets its own error code.

### Bill payment (asynchronous)
1. **Ledger** (one transaction): blocks the amount (Dr AGENT_FLOAT / Cr BILLER_SUSPENSE), sets FUNDS_BLOCKED, and writes a dispatch row to the **outbox**. Then it answers `202`.
2. **Outbox relay** → JMS `biller.dispatch`.
3. **biller-service** calls the biller through an adapter wrapped in a circuit breaker:
   - **Paid** → SUCCESS.
   - **Rejected** → FAILED.
   - **Never reached** (connect error / 503) → rethrow. JMS redelivers with backoff; after 5 attempts the message goes to the DLQ → UNKNOWN + stuck.
   - **Reached but no clear answer** (response timeout) → **UNKNOWN**, never retried. The reconciliation poller asks the biller's status API until the outcome is definite.
4. **Result** → JMS `biller.result` → ledger:
   - SUCCESS: Dr BILLER_SUSPENSE / Cr BILLER_PAYABLE(biller), plus commission (Dr COMMISSION_EXPENSE / Cr AGENT_COMMISSION_PAYABLE).
   - FAILED: the suspense amount goes back to float → REVERSED.

### End of day (Spring Batch, IST)
- **01:00 recon:** each biller's CSV vs the ledger's completed payments → MATCHED, AMOUNT_MISMATCH, MISSING_OURS, MISSING_THEIRS, or CARRIED_OVER (cross-midnight).
- **03:00 settlement:** pays each biller exactly its MATCHED total: Dr BILLER_PAYABLE / Cr BANK_SETTLEMENT, idempotent per biller and day.
- **1st of the month 04:00 payout:** moves each agent's accrued commission into their float.

## Correctness guarantees (and where they are tested)

| Guarantee | Mechanism | Test |
|---|---|---|
| Every journal sums to zero | Checked in `PostingService`, plus a deferred DB constraint trigger | `ZeroSumInvariantIT` (1,000 concurrent transactions) |
| Float/wallet never negative | Optimistic locking (`@Version`), retries with jitter, DB `CHECK` | `ConcurrentFloatOverdraftIT` |
| A double tap never double-charges | Redis Idempotency-Key, request fingerprint, 409 while in flight | `IdempotencyIT`, web `useIdempotentSubmit.test.ts` |
| Ambiguous biller outcomes are never retried blindly | UNKNOWN + status poller | `UnknownStatusReconciliationIT`, `BillPaymentProcessorTest` |
| Messages survive crashes | Transactional outbox; idempotent consumers keyed on event id | `BillPayEndToEndIT`, `NotificationFlowIT` |
| Billers are paid only what both sides agree on | Recon → settle MATCHED only; external_ref unique | `BillerReconJobIT`, `SettlementJobIT` |
