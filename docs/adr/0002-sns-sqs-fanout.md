# ADR 0002: SNS → SQS fan-out for notifications

**Status:** accepted (Phase 5)

## Context
One finished transaction must produce several independent effects: a customer SMS (in their language), an agent push, an audit record, and sometimes a low-float ops alert. These should fail and retry independently, and adding a new consumer shouldn't touch the ledger.

## Decision
- The ledger's outbox publishes `TxnCompleted` to the SNS topic `paisamitra-txn-events` and `LowFloat` to `paisamitra-ops-alerts`.
- Each consumer has its own SQS queue (`notify-sms`, `notify-push`, `audit-log`, `low-float-alerts`) with **raw message delivery** and a **dead-letter queue** after 5 receives.
- Consumers are idempotent: they're keyed on the event id, so an at-least-once redelivery sends one SMS, not two.
- Events carry ids, not personal data. notification-service fetches the phone number and preferred language from identity through an internal endpoint.

## Consequences
- Locally this runs on LocalStack 4.14.0 (pinned: the last image that runs without an auth token). In AWS, the same code targets real SNS/SQS.
- DLQ depths are exported as metrics (`paisamitra_sqs_dlq_depth`) because nothing drains them automatically.
- Tests: `SnsSqsFanOutIT`, `NotificationFlowIT`.
