#!/bin/bash
# Runs once, on first start of an empty Postgres volume (docker-entrypoint-initdb.d).
#
# One database AND one login role per service. Each role owns only its own database, and
# CONNECT is revoked from PUBLIC, so identity_svc cannot even open a connection to ledger_db.
# That enforces "no cross-service DB access" in the database itself, not just by convention.
#
# Passwords come from the container environment (see docker-compose.yml / .env).
# Re-run with `make clean && make up` after changing this file.
set -euo pipefail

create_service_db() {
  local db="$1" role="$2" password="$3"
  # psql variables (:"role", :'password') quote values safely: no string-building of SQL.
  psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname postgres \
       -v db="$db" -v role="$role" -v password="$password" <<'EOSQL'
CREATE ROLE :"role" LOGIN PASSWORD :'password';
CREATE DATABASE :"db" OWNER :"role";
REVOKE ALL ON DATABASE :"db" FROM PUBLIC;
EOSQL
  echo "created database $db owned by $role"
}

create_service_db identity_db     identity_svc     "${IDENTITY_DB_PASSWORD}"
create_service_db ledger_db       ledger_svc       "${LEDGER_DB_PASSWORD}"
create_service_db biller_db       biller_svc       "${BILLER_DB_PASSWORD}"
create_service_db settlement_db   settlement_svc   "${SETTLEMENT_DB_PASSWORD}"
create_service_db notification_db notification_svc "${NOTIFICATION_DB_PASSWORD}"
