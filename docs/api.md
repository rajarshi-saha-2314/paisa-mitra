# PaisaMitra API

Conventions for every service:

- **Money** is always an integer number of **paise** (`amountPaise: 50000` = ₹500). Never decimals.
- **IDs** are UUIDs. **Timestamps** are ISO-8601 UTC (`2026-11-29T10:15:30Z`).
- **Errors** in every service use **Problem Details** ([RFC 7807](https://www.rfc-editor.org/rfc/rfc7807), updated by RFC 9457 with an identical format), content type `application/problem+json`, plus a stable machine-readable `code`:
  ```json
  { "type": "about:blank", "title": "Unauthorized", "status": 401,
    "detail": "Invalid login ID or password", "code": "INVALID_CREDENTIALS",
    "instance": "/api/v1/auth/login" }
  ```
  Validation failures add an `errors` list: `[{ "field": "phone", "message": "must be a valid Indian mobile number" }]`.
- **Success** bodies are returned as-is (no envelope).
- **Public** endpoints (`/api/**`, `/.well-known/**`) are reached through the api-gateway with `Authorization: Bearer <accessToken>`.
- **Internal** endpoints (`/internal/**`) are service-to-service only. They require the `X-Internal-Token` header, and the **api-gateway explicitly denies `/internal/**`** (Phase 3, with a test).
- **Browsers** (web dashboard): CORS allows only the origins in `CORS_ALLOWED_ORIGINS`, with request headers `Authorization`, `Content-Type`, `Idempotency-Key`, `ngrok-skip-browser-warning`. The ngrok header stops ngrok's free tier from answering API calls with its HTML warning page.
- Other services' endpoints: ledger in [ledger-design.md §9](ledger-design.md), billers in [billpay-design.md](billpay-design.md), deployment in [deployment.md](deployment.md).

### Customer preferences (mobile app, Phase 8)

| Method | Path | Who | Purpose |
|---|---|---|---|
| GET | `/api/v1/me/preferences` | CUSTOMER | `{preferredLanguage: "EN" \| "HI"}` |
| PUT | `/api/v1/me/preferences` | CUSTOMER | Full replacement `{preferredLanguage}` → `200` same body; `400` for other values. Replays are harmless (the mobile app's offline queue may resend with the same `Idempotency-Key`) |

notification-service reads the language through `/internal/v1/customers/{id}/contact`, so the customer's next SMS receipt switches language.

### Demo-only: chaos controls (api-gateway → mock-billers, Phase 7)

These exist only when `GATEWAY_DEMO_CHAOS=true` (on in the compose demo stack, off by default). mock-billers has no auth of its own, so the gateway checks the role at the edge.

| Method | Path | Who | Purpose |
|---|---|---|---|
| GET/PUT | `/api/v1/ops/chaos` | OPS, ADMIN | `{latencyMs, failureRate, unavailableRate, timeoutRate, slowResponseMs, pendingMs}` (rates 0..1) |
| GET/PUT | `/api/v1/ops/report-config` | OPS, ADMIN | `{dropRate, phantomCount, amountMismatchRate}` for the billers' daily settlement file |

---

## identity-service (port 8081)

### Auth: agents and staff (password)

| Method | Path | Who | Purpose |
|---|---|---|---|
| POST | `/api/v1/auth/login` | AGENT, OPS, ADMIN | Log in with a password, get tokens |
| POST | `/api/v1/auth/refresh` | anyone with a refresh token | Rotate the refresh token, get a new access token |
| POST | `/api/v1/auth/logout` | anyone with a refresh token | Revoke the refresh token's whole family |
| GET | `/.well-known/jwks.json` | anyone | Public keys for verifying access tokens (used by the gateway) |
| GET | `/api/v1/me` | any logged-in user | Current user's profile |

**POST `/api/v1/auth/login`**
```json
// request (loginId = phone for agents, username for staff)
{ "loginId": "+919876543210", "password": "s3cret-pass" }

// 200
{ "accessToken": "eyJ...", "tokenType": "Bearer", "expiresIn": 900,
  "refreshToken": "q2V...", "refreshExpiresIn": 604800,
  "user": { "id": "0b0c...", "role": "AGENT", "fullName": "Ramesh Kumar" } }
```
Errors: `401 INVALID_CREDENTIALS`, `423 ACCOUNT_LOCKED`, `403 ACCOUNT_SUSPENDED`.
A CUSTOMER account always gets `401 INVALID_CREDENTIALS` here; customers use the customer login.

### Auth: customers (mobile app, phone + MPIN)

The **customer sets their own MPIN** using an OTP sent to their phone. The agent never types, sees or handles it, which protects customers from agent fraud.

| Method | Path | Who | Purpose |
|---|---|---|---|
| POST | `/api/v1/auth/customer/mpin/otp` | anyone | Ask for an MPIN setup/reset OTP |
| POST | `/api/v1/auth/customer/mpin` | anyone with that OTP | Set or reset the MPIN |
| POST | `/api/v1/auth/customer/login` | CUSTOMER | Log in with phone + MPIN, get tokens |

**POST `/api/v1/auth/customer/mpin/otp`**: `{ "phone": "+919812345678" }` → **always** `202 { "message": "If this number is registered, an OTP has been sent." }`, whether or not the phone exists or is rate-limited, so the endpoint can't be used to discover customers.

**POST `/api/v1/auth/customer/mpin`**
```json
{ "phone": "+919812345678", "otp": "482913", "newMpin": "4829" }
```
→ `204`. Sets the MPIN, activates it, clears any lock or block, and revokes all of the customer's refresh tokens.
Errors: `400 WEAK_MPIN` (checked first, so a weak MPIN doesn't use up the OTP), plus the OTP errors listed under *OTP errors* below.

**MPIN rules:** 4–6 digits, BCrypt-hashed. Rejected as weak: all one digit (`0000`), straight runs (`1234`, `654321`), or the last digits of the customer's own phone number.

**POST `/api/v1/auth/customer/login`**: `{ "phone": "+919812345678", "mpin": "4829" }` → `200` with the same body as staff login.
Errors: `401 INVALID_CREDENTIALS` (also returned for unknown phones and for MPINs that were never set), `423 ACCOUNT_LOCKED`, `423 MPIN_BLOCKED` (reset via OTP), `403 ACCOUNT_SUSPENDED`.

### Failed-login lockout policy

| Who | Rule |
|---|---|
| AGENT, OPS, ADMIN (password) | 5 consecutive failures → locked **15 min**, and again at every further 5 |
| CUSTOMER (MPIN) | 5 consecutive failures → locked **30 min**; 10 consecutive failures → **MPIN BLOCKED** until reset via OTP |
| Everyone | The counter resets only on a successful login. While locked, even the correct password/MPIN gets `423`. The lock is checked before the hash comparison. |

Unknown login IDs still run a dummy BCrypt comparison, so response time matches a wrong password and timing can't reveal which accounts exist.

### Tokens

- **Access token:** JWT signed with **RS256** (`kid` in the header), valid 15 min. Claims: `iss=paisamitra-identity`, `sub=<userId>`, `role`, `jti`, `iat`, `exp`. Verified with the public key from `/.well-known/jwks.json`.
- **Refresh token:** a random opaque string valid 7 days. Only its SHA-256 hash is stored (Redis).
  - **Rotation:** every `/refresh` returns a new refresh token and marks the old one used.
  - **Reuse detection:** presenting an already-used refresh token means it was probably stolen, so the **whole token family** (every token descended from that login) is revoked and the user must log in again.
  - **Logout** revokes the family. **MPIN reset** revokes all of that customer's families.

**POST `/api/v1/auth/refresh`**: `{ "refreshToken": "q2V..." }` → `200` (same body as login). Errors: `401 INVALID_REFRESH_TOKEN` (unknown, expired, revoked, or reused; deliberately not told apart for the client).

**POST `/api/v1/auth/logout`**: `{ "refreshToken": "q2V..." }` → `204` (also for unknown tokens, so logout is idempotent).

### Agents

| Method | Path | Who | Purpose |
|---|---|---|---|
| POST | `/api/v1/agents` | ADMIN | Onboard an agent |
| GET | `/api/v1/agents/{id}` | ADMIN, OPS, that agent | Agent details |

**POST `/api/v1/agents`**
```json
// request (password: 8-72 characters)
{ "fullName": "Ramesh Kumar", "phone": "+919876543210", "password": "s3cret-pass",
  "shopName": "Ramesh Kirana Store", "pincode": "841301", "district": "Saran", "state": "Bihar" }

// 201  (Location: /api/v1/agents/{id})
{ "id": "0b0c...", "agentCode": "AG000001", "fullName": "Ramesh Kumar", "phone": "+919876543210",
  "shopName": "Ramesh Kirana Store", "pincode": "841301", "district": "Saran", "state": "Bihar",
  "status": "ACTIVE", "createdAt": "2026-11-29T10:15:30Z" }
```
Errors: `400 VALIDATION_FAILED`, `409 LOGIN_ID_TAKEN`.

### Customers

| Method | Path | Who | Purpose |
|---|---|---|---|
| POST | `/api/v1/customers` | AGENT | Onboard a customer at MIN_KYC (sends an MPIN setup OTP) |
| GET | `/api/v1/customers?phone=+91...` | AGENT, OPS, ADMIN | Counter lookup: **masked fields only**, rate-limited per caller |
| GET | `/api/v1/customers/{id}` | OPS, ADMIN, that customer, the onboarding agent (full); other agents (masked) | Customer details |
| POST | `/api/v1/customers/{id}/kyc/biometric` | AGENT | Upgrade to FULL_KYC via (mock) Aadhaar biometric |

**POST `/api/v1/customers`**
```json
// request: no MPIN; the customer sets it themselves
{ "fullName": "Sita Devi", "phone": "+919812345678" }

// 201
{ "id": "7f3e...", "fullName": "Sita Devi", "phone": "+919812345678", "kycTier": "MIN_KYC",
  "maskedAadhaar": null, "mpinStatus": "NOT_SET", "onboardedByAgentId": "0b0c...",
  "status": "ACTIVE", "createdAt": "2026-11-29T10:20:00Z" }
```
Errors: `400 VALIDATION_FAILED`, `409 LOGIN_ID_TAKEN`.

**GET `/api/v1/customers?phone=+919812345678`** (masked view)
```json
{ "id": "7f3e...", "maskedName": "S*** D***", "maskedPhone": "+91******5678",
  "kycTier": "FULL_KYC", "maskedAadhaar": "XXXX XXXX 1234", "status": "ACTIVE" }
```
Errors: `404 CUSTOMER_NOT_FOUND`, `429 LOOKUP_RATE_LIMITED` (more than 20 lookups per 10 min per caller).

**POST `/api/v1/customers/{id}/kyc/biometric`**
```json
// request: the full Aadhaar number goes only to the biometric check.
// It is NEVER stored (not even hashed) and never logged.
{ "aadhaarNumber": "123412341234", "biometricSample": "<base64 mock fingerprint>" }

// 200 (customer view)
{ "id": "7f3e...", "kycTier": "FULL_KYC", "maskedAadhaar": "XXXX XXXX 1234", ... }
```
Stored: only the **last 4 digits** and the biometric provider's **reference ID**.
Errors: `422 BIOMETRIC_MISMATCH`, `409 ALREADY_FULL_KYC`, `404 CUSTOMER_NOT_FOUND`.

### Internal (called by ledger-service)

All internal endpoints require `X-Internal-Token: <INTERNAL_API_TOKEN>`; a missing or wrong token → `401`.

| Method | Path | Purpose |
|---|---|---|
| POST | `/internal/v1/otp/send` | Generate and send a cash-out consent OTP |
| POST | `/internal/v1/otp/verify` | Verify (and consume) a consent OTP |
| GET | `/internal/v1/customers/{id}/kyc` | KYC tier + status, for limit checks (Phase 2) |

Why ledger, not the agent's app, sends the OTP: ledger owns the transaction, so the `referenceId` and `amountPaise` bound into the OTP are authoritative. The SMS states the amount and the agent, so the customer knows exactly what they're approving.

**POST `/internal/v1/otp/send`**
```json
// request
{ "customerId": "7f3e...", "purpose": "CASH_OUT", "referenceId": "TXN-20261129-000123",
  "amountPaise": 50000, "agentId": "0b0c..." }

// 202
{ "expiresAt": "2026-11-29T10:30:00Z", "resendAvailableAt": "2026-11-29T10:25:30Z" }
```
Errors: `404 CUSTOMER_NOT_FOUND`, `429 OTP_RESEND_TOO_SOON` (30 s gap), `429 OTP_RATE_LIMITED` (more than 3 sends per 15 min per customer per purpose; the 30 s gap is also per purpose, so an MPIN-setup OTP never blocks a cash-out OTP). Re-sending for the same `referenceId` replaces the previous OTP.

**POST `/internal/v1/otp/verify`**
```json
// request
{ "customerId": "7f3e...", "purpose": "CASH_OUT", "referenceId": "TXN-20261129-000123",
  "amountPaise": 50000, "otp": "482913" }

// 200: the OTP is consumed
{ "verified": true }
```

**GET `/internal/v1/customers/{id}/kyc`** → `200 { "customerId": "7f3e...", "kycTier": "MIN_KYC", "status": "ACTIVE" }`

### OTP errors (used by both OTP verify endpoints)

| Status | Code | Meaning |
|---|---|---|
| 422 | `OTP_INVALID` | Wrong code, **or a different amount/reference** than the OTP was issued for. Includes `attemptsRemaining`. |
| 422 | `OTP_ATTEMPTS_EXCEEDED` | The 3rd wrong attempt invalidated this OTP; ask for a new one |
| 409 | `OTP_ALREADY_USED` | This OTP was already used successfully |
| 410 | `OTP_EXPIRED` | The OTP was issued but its 5 minutes are up |
| 404 | `OTP_NOT_FOUND` | No OTP was issued for this customer/purpose/reference (or the record has aged out) |

OTPs: 6 digits, valid 5 min, stored only as an HMAC-SHA256 that covers purpose + customer + reference + amount. Verification, attempt counting and consumption run as **one atomic Redis script**, so two parallel verify calls can never both succeed. OTP codes appear in logs **only under the `dev` profile**.

### Bootstrap

The first ADMIN account is created on startup from `ADMIN_BOOTSTRAP_LOGIN` / `ADMIN_BOOTSTRAP_PASSWORD` (.env), only if no ADMIN exists yet. No credentials live in migrations or code.
