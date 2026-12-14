#!/usr/bin/env bash
# Restores one database from a dump written by backup.sh.
#
#   scripts/database/restore.sh backups/20261214T090000Z/finflow_transaction.dump
#   DB=finflow_transaction_restore CONTAINER=finflow-postgres scripts/database/restore.sh path/to.dump
#
# The target database is created when it is missing. With DB set to a scratch name the restore can be checked
# without touching the service database; restoring over a live one needs the service stopped, because Flyway
# and the application must not write while pg_restore drops and recreates objects.
set -euo pipefail

DUMP="${1:-}"
if [ -z "$DUMP" ] || [ ! -f "$DUMP" ]; then
  echo "usage: $0 <path-to-dump>   (DB=<target database>)" >&2
  exit 1
fi

CONTAINER="${CONTAINER:-finflow-postgres}"
DB_USER="${DB_USER:-finflow}"
DB="${DB:-$(basename "$DUMP" .dump)}"

if [ "${FORCE:-}" != "yes" ]; then
  read -r -p "Restore $DUMP into database '$DB' on $CONTAINER? Type yes: " answer
  [ "$answer" = "yes" ] || { echo "restore cancelled"; exit 1; }
fi

PSQL=(docker exec -i "$CONTAINER" psql -U "$DB_USER" -v ON_ERROR_STOP=1)
if ! "${PSQL[@]}" -d postgres -tAc "SELECT 1 FROM pg_database WHERE datname = '$DB'" | grep -q 1; then
  "${PSQL[@]}" -d postgres -c "CREATE DATABASE \"$DB\""
  echo "restore: created $DB"
fi

docker exec -i "$CONTAINER" pg_restore -U "$DB_USER" --clean --if-exists --no-owner --no-privileges \
  --dbname "$DB" < "$DUMP"
echo "restore: $DUMP -> $DB"
