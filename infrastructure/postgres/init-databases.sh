#!/bin/bash
# Creates one database per service. Each service owns its schema and never reads another service's tables.
# Runs only on the first start of an empty PostgreSQL data volume.
set -euo pipefail

for database in finflow_transaction finflow_payment finflow_reconciliation finflow_ai finflow_notification; do
  echo "Creating database ${database}"
  psql -v ON_ERROR_STOP=1 --username "${POSTGRES_USER}" --dbname "${POSTGRES_DB}" \
    -c "CREATE DATABASE \"${database}\";"
done
