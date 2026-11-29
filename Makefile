# PaisaMitra developer commands.
# Windows: install once with `choco install make` (admin PowerShell), then run `make` from Git Bash
# (or a VS Code Git Bash terminal) so recipes run under sh.

COMPOSE_FILE := infra/docker-compose.yml
# .env is optional: compose has local-dev defaults. Use it only when it exists (checked by make, not the shell).
ENV_FILE     := $(if $(wildcard .env),--env-file .env,)
COMPOSE      := docker compose -f $(COMPOSE_FILE) $(ENV_FILE)
MVNW         := ./mvnw

.DEFAULT_GOAL := help
.PHONY: help up up-all down restart ps logs clean build test verify tunnel web observe seed demo

help:  ## List available targets
	@grep -E '^[a-zA-Z_-]+:.*## ' $(MAKEFILE_LIST) | awk 'BEGIN {FS = ":.*## "}; {printf "  %-10s %s\n", $$1, $$2}'

up:  ## Start infra and wait until every container is healthy
	$(COMPOSE) up -d --wait

up-all: build  ## Build JARs + images, start infra AND services (gateway on http://localhost:8080)
	$(COMPOSE) --profile app up -d --build --wait

tunnel:  ## Expose ONLY the gateway on your ngrok static domain (needs NGROK_AUTHTOKEN + NGROK_DOMAIN in .env)
	@test -f .env && grep -q '^NGROK_AUTHTOKEN=.' .env && grep -q '^NGROK_DOMAIN=.' .env \
		|| { echo "Set NGROK_AUTHTOKEN and NGROK_DOMAIN in .env first (see .env.example)"; exit 1; }
	$(COMPOSE) --profile app --profile tunnel up -d --wait ngrok
	@echo "Gateway is public at https://$$(grep '^NGROK_DOMAIN=' .env | cut -d= -f2)"

observe:  ## Start Prometheus (localhost:9090) + Grafana (localhost:3000) for the running stack
	docker compose -f infra/docker-compose.observability.yml $(ENV_FILE) up -d --wait
	@echo "Grafana: http://localhost:3000  (dashboard: PaisaMitra overview)"

seed:  ## Create demo agents, customers (with MPINs) and some history on the running stack
	./scripts/seed.sh

demo:  ## Scripted end-to-end demo: cash-in, bill pay success / failure / UNKNOWN, reconciliation
	./scripts/demo.sh

web:  ## Run the web dashboard locally (http://localhost:5173) against the local gateway
	cd web-dashboard && npm ci && npm run dev

down:  ## Stop everything (keeps data volumes)
	-docker compose -f infra/docker-compose.observability.yml down
	$(COMPOSE) --profile app --profile tunnel down

restart: down up  ## Restart infra

ps:  ## Show container status and health
	$(COMPOSE) ps

logs:  ## Follow infra logs
	$(COMPOSE) logs -f

clean:  ## Stop infra AND delete data volumes (fresh DBs, queues, topics)
	$(COMPOSE) --profile app --profile tunnel down -v

build:  ## Compile and package all modules, skipping tests
	$(MVNW) -B -DskipTests package

test:  ## Unit tests only (surefire)
	$(MVNW) -B test

verify:  ## Unit + integration tests (Testcontainers) + JaCoCo reports
	$(MVNW) -B verify
