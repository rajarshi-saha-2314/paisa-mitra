# PaisaMitra

**Reliable, safe digital banking for rural India's banking agents.**

In villages, kirana and recharge shop owners act as banking agents ("human ATMs"): customers deposit and withdraw cash and pay bills through them. PaisaMitra is a Spring Boot microservices platform that keeps those transactions correct on patchy internet, flaky biller APIs and shared agent float.

| Real-world problem | How PaisaMitra handles it |
|---|---|
| Patchy internet → the agent taps "Pay" twice | Client-generated **Idempotency-Key**, Redis-backed: charged exactly once |
| Concurrent transactions overdraw an agent's float | **Optimistic locking** (`@Version`), retried with jitter, plus a database `CHECK` |
| Money lost mid-flow | **Double-entry ledger** in signed integer paise; every journal sums to zero |
| Slow, flaky biller APIs | **JMS** (Artemis) with retries, redelivery backoff and a **DLQ**; Resilience4j circuit breaker |
| Biller times out after taking the money | **UNKNOWN** state + **reconciliation poller**: never a blind retry or refund |
| Agent withdraws without the customer's consent | **OTP consent** for cash-out (HMAC-bound to customer, reference and amount) |
| Customer needs proof of payment | **SNS → SQS fan-out**: SMS receipts in Hindi/English, push, audit, ops alerts |
| End-of-day settlement and agent commissions | **Spring Batch**: biller reconciliation, settlement of matched totals, monthly payout |

