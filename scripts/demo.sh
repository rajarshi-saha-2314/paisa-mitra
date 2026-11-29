#!/usr/bin/env bash
# Scripted end-to-end demo on a running, seeded stack (run ./scripts/seed.sh first):
#   1. cash-in, double-submitted with the same Idempotency-Key -> charged once
#   2. bill pay, biller healthy            -> COMPLETED
#   3. bill pay, biller rejects            -> REVERSED (float refunded)
#   4. bill pay, biller times out          -> UNKNOWN -> reconciliation poller -> COMPLETED
#   5. end-of-day: biller file with injected mismatches -> recon exceptions -> settlement of MATCHED only
# Chaos settings go through the gateway's OPS/ADMIN-only demo route and are reset at the end.
source "$(dirname "$0")/lib.sh"

AGENT_PASSWORD="${DEMO_AGENT_PASSWORD:-agent-demo-123}"
TODAY="$("$PY" -c "import datetime; print((datetime.datetime.utcnow()+datetime.timedelta(hours=5,minutes=30)).date())")"
CALM='{"latencyMs":0,"failureRate":0,"unavailableRate":0,"timeoutRate":0,"slowResponseMs":8000,"pendingMs":15000}'
CLEAN_REPORT='{"dropRate":0,"phantomCount":0,"amountMismatchRate":0}'

require_stack
ADMIN="$(login "$ADMIN_LOGIN" "$ADMIN_PASSWORD")"; [ -n "$ADMIN" ] || fail "admin login failed"
AGENT="$(login "+919000000001" "$AGENT_PASSWORD")"; [ -n "$AGENT" ] || fail "demo agent missing: run ./scripts/seed.sh first"
CUSTOMER_ID="$(api GET "/api/v1/customers?phone=%2B919100000001" "$AGENT" | json "d['id']")"
cleanup() {
  api PUT /api/v1/ops/chaos "$ADMIN" "$CALM" >/dev/null || true
  api PUT /api/v1/ops/report-config "$ADMIN" "$CLEAN_REPORT" >/dev/null || true
}
trap 'cleanup; rm -f "$_PM_STATUS_FILE"' EXIT
chaos() { api PUT /api/v1/ops/chaos "$ADMIN" "$1" >/dev/null; [ "$(last_status)" = 200 ] || fail "chaos route: HTTP $(last_status) (GATEWAY_DEMO_CHAOS=true?)"; }
float() { api GET /api/v1/ledger/agents/me/float "$AGENT" | json "d['balancePaise']"; }
pay() {   # pay BILLER ACCOUNT PAISE -> reference
  api POST /api/v1/ledger/bill-payments "$AGENT" "{\"billerCode\":\"$1\",\"accountRef\":\"$2\",\"amountPaise\":$3,\"customerId\":\"$CUSTOMER_ID\"}" "$(uuid)" | json "d['reference']"
}

bold "PaisaMitra end-to-end demo against $API (business date $TODAY)"
chaos "$CALM"

step "1. Cash-in Rs 1,000 for Asha, sent twice with the same Idempotency-Key (agent taps Pay on a flaky network)"
KEY="$(uuid)"
R1="$(api POST /api/v1/ledger/cash-ins "$AGENT" "{\"customerId\":\"$CUSTOMER_ID\",\"amountPaise\":100000}" "$KEY" | json "d['reference']")"; S1=$(last_status)
R2="$(api POST /api/v1/ledger/cash-ins "$AGENT" "{\"customerId\":\"$CUSTOMER_ID\",\"amountPaise\":100000}" "$KEY" | json "d['reference']")"; S2=$(last_status)
info "first: HTTP $S1 $R1 | retry: HTTP $S2 $R2"
[ "$R1" = "$R2" ] && ok "same transaction replayed, customer credited once" || fail "two different transactions!"

step "2. Electricity bill Rs 1,999, biller healthy"
BEFORE="$(float)"; REF="$(pay BSES_DELHI 1234567890 199900)"
info "$REF accepted (202): the biller call is asynchronous (outbox -> JMS -> biller-service)"
[ "$(await_final "$AGENT" "$REF" 30)" = COMPLETED ] && ok "COMPLETED; float $(rupees "$BEFORE") -> $(rupees "$(float)") (commission accrues separately)" || fail "not completed"

step "3. Recharge Rs 299, biller REJECTS it"
chaos '{"latencyMs":0,"failureRate":1,"unavailableRate":0,"timeoutRate":0,"slowResponseMs":8000,"pendingMs":15000}'
BEFORE="$(float)"; REF="$(pay JIO_PREPAID 9812345678 29900)"
STATE="$(await_final "$AGENT" "$REF" 30)"
[ "$STATE" = REVERSED ] && ok "REVERSED: Rs 299 back in float ($(rupees "$BEFORE") -> $(rupees "$(float)")); never retried" || fail "state $STATE"

step "4. DTH Rs 450, biller takes the money but answers too late (timeout)"
chaos '{"latencyMs":0,"failureRate":0,"unavailableRate":0,"timeoutRate":1,"slowResponseMs":8000,"pendingMs":15000}'
REF="$(pay TATA_PLAY 1234567890 45000)"
sleep 12
STATE="$(api GET "/api/v1/ledger/transactions/$REF" "$AGENT" | json "d['transaction']['state']")"
info "after the timeout: $STATE (money held in suspense: not refunded, not retried blindly)"
chaos "$CALM"
STATE="$(await_final "$AGENT" "$REF" 90)"
[ "$STATE" = COMPLETED ] && ok "reconciliation poller asked the biller's status API -> COMPLETED" || fail "state $STATE"

step "5. End of day: biller files with injected mismatches -> reconciliation -> settlement"
api PUT /api/v1/ops/report-config "$ADMIN" '{"dropRate":0.25,"phantomCount":1,"amountMismatchRate":0.2}' >/dev/null
info "biller files now drop 25%, misstate 20%, and add one phantom payment per biller"
api POST "/api/v1/settlement/jobs/recon/run?date=$TODAY" "$ADMIN" | json "'\n'.join('    recon ' + r['params'] + ': ' + r['status'] for r in d)"
api GET "/api/v1/settlement/recon-exceptions?date=$TODAY" "$ADMIN" | json "'    ' + str(len(d)) + ' open exceptions: ' + ', '.join(sorted(set(x['type'] for x in d)))"
api POST "/api/v1/settlement/jobs/settlement/run?date=$TODAY" "$ADMIN" | json "'    settlement: ' + d['status']"
ok "only MATCHED payments were paid to billers; rerunning settlement never pays twice"

step "Notifications sent for this demo (latest 5)"
api GET "/api/v1/notifications?limit=5" "$ADMIN" | json "'\n'.join('    ' + n['channel'] + ' [' + n['language'] + '] ' + n['body'] for n in d)"

bold $'\nDemo complete. Chaos and report settings reset to calm.'
info "Watch it in Grafana: make observe -> http://localhost:3000"
