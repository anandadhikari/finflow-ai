#!/usr/bin/env bash
# Dumps every FinFlow database to one timestamped folder.
#
# It runs pg_dump inside the PostgreSQL container (Compose or any container reachable by `docker exec`) and writes
# a custom-format dump per database plus a checksum file. A custom-format dump restores with pg_restore and can be
# listed with `pg_restore -l` without touching a database.
#
#   scripts/database/backup.sh
#   OUT_DIR=backups/manual CONTAINER=finflow-postgres scripts/database/backup.sh
#
# One database per service is a rule, so each database is dumped on its own: a restore can bring back one service
# without rewriting another service's data.
set -euo pipefail

CONTAINER="${CONTAINER:-finflow-postgres}"
DB_USER="${DB_USER:-finflow}"
DBS="${DBS:-finflow_transaction finflow_payment finflow_reconciliation finflow_notification finflow_ai}"
STAMP="$(date -u +%Y%m%dT%H%M%SZ)"
OUT_DIR="${OUT_DIR:-backups/$STAMP}"

mkdir -p "$OUT_DIR"

echo "backup: $CONTAINER -> $OUT_DIR"
for db in $DBS; do
  if ! docker exec "$CONTAINER" psql -U "$DB_USER" -d postgres -tAc \
      "SELECT 1 FROM pg_database WHERE datname = '$db'" | grep -q 1; then
    echo "  skip $db (no such database)" >&2
    continue
  fi
  docker exec "$CONTAINER" pg_dump -U "$DB_USER" --format=custom --no-owner --no-privileges "$db" \
    > "$OUT_DIR/$db.dump"
  echo "  $db $(wc -c < "$OUT_DIR/$db.dump") bytes"
done

( cd "$OUT_DIR" && sha256sum ./*.dump > SHA256SUMS )
echo "backup: checksums written to $OUT_DIR/SHA256SUMS"