**Live:** web dashboard at [paisa-mitra.vercel.app](https://paisa-mitra.vercel.app) · Android APK in [Releases](https://github.com/rajarshi-saha-2314/paisa-mitra/releases/tag/mobile-v1.0.0).
Both talk to a backend that runs on the author's machine through a fixed ngrok address, so they work while that backend is up.

<!--
Screenshots (add the files listed in docs/images/SHOTLIST.md, then replace this comment with):
| Agent: bill pay following UNKNOWN → COMPLETED | Ops: reconciliation exceptions | Grafana |
|---|---|---|
| ![](docs/images/web-bill-pay-unknown.png) | ![](docs/images/web-recon.png) | ![](docs/images/grafana.png) |
| Customer app: home | Customer app: offline receipt | Chaos panel |
| ![](docs/images/mobile-home.png) | ![](docs/images/mobile-offline.png) | ![](docs/images/web-chaos.png) |
-->

## Architecture

```mermaid
flowchart LR
    WEB["Web dashboard<br/>React · Vercel"] --> NG(["ngrok<br/>static domain"])
    APP["Customer app<br/>React Native"] --> NG
    NG --> GW["api-gateway<br/>JWT · rate limit"]
    GW --> ID["identity"] & LED["ledger"] & BIL["biller"] & SET["settlement<br/>(Spring Batch)"] & NOT["notification"]
    LED -- "outbox → JMS" --> MQ{{"Artemis"}} --> BIL --> MB["mock billers<br/>(chaos)"]
    LED -- "outbox → SNS" --> SQS{{"SNS → SQS"}} --> NOT
    SET -- "internal API" --> LED
```

Each service owns its own PostgreSQL database; Redis holds idempotency keys, OTPs, refresh tokens and rate limits. More detail in [docs/architecture.md](docs/architecture.md): the full diagram, every flow, and where each guarantee is tested.

| Module | Responsibility |
|---|---|
| `api-gateway` | The only public entry. Spring Cloud Gateway (WebFlux): JWT verification, spoofed-header stripping, `/internal/**` denied, Redis rate limits, CORS |
| `identity-service` | Agents, customers, KYC (mock Aadhaar biometric; only the last 4 digits are stored), RS256 JWT + JWKS, refresh-token rotation with reuse detection, OTP, MPIN |
| `ledger-service` | Double-entry ledger, float and wallets, KYC limits, idempotency, transaction state machine, transactional outbox |
| `biller-service` | Biller adapters, circuit breaker, JMS consumer with retry and DLQ, reconciliation poller |
| `settlement-service` | Spring Batch jobs: reconciliation, settlement, commission payout; ops API for exceptions |
| `notification-service` | SQS consumers: SMS (EN/HI templates), push, audit, low-float alerts |
| `mock-billers` | Electricity, DTH and recharge APIs with runtime-adjustable chaos and a daily settlement CSV |
| `web-dashboard` | React + Mantine: agent counter (cash-in/out, bill pay, commissions) and ops console |
| `mobile-app` | Expo React Native customer app: balance, history, receipts, offline cache and outbox |

## Run it

**Prerequisites:** JDK 21, Docker Desktop, Node 22+, GNU Make (Windows: `choco install make`, then run `make` from Git Bash), Python 3 (used by the seed and demo scripts). No Maven install is needed; the repo ships the Maven Wrapper.

```bash
make up-all        # build + start everything (11 containers); gateway on http://localhost:8080
make seed          # demo agents, customers with MPINs, float and some history
make demo          # scripted end-to-end run (below)
make web           # web dashboard on http://localhost:5173
make observe       # Prometheus :9090 + Grafana :3000 ("PaisaMitra overview" dashboard)
make verify        # all unit + Testcontainers integration tests
make down          # stop (make clean also wipes data)
```

Demo logins (after `make seed`):
- **Agent:** `+919000000001` / `agent-demo-123`
- **Ops:** `admin` / your `ADMIN_BOOTSTRAP_PASSWORD` (`admin-dev-password` in the dev profile)
- **Customer:** `+919100000001` / MPIN `4829`

In the dev profile, SMS texts (including OTPs) appear in `docker logs pm-identity`.

`make demo` shows the hard cases end to end, against the real services:
1. A cash-in double-submitted with the same key is charged once.
2. A bill payment completes.
3. A rejected bill is refunded.
4. A biller timeout goes UNKNOWN, and the poller resolves it.
5. A biller file with injected mismatches produces recon exceptions, and settlement pays matched amounts only.

To deploy the web app and tunnel, see [docs/deployment.md](docs/deployment.md). For the APK build, see [docs/mobile.md](docs/mobile.md).

## Resume-claim traceability

| # | Claim | Where | Proof |
|---|---|---|---|
| R1 | Spring Boot **microservices** | 7 services, 1 DB each ([architecture](docs/architecture.md)) | `make up-all` starts them all; CI builds every module |
| R2 | **Double-entry ledger**, JPA/Hibernate, PostgreSQL | [`PostingService`](ledger-service/src/main/java/com/paisamitra/ledger/journal/PostingService.java), [ledger design](docs/ledger-design.md) | [`ZeroSumInvariantIT`](ledger-service/src/test/java/com/paisamitra/ledger/it/ZeroSumInvariantIT.java) ✅ |
| R3 | **Optimistic locking** prevents float overdrafts | `Account @Version`, [ADR 0003](docs/adr/0003-optimistic-locking.md) | [`ConcurrentFloatOverdraftIT`](ledger-service/src/test/java/com/paisamitra/ledger/it/ConcurrentFloatOverdraftIT.java) ✅ |
| R4 | **Redis idempotency keys** prevent double charges | `@Idempotent` aspect, [ADR 0005](docs/adr/0005-idempotency-keys.md) | [`IdempotencyIT`](ledger-service/src/test/java/com/paisamitra/ledger/it/IdempotencyIT.java) ✅ |
| R5 | **OTP consent** for cash-out | identity OTP (HMAC + Lua) + ledger cash-out | [`CashOutOtpIT`](ledger-service/src/test/java/com/paisamitra/ledger/it/CashOutOtpIT.java), `OtpFlowIT` ✅ |
| R6 | **Concurrent JUnit/Testcontainers** tests, **Mockito** unit tests | every module; Postgres, Redis, Artemis, LocalStack containers | CI (`mvn verify`, JaCoCo report); Mockito: [`BillPaymentProcessorTest`](biller-service/src/test/java/com/paisamitra/biller/payment/BillPaymentProcessorTest.java), `PostingServiceTest`, `AuthServiceTest`, `OtpServiceTest` ✅ |
| R7 | **JMS** retries + **DLQ** for flaky billers | biller-service, [ADR 0001](docs/adr/0001-jms-for-billers.md) | [`BillerRetryAndDlqIT`](biller-service/src/test/java/com/paisamitra/biller/it/BillerRetryAndDlqIT.java) ✅ |
| R8 | **Reconciliation poller** for UNKNOWN payments | `StatusPoller`, [ADR 0004](docs/adr/0004-unknown-and-reconciliation-poller.md) | [`UnknownStatusReconciliationIT`](biller-service/src/test/java/com/paisamitra/biller/it/UnknownStatusReconciliationIT.java) ✅ |
| R9 | **SNS → SQS** fan-out | ledger outbox → LocalStack, [ADR 0002](docs/adr/0002-sns-sqs-fanout.md) | [`SnsSqsFanOutIT`](notification-service/src/test/java/com/paisamitra/notification/it/SnsSqsFanOutIT.java), `NotificationFlowIT` ✅ |
| R10 | **Spring Batch** recon, settlement, commission payout | settlement-service, [ADR 0007](docs/adr/0007-recon-against-ledger-api.md) | [`BillerReconJobIT`](settlement-service/src/test/java/com/paisamitra/settlement/it/BillerReconJobIT.java), [`SettlementJobIT`](settlement-service/src/test/java/com/paisamitra/settlement/it/SettlementJobIT.java), `CommissionPayoutJobIT` ✅ |
| R11 | **Strategy / Adapter** design patterns | [docs/design-patterns.md](docs/design-patterns.md) (also Factory, Template Method, Outbox, Circuit Breaker) | `BillerAdaptersTest`, `CommissionRulesTest`, `LedgerRulesTest` ✅ |
| R12 | **React** web app | `web-dashboard/` (Vite, TypeScript, Mantine) | deployed on [Vercel](https://paisa-mitra.vercel.app); 14 Vitest tests in CI ✅ |
| R13 | **React Native** mobile app | `mobile-app/` (Expo SDK 58) | [APK release](https://github.com/rajarshi-saha-2314/paisa-mitra/releases/tag/mobile-v1.0.0) via EAS; 18 Jest tests in CI ✅ |
| R14 | **Docker** | [`infra/docker-compose.yml`](infra/docker-compose.yml), layered-JAR images | one-command start: `make up-all` ✅ |

## Engineering notes

- **Money:** `long` paise everywhere, signed journal entries, and normal balances, with float and wallets as liabilities ([ADR 0006](docs/adr/0006-signed-paise-double-entry.md)).
- **Errors:** RFC 9457 Problem Details with a stable `code` from every service ([api.md](docs/api.md)).
- **Security:**
  - RS256 JWT with a JWKS endpoint.
  - Refresh-token families: rotated on every use, with reuse detection.
  - Lockouts on failed logins.
  - Aadhaar never stored beyond its last 4 digits.
  - Customers set their own MPIN via OTP.
  - Only the gateway is public, and its actuator is on a private port ([ADR 0008](docs/adr/0008-gateway-only-public-surface.md)).
- **Observability:** Micrometer → Prometheus → a provisioned Grafana dashboard. It shows transaction rates, failures, UNKNOWN payments, dead letters, low-float agents, open recon exceptions, and gateway latency.
- **Decisions:** [docs/adr/](docs/adr) · patterns: [docs/design-patterns.md](docs/design-patterns.md) · states: [docs/state-machine.md](docs/state-machine.md).

**Tech stack:**
- **Backend:** Java 21 · Spring Boot 4.1 · Spring Cloud 2025.1 (Gateway) · Spring Batch 6 · Spring Cloud AWS 4.2 · Hibernate 7 · Resilience4j.
- **Data and messaging:** PostgreSQL 18 · Redis 8 · ActiveMQ Artemis 2.44 · LocalStack.
- **Frontend:** React 19 · Mantine 9 · Vite 8 · Expo SDK 58.
- **Testing:** JUnit 5 · Mockito · Testcontainers · Vitest · Jest.
- **Ops:** Prometheus · Grafana · Docker Compose · GitHub Actions.
