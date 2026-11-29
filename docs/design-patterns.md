# Design patterns

Each pattern is used where it removes a real `if/else` tangle or isolates something that changes independently. Paths are relative to the repo root.

## Strategy
Pick an algorithm at run time behind one interface.

| Where | Interface → implementations | Chosen by |
|---|---|---|
| KYC transaction limits | [`LimitPolicy`](../ledger-service/src/main/java/com/paisamitra/ledger/limits/LimitPolicy.java) → `MinKycLimitPolicy`, `FullKycLimitPolicy` | the customer's KYC tier (`LimitPolicies`) |
| Agent commission | [`CommissionRule`](../ledger-service/src/main/java/com/paisamitra/ledger/billpay/CommissionRule.java) → `Electricity` (0.5%, Rs 2–25), `Dth`, `Recharge` (2%, max Rs 20) | the biller type; integer paise, always rounded down |
| Account-number validation | [`BillerValidationStrategy`](../biller-service/src/main/java/com/paisamitra/biller/strategy/BillerValidationStrategy.java) → `Electricity`, `Dth`, `Recharge` | the biller type |
| Login lockout | `LoginLockoutPolicy` → `PasswordLockoutPolicy`, `MpinLockoutPolicy` (stricter) | password login vs MPIN login |

Tests: `LedgerRulesTest`, `CommissionRulesTest`, `LockoutPoliciesTest`.

## Adapter
Wrap each biller's different HTTP API in one interface, so the payment flow never knows a biller's wire format.
[`BillerAdapter`](../biller-service/src/main/java/com/paisamitra/biller/adapter/BillerAdapter.java) → `ElectricityAdapter`, `DthAdapter`, `RechargeAdapter` (in [`Adapters.java`](../biller-service/src/main/java/com/paisamitra/biller/adapter/Adapters.java)). Each one maps PaisaMitra's `PaymentRequest` to the biller's JSON and the biller's answer to a sealed `PayResult` (`Paid | Rejected | Unknown`).

Also **ports and adapters** for external dependencies: `BiometricAuthPort` → `MockAadhaarAdapter`, OTP senders, `IdentityClient` → `HttpIdentityClient`. Tests swap in fakes without mocking HTTP.

Test: `BillerAdaptersTest`.

## Factory
[`BillerAdapterFactory`](../biller-service/src/main/java/com/paisamitra/biller/adapter/BillerAdapterFactory.java) resolves the adapter for a `BillerType` from an `EnumMap` built from every adapter bean. Adding a biller type means adding one adapter class; no `switch` changes anywhere.

## Template Method
[`HttpBillerAdapter`](../biller-service/src/main/java/com/paisamitra/biller/adapter/HttpBillerAdapter.java) fixes the skeleton every biller call follows: circuit breaker → HTTP call → classify the failure. A connect error means "never reached, retry". A response timeout means "unknown, don't retry". Subclasses fill in only `pathSegment()`, `toBillerRequest()` and `fromBillerResponse()`. The rule that decides "retry vs UNKNOWN" therefore exists exactly once.

## Circuit Breaker
Resilience4j around every biller call ([`ResilienceConfig`](../biller-service/src/main/java/com/paisamitra/biller/config/ResilienceConfig.java)). When a biller keeps failing, calls fail fast as "never reached", so JMS backs off instead of piling threads onto a dead API.

## State machine (State pattern, table-driven)
[`TxnStateMachine`](../ledger-service/src/main/java/com/paisamitra/ledger/txn/TxnStateMachine.java) is the only place a transaction's state changes. It holds a whitelist of transitions per transaction type, records history, and fires the outbox events and metrics. See [state-machine.md](state-machine.md).

## Transactional Outbox
The ledger writes "publish this" rows in the same database transaction as the money movement ([`OutboxRelay`](../ledger-service/src/main/java/com/paisamitra/ledger/outbox/OutboxRelay.java) sends them to JMS or SNS). A crash can delay a message but can never lose it or send one for a rolled-back payment. Consumers are idempotent (keyed on the event or transaction id).

## Repository
Spring Data JPA repositories for aggregates (accounts, transactions, payments). `JdbcTemplate` is used where a query is reporting-shaped (recon, commission summaries).

## Aspect (cross-cutting)
[`@Idempotent`](../ledger-service/src/main/java/com/paisamitra/ledger/idempotency/Idempotent.java) + `IdempotencyAspect`: one annotation gives any money endpoint Redis-backed idempotency with fingerprinting and in-flight detection.
