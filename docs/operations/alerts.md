# Alerts

The services publish their own metrics on `/actuator/prometheus`. `infrastructure/prometheus/alerts.yml` holds the
rules that turn those series into alerts, and Alertmanager routes what fires to one webhook.

## The rules

| Alert | Series | Fires when | Severity |
|---|---|---|---|
| `FinflowServiceDown` | `up{job="finflow-services"}` | A scrape has failed for 2 minutes | critical |
| `FinflowHighErrorRate` | `http_server_requests_seconds_count{status=~"5.."}` | More than 5% of requests are 5xx for 5 minutes | warning |
| `FinflowOutboxPublishFailed` | `finflow_outbox_failed_total` | Any row reached terminal `FAILED` in the last 15 minutes | critical |
| `FinflowTransactionStuck` | `finflow_transaction_stuck_total` | The monitor saw a `PROCESSING` row older than `PT5M` | warning |
| `FinflowSettlementLatency` | `finflow_transaction_settlement_seconds_bucket` | p95 creation → terminal decision above 30 s | warning |
| `FinflowConsumerLag` | `kafka_consumer_fetch_manager_records_lag` | Above 1000 records for 10 minutes | warning |
| `FinflowDeadLetter` | `kafka_consumer_fetch_manager_records_consumed_total{topic=~".*\\.DLT"}` | Any dead-letter record was consumed | warning |

Every series above already existed; the rules add no new metric. `FinflowServiceDown` also suppresses the other
alerts for the same `application`, so one dead service does not page twice.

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

1. **Outbox `FAILED`** — the money is safe and committed; the event is not delivered. Find the cause in    the service log, then requeue the row through the audited admin endpoint for that service:
   `POST /api/v1/admin/outbox/{transactions|payments|reconciliation}/requeue` with
   `{"eventIds": ["..."]}` and an ADMIN token.
2. **Stuck transaction** — nothing changed it automatically, by design. Decide cancel or retry; the payment may
   still arrive.
3. **Consumer lag** — check the downstream database first, then the consumer log.
4. **Dead letter** — read the consumer's error, fix the cause, then replay with the ADMIN endpoint. Replay is
   audited and idempotent by event id.

## What was verified

`promtool check rules` and `promtool check config` pass on these files, and Alertmanager delivers to the sink
(recorded in `docs/decisions/0028-release-operations.md`). A rule *firing* from a real failure was not produced on
this machine; the series it reads are the ones the tests assert.
