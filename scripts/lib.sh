#!/usr/bin/env bash
# Shared helpers for seed.sh / demo.sh. Needs: bash, curl, python3 (or python), docker (for dev-profile OTPs).
set -euo pipefail

API="${PAISAMITRA_API:-http://localhost:8080}"
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
PY="$(command -v python3 || command -v python || true)"
[ -n "$PY" ] || { echo "python3 is required (used for JSON parsing)"; exit 1; }

# Admin credentials: .env if present, else the dev-profile defaults from infra/docker-compose.yml.
env_value() { [ -f "$ROOT/.env" ] && grep -E "^$1=" "$ROOT/.env" | tail -1 | cut -d= -f2- || true; }
ADMIN_LOGIN="${ADMIN_LOGIN:-$(env_value ADMIN_BOOTSTRAP_LOGIN)}"; ADMIN_LOGIN="${ADMIN_LOGIN:-admin}"
ADMIN_PASSWORD="${ADMIN_PASSWORD:-$(env_value ADMIN_BOOTSTRAP_PASSWORD)}"; ADMIN_PASSWORD="${ADMIN_PASSWORD:-admin-dev-password}"

bold() { printf '\033[1m%s\033[0m\n' "$*"; }
step() { printf '\n\033[1;36m▶ %s\033[0m\n' "$*"; }
ok()   { printf '  \033[32m✓\033[0m %s\n' "$*"; }
info() { printf '    %s\n' "$*"; }
fail() { printf '  \033[31m✗ %s\033[0m\n' "$*"; exit 1; }

# json '<python expression on d>' : reads JSON from stdin
json() { "$PY" -c "import sys,json; d=json.load(sys.stdin); print($1)"; }
uuid() { "$PY" -c 'import uuid; print(uuid.uuid4())'; }
rupees() { "$PY" -c "p=int('$1'); print(f'Rs {p//100:,}.{p%100:02d}')"; }

# The last HTTP status, kept in a file so it survives command substitution: body="$(api ...)"; s="$(last_status)".
_PM_STATUS_FILE="$(mktemp)"
trap 'rm -f "$_PM_STATUS_FILE"' EXIT
last_status() { cat "$_PM_STATUS_FILE"; }

# api METHOD PATH [TOKEN] [BODY] [IDEMPOTENCY_KEY] -> prints the body; status via last_status
api() {
  local method="$1" path="$2" token="${3:-}" body="${4:-}" key="${5:-}" out
  local args=(-s -w '\n%{http_code}' -X "$method" "$API$path" -H 'ngrok-skip-browser-warning: true')
  [ -n "$token" ] && args+=(-H "Authorization: Bearer $token")
  [ -n "$body" ] && args+=(-H 'Content-Type: application/json' -d "$body")
  [ -n "$key" ] && args+=(-H "Idempotency-Key: $key")
  out="$(curl "${args[@]}")"
  printf '%s' "${out##*$'\n'}" > "$_PM_STATUS_FILE"
  printf '%s' "${out%$'\n'*}"
}

login() {   # login LOGIN_ID PASSWORD -> access token
  api POST /api/v1/auth/login "" "{\"loginId\":\"$1\",\"password\":\"$2\"}" | json "d.get('accessToken','')"
}

customer_login() {   # customer_login PHONE MPIN -> access token (empty if it fails)
  api POST /api/v1/auth/customer/login "" "{\"phone\":\"$1\",\"mpin\":\"$2\"}" | json "d.get('accessToken','')" 2>/dev/null || true
}

# Latest OTP texted to PHONE. Dev profile only: identity-service logs SMS instead of sending them.
dev_otp() {
  docker logs pm-identity 2>&1 | grep "SMS to $1:" | tail -1 | grep -o -E 'OTP [0-9]{6}' | grep -o -E '[0-9]{6}' || true
}

# Polls a transaction until it reaches a final state (or times out); prints the final state.
await_final() {   # await_final TOKEN REFERENCE [TIMEOUT_S]
  local token="$1" ref="$2" deadline=$(( $(date +%s) + ${3:-60} )) state=""
  while [ "$(date +%s)" -lt "$deadline" ]; do
    state="$(api GET "/api/v1/ledger/transactions/$ref" "$token" | json "d['transaction']['state']")"
    case "$state" in COMPLETED|FAILED|REVERSED) echo "$state"; return 0;; esac
    sleep 2
  done
  echo "$state"
}

require_stack() {   # a freshly started gateway can take a few seconds to answer its first request
  for _ in $(seq 1 10); do
    curl -s -f -o /dev/null -m 10 "$API/.well-known/jwks.json" -H 'ngrok-skip-browser-warning: true' && return 0
    sleep 3
  done
  fail "No gateway at $API. Start the stack first: make up-all"
}
