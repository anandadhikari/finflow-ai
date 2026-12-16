# Backup and restore

Each service owns one database, so each database is dumped and restored on its own. A restore of one service never
touches another service's data.

## Take a backup

```bash
scripts/database/backup.sh
# backups/20261214T090000Z/
#   finflow_transaction.dump  finflow_payment.dump  ...  SHA256SUMS
```

The script runs `pg_dump --format=custom` inside the PostgreSQL container. A custom-format dump can be listed with
`pg_restore -l` and restored selectively, which a plain SQL file cannot.

Check a dump without a database:

```bash
docker exec -i finflow-postgres pg_restore -l < backups/20261214T090000Z/finflow_transaction.dump | head
```

## Check the backup by restoring it

Restore into a scratch database first. The target database is created when it is missing.

```bash
FORCE=yes DB=finflow_transaction_restore \
  scripts/database/restore.sh backups/20261214T090000Z/finflow_transaction.dump

docker exec finflow-postgres psql -U finflow -d finflow_transaction_restore -c '\dt'
```

## Restore over a live database

1. Scale the service to zero (`docker compose stop transaction-service`, or
   `kubectl -n finflow scale deployment/transaction-service --replicas=0`). The application and Flyway must not write
   during the restore.
2. Restore with `DB=finflow_transaction`.
3. Start the service. Flyway checks the schema history; if the dump is older than the current schema version, the
   pending migrations run on start.

## Limits

- No point-in-time recovery: the dump is a point-in-time snapshot, and anything written after it is lost. Continuous
  archiving (WAL) is the next step if the data must be recoverable to the second.
- Dumps are written to the local filesystem under `backups/`, which is git-ignored. A real deployment copies them to
  object storage and keeps a copy on another host.
- Kafka is not backed up: the topics hold events that the databases and outboxes can regenerate from replay.

## What was verified

`backup.sh` and `restore.sh` were run against the Compose PostgreSQL: a dump of all five databases was taken, and
one database was restored into a scratch database and checked with `\dt` and a row count. The over-a-live-database
path and the Kubernetes path were not run.

**2026-12-16 — restore over a live database:** the Compose stack was stopped, PostgreSQL was started, and
`backup.sh` wrote all five dumps to `backups/20261216T085130Z` (all SHA-256 checksums OK). `transaction-service`
stayed stopped. Every table in `finflow_transaction` was fingerprinted before the restore (row count plus MD5 of
the ordered rows). `FORCE=yes DB=finflow_transaction scripts/database/restore.sh` restored the dump over the live
database with exit code 0 and no error line; the same fingerprint after the restore matched. The dump was also
restored into a scratch database (`finflow_transaction_verify`) and matched the live database table for table
(`transactions` 7,118 rows, `outbox_events` 21,333, `processed_events` 14,215, `idempotency_keys` 4,
`flyway_schema_history` 7 rows, two empty audit tables). The scratch database was then dropped.
`transaction-service` was started again, Flyway accepted the restored schema, the service started, and
`/actuator/health/readiness` answered `200`. The Kubernetes path was not run (no cluster here).
