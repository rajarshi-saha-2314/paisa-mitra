# Transaction state machine

All state changes go through [`TxnStateMachine`](../ledger-service/src/main/java/com/paisamitra/ledger/txn/TxnStateMachine.java). Any transition not listed below is rejected with `409 TXN_INVALID_STATE`. Every transition is written to `txn_state_history`, which you can see in the transaction detail API, the web History page and the mobile receipt.

## Bill payment

```mermaid
stateDiagram-v2
    [*] --> INITIATED
    INITIATED --> FUNDS_BLOCKED: float -> suspense, outbox row
    FUNDS_BLOCKED --> SENT_TO_BILLER: relay published to JMS
    FUNDS_BLOCKED --> COMPLETED: result overtook the relay update
    FUNDS_BLOCKED --> FAILED
    FUNDS_BLOCKED --> UNKNOWN
    SENT_TO_BILLER --> COMPLETED: biller paid
    SENT_TO_BILLER --> FAILED: biller rejected
    SENT_TO_BILLER --> UNKNOWN: timeout / DLQ
    UNKNOWN --> COMPLETED: poller: SUCCESS
    UNKNOWN --> FAILED: poller: FAILED / NOT_FOUND
    FAILED --> REVERSED: suspense -> float
    COMPLETED --> [*]
    REVERSED --> [*]
```

| State | Where the money is |
|---|---|
| FUNDS_BLOCKED, SENT_TO_BILLER, **UNKNOWN** | `BILLER_SUSPENSE`. Never refunded or re-sent while the outcome is unknown |
| COMPLETED | `BILLER_PAYABLE(biller)` until settlement; commission accrued to the agent |
| REVERSED | Back in the agent's float (the customer gets a "failed, refunded" SMS) |

## Cash-out (OTP consent)

```mermaid
stateDiagram-v2
    [*] --> INITIATED
    INITIATED --> AWAITING_OTP: OTP sent to customer
    INITIATED --> FAILED
    AWAITING_OTP --> COMPLETED: OTP verified (wallet -> float)
    AWAITING_OTP --> FAILED: expired / attempts exceeded
```

## Single-step types
`FLOAT_TOPUP`, `CASH_IN`, `SETTLEMENT` and `COMMISSION_PAYOUT` go `INITIATED → COMPLETED` in one database transaction, together with their journal.

## Side effects of a transition
- **COMPLETED / REVERSED** → an outbox `TxnCompleted` event → SNS → SMS + push + audit.
- **An AGENT_FLOAT leg crossing Rs 2,000 downward** → a `LowFloat` ops alert. It fires once per crossing, not on every transaction below the line.
- **The end state** (no further transition allowed) → the `paisamitra_transactions_finished_total{type,state}` metric, counted once after commit. A rejected bill pay counts as REVERSED, not also as FAILED.
