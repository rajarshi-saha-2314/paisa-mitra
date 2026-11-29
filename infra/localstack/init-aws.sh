#!/bin/bash
# LocalStack "ready" hook: creates the SNS -> SQS fan-out topology once LocalStack is up.
# Topology (CLAUDE.md §4.4):
#   paisamitra-txn-events  -> notify-sms, notify-push, audit-log
#   paisamitra-ops-alerts  -> low-float-alerts
# Message format details (e.g. RawMessageDelivery) are finalised in Phase 5.
set -euo pipefail

REGION="${AWS_DEFAULT_REGION:-ap-south-1}"
ACCOUNT_ID="000000000000"   # LocalStack's fixed default account

create_queue() {
  awslocal sqs create-queue --region "$REGION" --queue-name "$1" >/dev/null
  echo "arn:aws:sqs:${REGION}:${ACCOUNT_ID}:$1"
}

subscribe() {  # $1 = topic ARN, $2 = queue ARN
  awslocal sns subscribe --region "$REGION" --topic-arn "$1" --protocol sqs \
    --notification-endpoint "$2" >/dev/null
}

TXN_TOPIC=$(awslocal sns create-topic --region "$REGION" --name paisamitra-txn-events --query TopicArn --output text)
OPS_TOPIC=$(awslocal sns create-topic --region "$REGION" --name paisamitra-ops-alerts --query TopicArn --output text)

for q in notify-sms notify-push audit-log; do
  subscribe "$TXN_TOPIC" "$(create_queue "$q")"
done
subscribe "$OPS_TOPIC" "$(create_queue low-float-alerts)"

echo "PaisaMitra SNS/SQS topology ready"
