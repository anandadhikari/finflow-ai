# Alerts

The services publish their own metrics on `/actuator/prometheus`. `infrastructure/prometheus/alerts.yml` holds the
rules that turn those series into alerts, and Alertmanager routes what fires to one webhook.

## The rules

Every rule below was checked against a live scrape on 2026-12-14: the series it reads was present in Prometheus, or
the rule was changed or removed.

| Alert | Series it reads | Fires when | Severity |
|---|---|---|---|
| `FinflowServiceDown` | `up{job="finflow-services"}` | A scrape has failed for 2 minutes | critical |
| `FinflowHighErrorRate` | `http_server_requests_seconds_count{status=~"5.."}` over all requests | More than 5% of requests are 5xx for 5 minutes | warning |
| `FinflowOutboxPublishFailed` | `finflow_outbox_failed_total` | Any row reached terminal `FAILED` in the last 15 minutes | critical |
| `FinflowTransactionStuck` | `finflow_transaction_stuck_total` | The monitor saw a `PROCESSING` row older than `PT5M` | warning |
| `FinflowSettlementLatency` | `finflow_transaction_settlement_seconds_sum` / `_count` | The **average** creation → settlement time is above 30 s | warning |

Two corrections came out of that check:

- The settlement rule first used `histogram_quantile` over `..._bucket`. A plain Micrometer timer publishes `_sum`,
  `_count` and `_max` only, so the bucket series did not exist and the rule could never fire. It now compares the
  mean of the `SUCCESS` settlements over 15 minutes. A percentile needs service-level objectives on the timer first.
- Two Kafka rules (consumer lag, dead-letter consumption) were removed. The services build their own Kafka consumer
  and producer factories, so the Kafka client metrics are not bound to the registry, and a scrape held no `kafka_*`
  series at all. Watch lag with `kafka-consumer-groups.sh` and dead letters with the audited replay endpoints until a
  metrics binding exists. A rule that reads a series nobody exports is not coverage.

`FinflowServiceDown` has no inhibition rule any more. The first version inhibited other alerts with the same
`application` label, but `up` carries no `application`, so "equal on a missing label" suppressed every alert that
also lacked one — a firing `FinflowServiceDown` hid a real `FinflowTransactionStuck` on 2026-12-14.

## Running it locally

```bash
docker compose --profile observability up -d prometheus alertmanager alert-sink
# rules and routing are visible at
#   http://localhost:9090/alerts   (what Prometheus thinks)
#   http://localhost:9093          (Alertmanager UI)
#   docker compose logs -f alert-sink   (what a receiver got)
```

`alert-sink` is a small Python receiver in `infrastructure/alertmanager/sink.py`. It prints each alert. Point
`ALERT_WEBHOOK_URL` at a real receiver to replace it.

## Order of investigation

1. **Outbox `FAILED`** — the money is safe and committed; the event is not delivered. Find the cause in the
   service log, then requeue the row through the audited admin endpoint for that service:
   `POST /api/v1/admin/outbox/{transactions|payments|reconciliation}/requeue` with
   `{"eventIds": ["..."]}` and an ADMIN token.
2. **Stuck transaction** — nothing changed it automatically, by design. Decide cancel or retry; the payment may
   still arrive.
3. **Settlement latency** — check that the payment service still gets gateway answers, then the consumer lag with
   `kafka-consumer-groups.sh`.
4. **Dead letter** — read the consumer's error, fix the cause, then replay with the ADMIN endpoint. Replay is
   audited and idempotent by event id.

## What was verified

- `promtool check rules` and `promtool check config` pass; Prometheus serves the five rules at `/api/v1/rules`.
- Every series in the table was present in a live Prometheus query on 2026-12-14.
- Two real alerts reached the sink: `FinflowServiceDown` after the notification-service container was stopped
  (`ALERT FinflowServiceDown status=firing severity=critical`), and `FinflowTransactionStuck` from the live metric
  (`ALERT FinflowTransactionStuck status=firing severity=warning`). The second one was first suppressed by the
  inhibition rule above; it arrives once the rule is gone.
- Not exercised: `FinflowHighErrorRate`, `FinflowOutboxPublishFailed` and `FinflowSettlementLatency` firing. Their
  series exist and their expressions return values (0 failures, 1.51 s average settlement on the local data), but no
  live failure produced them.
