# Alerts

The services publish their own metrics on `/actuator/prometheus`. `infrastructure/prometheus/alerts.yml` holds the
rules that turn those series into alerts, and Alertmanager routes what fires to a Slack channel. On a machine with
no Slack URL it routes to the local receiver instead, so the path can still be followed.

Grafana reads the same series. Its lag panel uses `kafka_consumer_fetch_manager_records_lag_max`; the name without
`_max` is never published, so a panel using it draws nothing.

## The rules

| Alert | Series it reads | Fires when | Severity |
|---|---|---|---|
| `FinflowServiceDown` | `up{job="finflow-services"}` | A scrape has failed for 2 minutes | critical |
| `FinflowHighErrorRate` | `http_server_requests_seconds_count{status=~"5.."}` over all requests | More than 5% of requests are 5xx for 5 minutes | warning |
| `FinflowOutboxPublishFailed` | `finflow_outbox_failed_total` | Any row reached terminal `FAILED` in the last 15 minutes | critical |
| `FinflowTransactionStuck` | `finflow_transaction_stuck_total` | The monitor saw a `PROCESSING` row older than `PT5M` | warning |
| `FinflowSettlementLatency` | `finflow_transaction_settlement_seconds_sum` / `_count` | The **average** creation → settlement time is above 30 s | warning |
| `FinflowConsumerLag` | `kafka_consumer_fetch_manager_records_lag_max` | A consumer is more than 1000 records behind for 10 minutes | warning |
| `FinflowDeadLetter` | `finflow_kafka_deadletter_total` | Any record was parked on a dead-letter topic in the last 15 minutes | warning |

## Why the Kafka metrics needed work

Spring Boot's Kafka metrics auto-configuration only attaches the Micrometer listener to the producer and consumer
factories **it** creates. These services build their own, so a scrape on 2026-12-14 held no `kafka_*` series and the
lag rule could not fire. Each service's `KafkaConfig` now adds `MicrometerProducerListener` and
`MicrometerConsumerListener` to the factory it builds, so the client metrics reach the registry.

Two labels matter:

- Kafka publishes lag as `records_lag_max`, a per-consumer maximum across partitions — not `records_lag`, and not
  per topic.
- Kafka's own metrics carry **no topic label**, so nothing native can say "a record went to
  transaction-events.DLT". The services count each dead-letter publication themselves in
  `finflow.kafka.deadletter`, tagged with `source_topic`. The counter is registered at zero at startup, because a
  counter that first appears holding 1 gives `increase()` nothing to compare and the first dead letter would stay
  silent.

The settlement rule compares the mean, not a percentile: a plain Micrometer timer publishes `_sum`, `_count` and
`_max`, so a `histogram_quantile` over `_bucket` could never fire. A percentile needs service-level objectives on the
timer first.

## One cause, one page

`finflow-ai` maps each scrape address to its service in `prometheus.yml`, so `up` carries the same `application`
label as the other series. That lets Alertmanager inhibit an alert whose service is already reported down: a firing
`FinflowServiceDown` suppresses the error-rate, lag and dead-letter alerts for the same `application` only.

Before the relabel, `up` had no `application` label, so "equal on `application`" compared two absent labels and
suppressed every alert that also lacked one — a real `FinflowTransactionStuck` disappeared behind a service that was
down. Checked against a running Alertmanager on 2026-12-14: a `FinflowConsumerLag` for `notification-service` was
inhibited by its own `FinflowServiceDown` (`inhibitedBy` set), while the same alert for `payment-service` stayed
active.

## Rule tests

`infrastructure/prometheus/tests/alerts_test.yml` feeds synthetic series through the real rules with `promtool test
rules` and asserts which alerts fire and which stay silent. All seven rules have a firing case and a quiet case:
below the threshold, inside the `for:` window, or with a healthy instance next to the failing one.

```bash
scripts/observability/check-alerts.sh     # promtool check rules + check config + test rules
```

The same script runs in CI (`test.yml`, job `alerts`), so a renamed series or a wrong threshold fails the build
instead of leaving a rule that can never fire.

## Running it locally

```bash
docker compose --profile observability up -d prometheus alertmanager alert-sink
# rules and routing are visible at
#   http://localhost:9090/alerts   (what Prometheus thinks)
#   http://localhost:9093          (Alertmanager UI)
#   docker compose logs -f alert-sink   (what a receiver got)
```

`alert-sink` is a small Python receiver in `infrastructure/alertmanager/sink.py`. It prints each alert.

## Where alerts go

Two Alertmanager configs exist, and Compose picks one at start:

