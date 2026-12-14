# ADR 0028 — Release operations: alerts, deploy, backup and TLS

- **Date:** 2026-12-14
- **Status:** Accepted

## Context

The project could be built, tested and run, but not operated. Four gaps made a release unsafe:

1. Metrics were collected and drawn on a dashboard, and nothing turned them into an alert. A `FAILED` outbox row, a
   stuck transaction or a dead service produced a WARN line in a log that nobody reads at night.
2. Images were published to GHCR on a tag, and the cluster was updated by hand. There was no release step in CI.
3. No database backup existed, and Flyway is forward-only, so a bad migration had no way back.
4. The Ingress had no certificate, so a public hostname could only be served over plain HTTP.

## Decision

1. **Alerts live in `infrastructure/prometheus/alerts.yml`** and use only series the services actually export.
   Seven rules cover service down, 5xx ratio, terminal outbox failure, stuck transactions, average settlement
   latency, consumer lag and dead-letter publications. Alertmanager routes them to a Slack channel
   (`SLACK_WEBHOOK_URL`), or to the local receiver when no Slack URL is set.

   Three corrections came from checking the rules against a live scrape: the settlement timer publishes no histogram
   buckets, so the percentile rule became a mean over 15 minutes; Spring Boot's Kafka metrics auto-configuration
   skips a factory the application builds itself, so each service now adds the Micrometer producer and consumer
   listeners; and because Kafka metrics carry no topic label, each service counts dead-letter publications in
   `finflow.kafka.deadletter`, registered at zero at startup so `increase()` sees the first one. An inhibition rule was also
   changed: `up` carries no `application` label, so "equal on `application`" compared two absent labels and suppressed
   unrelated alerts. Prometheus now maps each scrape address to its service, which puts `application` on `up`, and
   the inhibition rule suppresses only the alerts of the service that is down. Grafana's lag panel used
   `kafka_consumer_fetch_manager_records_lag`, a series that is never published; it now reads `_lag_max` like the
   alert does.
2. **`deploy.yml` applies the manifests and rolls the six Deployments** to the tag that was pushed. It requires the
   `KUBE_CONFIG` secret and an existing `finflow-secrets` Secret, and it refuses to run without them instead of
   creating a credential.
3. **Backups are per database**, because each service owns one database. `scripts/database/backup.sh` writes a
   custom-format `pg_dump` plus SHA-256 checksums; `restore.sh` restores one database and creates it when missing.
   The runbook requires a restore into a scratch database before a restore over a live one.
4. **The Ingress terminates TLS with the `finflow-tls` Secret.** A local cluster uses a self-signed certificate from
   `scripts/deploy/self-signed-tls.sh`; a real hostname puts a proper certificate in the same Secret name and needs no
   manifest change.

## Consequences

- Alertmanager has no environment substitution, so its config is rendered from `SLACK_WEBHOOK_URL` (or
  `ALERT_WEBHOOK_URL`) into a temporary copy at container start. That is one `sed` line in Compose, not a template
  engine.
- Two Alertmanager configs exist because the receiver type differs: Slack's incoming webhook rejects the
  Alertmanager notification JSON with `invalid_payload`, so the Slack path uses `slack_configs` and the local path
  keeps `webhook_configs`. The route and the inhibition rule are repeated in both, and `check-alerts.sh` validates
  both, so a change in one that is missing from the other fails CI.
- `alert-sink` exists so the delivery path can be seen working locally. It prints alerts and stores nothing; it is
  not a delivery channel.
- The deploy workflow assumes one namespace and a forward-only schema. A rollback is an image rollback; a migration
  needs the add → deploy → remove pattern.
- TLS at the Ingress leaves cluster-internal traffic in plain HTTP. That is acceptable for a single-namespace
  deployment and is recorded, not hidden.
- The `finflow-secrets` Secret is created out of band. CI checks that it exists; it never prints or creates it.

## Verification

- `promtool check rules`, `check config` and `test rules` pass; Prometheus serves all seven rules, and every series
  they read was present in a live query. The rule tests are in `infrastructure/prometheus/tests/alerts_test.yml`, cover all seven rules
  with a firing and a quiet case each, and run in CI.
- Inhibition was checked against a running Alertmanager: a `FinflowConsumerLag` for `notification-service` was
  inhibited by that service's `FinflowServiceDown`, while the same alert for `payment-service` stayed active.
- Four real alerts reached the sink, the fourth from a paused PostgreSQL (`503` on every request, recovered to
  `200` after unpause): `FinflowHighErrorRate` for `transaction-service` and `api-gateway`. `FinflowServiceDown` after the notification-service container was stopped,
  `FinflowTransactionStuck` from the live metric, and `FinflowDeadLetter` after one malformed record was published to
  `transaction-events`. The stuck alert is what exposed the inhibition bug: it was suppressed until that rule was
  removed.
- `backup.sh` dumped all five databases; `restore.sh` restored `finflow_transaction` into `finflow_transaction_restore`
  and the restored database held the same 5 tables and 5 Flyway history rows as the source.
- `deploy.yml`, the Ingress and the Ingress TLS block were YAML-checked only. No cluster and no GitHub credential
  were available here, so neither deploy nor a TLS handshake was observed.
