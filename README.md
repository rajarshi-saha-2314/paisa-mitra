# PaisaMitra

**Reliable, safe digital banking for rural India's banking agents.**

In villages, kirana and recharge shop owners act as banking agents ("human ATMs"): customers deposit and withdraw cash and pay bills through them. PaisaMitra is a Spring Boot microservices platform that keeps those transactions correct on patchy internet, flaky biller APIs and shared agent float:

- **Double-entry ledger** (PostgreSQL + JPA): every journal balances; money is never lost mid-flow
- **Idempotency keys** (Redis): a double-tapped "Pay" never double-charges
- **Optimistic locking**: concurrent transactions can't overdraw an agent's float
- **OTP consent** for cash-out, against agent fraud
- **JMS** (Artemis) with retries and a DLQ for flaky billers, plus a **reconciliation poller** for UNKNOWN outcomes
- **SNS → SQS fan-out** for SMS, push and audit notifications
- **Spring Batch** for biller reconciliation, settlement and commission payouts
- **React** web dashboard (Vercel) and a **React Native** customer app (Android APK)

> 🚧 Work in progress: being built phase by phase. Architecture diagram, demo and APK link to follow.

## Tech stack

Java 21 · Spring Boot 4.1 · Spring Cloud 2025.1 · Spring Cloud AWS 4.2 · PostgreSQL 18 · Redis 8 · ActiveMQ Artemis 2.44 · LocalStack (SNS/SQS) · JUnit 5 · Mockito · Testcontainers · Docker Compose · GitHub Actions

## Modules

| Module | Port | Responsibility |
|---|---|---|
| `api-gateway` | 8080 | Routing, JWT validation, rate limiting, CORS |
| `identity-service` | 8081 | Agents, customers, KYC, login/JWT, OTP |
| `ledger-service` | 8082 | Double-entry ledger, float, wallets, idempotency, limits |
| `biller-service` | 8083 | Biller adapters, JMS dispatch, circuit breaker, reconciliation poller |
| `settlement-service` | 8084 | Spring Batch: reconciliation, settlement, commission payout |
| `notification-service` | 8085 | SQS consumers: SMS, push, audit, low-float alerts |
| `mock-billers` | 8090 | Fake biller APIs with adjustable chaos (latency / failures / unknowns) |
| `common-lib` | – | Shared DTOs, events, errors (plain Java) |
| `common-web` | – | Shared Spring MVC plumbing: Problem Details errors, security error handler, JWT role mapping (auto-configured) |

## Running locally

**Prerequisites:** JDK 21, Docker Desktop, GNU Make (Windows: `choco install make`, then run `make` from Git Bash). No Maven install is needed; the repo ships the Maven Wrapper.

```bash
cp .env.example .env     # optional: compose has local-dev defaults
make up                  # infra only: Postgres, Redis, Artemis, LocalStack; waits until healthy
make up-all              # infra + identity, ledger, api-gateway (builds JARs and images first)
make ps                  # check health
make verify              # build + unit + integration tests (Testcontainers)
make down                # stop (add `make clean` to also wipe data volumes)
```

On Windows without make: `docker compose -f infra/docker-compose.yml up -d --wait` and `mvnw.cmd verify`.

With `make up-all`, the **only** application entry point is the gateway at `http://localhost:8080`; identity and ledger are reachable only inside the Docker network. In the `dev` profile the first admin is `admin` / `admin-dev-password`, and OTP SMS texts appear in `docker logs pm-identity`.

| Infra | Local address |
|---|---|
| PostgreSQL | `localhost:5432` (DBs: identity_db, ledger_db, biller_db, settlement_db, notification_db) |
| Redis | `localhost:6379` |
| Artemis | `localhost:61616` (JMS), console http://localhost:8161 |
| LocalStack | `http://localhost:4566` (SNS + SQS) |

## Resume-claim traceability

Each claim maps to the code and test that prove it. The table is filled in as phases complete.

| # | Claim | Proof |
|---|---|---|
| R1 | Spring Boot microservices | _Phase 0–6_ |
| R2 | Double-entry ledger (JPA/Hibernate, PostgreSQL) | `ZeroSumInvariantIT`: _Phase 2_ |
| R3 | Optimistic locking prevents float overdrafts | `ConcurrentFloatOverdraftIT`: _Phase 2_ |
| R4 | Redis idempotency keys prevent double charges | `IdempotencyIT`: _Phase 2_ |
| R5 | OTP consent for cash-out | `CashOutOtpIT`: _Phase 1–2_ |
| R6 | Concurrent JUnit/Testcontainers + Mockito tests | CI: _every phase_ |
| R7 | JMS retries + DLQ for flaky billers | `BillerRetryAndDlqIT`: _Phase 4_ |
| R8 | Reconciliation poller for UNKNOWN payments | `UnknownStatusReconciliationIT`: _Phase 4_ |
| R9 | SNS → SQS fan-out | `SnsSqsFanOutIT`: _Phase 5_ |
| R10 | Spring Batch settlements | `BillerReconJobIT`, `SettlementJobIT`: _Phase 6_ |
| R11 | Strategy / Adapter patterns | `docs/design-patterns.md`: _Phase 4_ |
| R12 | React web app | Vercel: _Phase 7_ |
| R13 | React Native app | APK release: _Phase 8_ |
| R14 | Docker | `make up`: ✅ Phase 0 |

## License

[MIT](LICENSE)
