#!/bin/sh
# Creates the three database roles for local development (ADR-004).
# Run once by the postgres image on first start (/docker-entrypoint-initdb.d),
# and by the backend's Testcontainers tests. Passwords come from the environment;
# there are no defaults, so nothing secret lives in the repository.
set -eu

: "${SUNNY_DB_MIGRATOR_PASSWORD:?SUNNY_DB_MIGRATOR_PASSWORD is not set}"
: "${SUNNY_DB_BACKEND_PASSWORD:?SUNNY_DB_BACKEND_PASSWORD is not set}"
: "${SUNNY_DB_AI_PASSWORD:?SUNNY_DB_AI_PASSWORD is not set}"

psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" \
     -v dbname="$POSTGRES_DB" \
     -v migrator_pw="$SUNNY_DB_MIGRATOR_PASSWORD" \
     -v backend_pw="$SUNNY_DB_BACKEND_PASSWORD" \
     -v ai_pw="$SUNNY_DB_AI_PASSWORD" <<'SQL'
-- sunny_migrator owns all schemas and tables and runs Flyway.
CREATE ROLE sunny_migrator LOGIN PASSWORD :'migrator_pw';
-- sunny_backend writes app.*, reads research.* (grants in Flyway V1).
CREATE ROLE sunny_backend LOGIN PASSWORD :'backend_pw';
-- sunny_ai writes research.*, reads only the worker views and the Flyway history.
CREATE ROLE sunny_ai LOGIN PASSWORD :'ai_pw';

REVOKE ALL ON DATABASE :"dbname" FROM PUBLIC;
GRANT CONNECT, CREATE ON DATABASE :"dbname" TO sunny_migrator;
GRANT CONNECT ON DATABASE :"dbname" TO sunny_backend, sunny_ai;
REVOKE ALL ON SCHEMA public FROM PUBLIC;
SQL
