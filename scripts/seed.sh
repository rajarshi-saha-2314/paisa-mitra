#!/usr/bin/env bash
# Seeds a running PaisaMitra stack with demo data. Safe to run repeatedly: existing users are reused and float is
# only topped up when low. MPIN setup reads the OTP from identity-service's dev-profile log (local stack only).
#
#   make seed            (or: ./scripts/seed.sh)
#   PAISAMITRA_API=https://<ngrok-domain> ./scripts/seed.sh   (seed through the tunnel; MPINs still need local docker)
source "$(dirname "$0")/lib.sh"

AGENT_PASSWORD="${DEMO_AGENT_PASSWORD:-agent-demo-123}"
CUSTOMER_MPIN="${DEMO_CUSTOMER_MPIN:-4829}"
FLOAT_TARGET=2500000   # Rs 25,000

require_stack
step "Admin login ($ADMIN_LOGIN)"
ADMIN="$(login "$ADMIN_LOGIN" "$ADMIN_PASSWORD")"
[ -n "$ADMIN" ] || fail "Admin login failed. Set ADMIN_LOGIN / ADMIN_PASSWORD (or ADMIN_BOOTSTRAP_* in .env)."
ok "logged in"

# phone|name|shop|pincode|district|state
AGENTS=(
  "+919000000001|Ramesh Kumar|Ramesh Kirana Store|221001|Varanasi|Uttar Pradesh"
  "+919000000002|Sunita Devi|Sunita Mobile & Recharge|302001|Jaipur|Rajasthan"
)

step "Agents"
for a in "${AGENTS[@]}"; do
  IFS='|' read -r phone name shop pin district state <<<"$a"
  api POST /api/v1/agents "$ADMIN" "{\"fullName\":\"$name\",\"phone\":\"$phone\",\"password\":\"$AGENT_PASSWORD\",\"shopName\":\"$shop\",\"pincode\":\"$pin\",\"district\":\"$district\",\"state\":\"$state\"}" >/dev/null
  case "$(last_status)" in 201) ok "$name ($phone) created";; 409) ok "$name ($phone) already exists";; *) fail "creating $name: HTTP $(last_status)";; esac
  token="$(login "$phone" "$AGENT_PASSWORD")"
  [ -n "$token" ] || fail "$name can't log in with the demo password (was it created with another one?)"
  id="$(api GET /api/v1/me "$token" | json "d['id']")"
  float="$(api GET /api/v1/ledger/agents/me/float "$token" | json "d['balancePaise']")"
  if [ "$float" -lt "$FLOAT_TARGET" ]; then
    api POST /api/v1/ledger/float-topups "$ADMIN" "{\"agentId\":\"$id\",\"amountPaise\":$(( FLOAT_TARGET - float ))}" "$(uuid)" >/dev/null
    [ "$(last_status)" = 201 ] || fail "float top-up for $name: HTTP $(last_status)"
    info "float topped up to $(rupees $FLOAT_TARGET)"
  else
    info "float $(rupees "$float")"
  fi
done
AGENT1="$(login "+919000000001" "$AGENT_PASSWORD")"

# phone|name|language|full-kyc aadhaar (empty = MIN_KYC)
CUSTOMERS=(
  "+919100000001|Asha Rao|EN|"
  "+919100000002|Mohan Lal|HI|234567890123"
  "+919100000003|Fatima Sheikh|HI|"
)

step "Customers (onboarded by Ramesh, MPIN $CUSTOMER_MPIN)"
for c in "${CUSTOMERS[@]}"; do
  IFS='|' read -r phone name lang aadhaar <<<"$c"
  created="$(api POST /api/v1/customers "$AGENT1" "{\"fullName\":\"$name\",\"phone\":\"$phone\",\"preferredLanguage\":\"$lang\"}")"
  case "$(last_status)" in
    201) ok "$name ($phone) onboarded"; new=1; cid="$(echo "$created" | json "d['id']")";;
    409) ok "$name ($phone) already exists"; new=0; cid="$(api GET "/api/v1/customers?phone=%2B${phone#+}" "$AGENT1" | json "d['id']")";;
    *) fail "onboarding $name: HTTP $(last_status)";;
  esac
  if [ -z "$(customer_login "$phone" "$CUSTOMER_MPIN")" ]; then
    # New customers were just texted a setup OTP by onboarding; existing ones without an MPIN get a fresh one.
    [ "$new" = 1 ] || api POST /api/v1/auth/customer/mpin/otp "" "{\"phone\":\"$phone\"}" >/dev/null
    sleep 2
    otp="$(dev_otp "$phone")"
    [ -n "$otp" ] || fail "no MPIN OTP for $phone in the pm-identity log (dev profile + local docker needed)"
    api POST /api/v1/auth/customer/mpin "" "{\"phone\":\"$phone\",\"otp\":\"$otp\",\"newMpin\":\"$CUSTOMER_MPIN\"}" >/dev/null
    [ "$(last_status)" = 204 ] || fail "setting MPIN for $name: HTTP $(last_status)"
    info "MPIN set via OTP"
  fi
  if [ -n "$aadhaar" ]; then
    api POST "/api/v1/customers/$cid/kyc/biometric" "$AGENT1" "{\"aadhaarNumber\":\"$aadhaar\",\"biometricSample\":\"ZmluZ2VycHJpbnQ=\"}" >/dev/null
    case "$(last_status)" in 200) info "upgraded to FULL_KYC (mock biometric)";; 409) info "FULL_KYC";; *) info "KYC upgrade: HTTP $(last_status)";; esac
  fi
  ctoken="$(customer_login "$phone" "$CUSTOMER_MPIN")"
  wallet="$(api GET /api/v1/ledger/customers/me/wallet "$ctoken" | json "d['balancePaise']")"
  if [ "$wallet" -eq 0 ]; then
    api POST /api/v1/ledger/cash-ins "$AGENT1" "{\"customerId\":\"$cid\",\"amountPaise\":500000}" "$(uuid)" >/dev/null
    [ "$(last_status)" = 201 ] && info "cash-in $(rupees 500000)"
  else
    info "wallet $(rupees "$wallet")"
  fi
done

step "Done"
bold "  Web dashboard (agent):  +919000000001 / $AGENT_PASSWORD   (ops: $ADMIN_LOGIN)"
bold "  Mobile app (customer):  +919100000001 / MPIN $CUSTOMER_MPIN   (Mohan Lal +919100000002 is FULL_KYC: cash-out works)"
