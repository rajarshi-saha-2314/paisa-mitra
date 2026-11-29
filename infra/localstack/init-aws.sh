#!/bin/bash
# LocalStack "ready" hook: creates the SNS -> SQS fan-out topology once LocalStack is up.
#
#   paisamitra-txn-events  -> notify-sms, notify-push, audit-log
#   paisamitra-ops-alerts  -> low-float-alerts
#
# Every queue has a dead-letter queue (<queue>-dlq): a message that fails 5 receives is parked there instead of
# being retried forever. Subscriptions use RawMessageDelivery, so consumers get the plain event JSON (not wrapped
# in an SNS envelope). Also used by notification-service's SnsSqsFanOutIT, so tests exercise this exact script.
set -euo pipefail

REGION="${AWS_DEFAULT_REGION:-ap-south-1}"
ACCOUNT_ID="000000000000"   # LocalStack's fixed default account

queue_arn() {
  echo "arn:aws:sqs:${REGION}:${ACCOUNT_ID}:$1"
}

create_queue_with_dlq() {  # $1 = queue name
  awslocal sqs create-queue --region "$REGION" --queue-name "$1-dlq" >/dev/null
  local redrive
  redrive="{\"deadLetterTargetArn\":\"$(queue_arn "$1-dlq")\",\"maxReceiveCount\":\"5\"}"
  awslocal sqs create-queue --region "$REGION" --queue-name "$1" \
    --attributes "{\"RedrivePolicy\":$(printf '%s' "$redrive" | sed 's/"/\\"/g; s/^/"/; s/$/"/')}" >/dev/null
}

subscribe() {  # $1 = topic ARN, $2 = queue name
  awslocal sns subscribe --region "$REGION" --topic-arn "$1" --protocol sqs \
    --notification-endpoint "$(queue_arn "$2")" \
    --attributes RawMessageDelivery=true >/dev/null
}

TXN_TOPIC=$(awslocal sns create-topic --region "$REGION" --name paisamitra-txn-events --query TopicArn --output text)
OPS_TOPIC=$(awslocal sns create-topic --region "$REGION" --name paisamitra-ops-alerts --query TopicArn --output text)

for q in notify-sms notify-push audit-log; do
  create_queue_with_dlq "$q"
  subscribe "$TXN_TOPIC" "$q"
done
create_queue_with_dlq low-float-alerts
subscribe "$OPS_TOPIC" low-float-alerts

echo "PaisaMitra SNS/SQS topology ready"
