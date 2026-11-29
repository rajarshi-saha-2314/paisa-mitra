# PaisaMitra developer commands.
# Windows: install once with `choco install make` (admin PowerShell), then run `make` from Git Bash
# (or a VS Code Git Bash terminal) so recipes run under sh.

COMPOSE_FILE := infra/docker-compose.yml
# .env is optional: compose has local-dev defaults. Use it only when it exists (checked by make, not the shell).
ENV_FILE     := $(if $(wildcard .env),--env-file .env,)
COMPOSE      := docker compose -f $(COMPOSE_FILE) $(ENV_FILE)
MVNW         := ./mvnw

.DEFAULT_GOAL := help
.PHONY: help up up-all down restart ps logs clean build test verify

help:  ## List available targets
	@grep -E '^[a-zA-Z_-]+:.*## ' $(MAKEFILE_LIST) | awk 'BEGIN {FS = ":.*## "}; {printf "  %-10s %s\n", $$1, $$2}'

up:  ## Start infra and wait until every container is healthy
	$(COMPOSE) up -d --wait

up-all: build  ## Build JARs + images, start infra AND services (gateway on http://localhost:8080)
	$(COMPOSE) --profile app up -d --build --wait

down:  ## Stop everything (keeps data volumes)
	$(COMPOSE) --profile app down

restart: down up  ## Restart infra

ps:  ## Show container status and health
	$(COMPOSE) ps

logs:  ## Follow infra logs
	$(COMPOSE) logs -f

clean:  ## Stop infra AND delete data volumes (fresh DBs, queues, topics)
	$(COMPOSE) --profile app down -v

build:  ## Compile and package all modules, skipping tests
	$(MVNW) -B -DskipTests package

test:  ## Unit tests only (surefire)
	$(MVNW) -B test

verify:  ## Unit + integration tests (Testcontainers) + JaCoCo reports
	$(MVNW) -B verify