| File | Used when | Receiver |
|---|---|---|
| `alertmanager.yml` | `SLACK_WEBHOOK_URL` is set | Slack, with the URL rendered into a temporary copy at start |
| `alertmanager-local.yml` | `SLACK_WEBHOOK_URL` is empty | `alert-sink` through `ALERT_WEBHOOK_URL` |

Both files hold the same route and the same inhibition rule; only the receiver differs.
`scripts/observability/check-alerts.sh` validates both with `amtool check-config`, so a broken route or a missing
inhibition rule fails in CI.

The receiver must be Slack's own type. A Slack incoming webhook accepts its own payload, not the Alertmanager
notification JSON, so a plain `webhook_configs` entry pointed at a Slack URL is rejected with `invalid_payload`.
Set the URL in your private env file, never in the repository:

```bash
SLACK_WEBHOOK_URL=https://hooks.slack.com/services/...
```

## Order of investigation

1. **Outbox `FAILED`** — the money is safe and committed; the event is not delivered. Find the cause in the
   service log, then requeue the row through the audited admin endpoint for that service:
   `POST /api/v1/admin/outbox/{transactions|payments|reconciliation}/requeue` with
   `{"eventIds": ["..."]}` and an ADMIN token.
2. **Stuck transaction** — nothing changed it automatically, by design. Decide cancel or retry; the payment may
   still arrive.
3. **Consumer lag** — check the downstream database first, then the consumer log.
4. **Dead letter** — read the consumer's error, fix the cause, then replay with the ADMIN endpoint. Replay is
   audited and idempotent by event id.

## What was verified

- `promtool check rules`, `check config` and `test rules` pass, with a fire-and-silent case for every one of the
  seven rules; Prometheus serves all seven at `/api/v1/rules`.
- The Kafka client metrics appear on a live scrape for all four consumers (`..._records_lag_max` at 0), and
  `finflow_kafka_deadletter_total` is present at 0 on transaction, payment, reconciliation and notification.
- Real alerts that reached the sink:
  - `FinflowServiceDown` after the notification-service container was stopped;
  - `FinflowTransactionStuck` from the live metric;
  - `FinflowDeadLetter` after one malformed record was published to `transaction-events` and both consumers parked
    it: `ALERT FinflowDeadLetter status=firing severity=warning application=reconciliation-service`.
- `FinflowHighErrorRate` fired from a real failure: PostgreSQL was paused, every request through the gateway got
  `503`, and the sink printed it for `transaction-service` and `api-gateway` (`ALERT FinflowHighErrorRate
  status=firing severity=warning`). After the database was unpaused, three requests answered `200` again.
- Alerts reached a real Slack channel on 2026-12-14: with `SLACK_WEBHOOK_URL` set and the six services stopped,
  all six `FinflowServiceDown` alerts appeared in Alertmanager with an `application` label, and Alertmanager
  reported `alertmanager_notifications_total{integration="slack"} 6` with every
  `alertmanager_notifications_failed_total` series still at 0.
- The three remaining rules were exercised live on 2026-12-16 against the Compose stack with Alertmanager on
  the Slack receiver (`SLACK_WEBHOOK_URL`):
  - `FinflowOutboxPublishFailed`: `transaction-service` ran with `OUTBOX_MAX_PUBLISH_ATTEMPTS=3` while Kafka was
    paused; one created transaction left its outbox row `FAILED` after 3 attempts and `finflow.outbox_failed_total`
    read 1. The alert fired in Prometheus and reached Alertmanager. The service was returned to its normal config and
    the row was requeued through `POST /api/v1/admin/outbox/transactions/requeue`: it became `PUBLISHED` and the
    transaction settled `SUCCESS`, with one `outbox_requeue_audit` row.
  - `FinflowSettlementLatency`: `payment-service` was stopped for 60 s while 12 transactions were created directly
    at `transaction-service`, then started; the 12 samples averaged 78.97 s. The alert fired after its 10-minute
    `for:` window.
  - `FinflowConsumerLag`: a temporary trigger on `finflow_reconciliation.processed_events` slowed each consumed
    record, and transactions were created until the `reconciliation-service` group lag stayed above 1000 records.
    The lag gauge (`kafka_consumer_fetch_manager_records_lag_max`) reports `NaN` between fetches when a batch
    takes long, so the trigger delay was set to 0.05 s per record to keep a numeric value at every evaluation. The
    alert fired after 10 minutes with the group lag around 5,000 records. The trigger and function were then
    dropped and the lag drained to 0; the alert resolved.
  - All three alerts appeared in Alertmanager and `alertmanager_notifications_total{integration="slack"}` rose
    each time, with every `alertmanager_notifications_failed_total{integration="slack"}` series at 0.
  - The drills created about 9,000 transactions in the dev databases; the outbox drill added one row and the lag
    drill used only a temporary database trigger that was removed afterwards.
