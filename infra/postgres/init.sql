-- Runs once, on first start of an empty Postgres volume (docker-entrypoint-initdb.d).
-- One database per service: each service owns its data, and no service reads another's tables.
-- (Re-run with `make clean && make up` if you change this file.)

CREATE DATABASE identity_db;
CREATE DATABASE ledger_db;
CREATE DATABASE biller_db;
CREATE DATABASE settlement_db;
CREATE DATABASE notification_db;
