# Inspected end-to-end trace — 2026-12-13

This note records one trace that was captured and read in the OpenTelemetry collector. It closes the remaining
Tier 1 item: a producer → broker → consumer trace, inspected, instead of only wired.

## Setup

| Item | Value |
|---|---|
| Date | 2026-12-13, 03:49 UTC |
| Platform | Docker Compose on one Windows 11 host (`--profile app --profile observability`) |
| Services | gateway, transaction, payment, reconciliation, notification, AI assistant |
| Collector | `otel/opentelemetry-collector-contrib:0.116.1`, OTLP HTTP on 4318, `debug` exporter (spans written to the container log) |
| Sampling | `TRACING_SAMPLING_PROBABILITY=1.0` for this run, so every request is traceable. The default in the repository stays 0.1. |

The run used a real operator token from `POST /api/v1/auth/token` and one `POST /api/v1/transactions` through the
gateway. The transaction reached `SUCCESS` (transaction `8c4e098b-6932-4f15-ab7f-bfb4086a1d01`,
reference `TXN-953CBBF887F849AB`).

## Trace 1 — HTTP request through the gateway

Trace id `e123a3371cc180bd1dd9cf154c42685d`, read from the collector log:

| Time (UTC) | Span | Where |
|---|---|---|
| 03:49:57 | `http post /api/v1/transactions/**` | api-gateway, status 201 |
| 03:49:57 | `http post /api/v1/transactions` | transaction-service, status 201 |
| 03:49:57 | security filter chain spans (before/after, authorize, secured, bearer token) | gateway and transaction service |

This shows that the gateway and the transaction service share one trace and one correlation id for one request.

## Trace 2 — producer → broker → consumer

Trace id `861559927f823017321606072a526023`:

| Time (UTC) | Span | Where |
|---|---|---|
| 03:50:03 | `payment-events send` (template `kafkaTemplate`, `messaging.operation=publish`) | payment-service outbox publisher |
| 03:50:03 | `payment-events receive` (group `transaction-service`, partition 0, offset 0) | transaction-service consumer |

The consumer span carries the trace id of the producer span, so the W3C context travels with the Kafka message.
Trace `c6ef1cac4c982308d71bf4d4b39d1f28` shows the same shape on `transaction-events` (transaction-service publish,
payment-service and reconciliation-service receive), and `1d7751b8a81ed38ffe2f322a37b4b234` shows a
`transaction-events` publish with a reconciliation-service receive.

## Limit found by the run — closed on 2026-12-14

On 2026-12-13 the HTTP trace and the Kafka trace were different trace ids: the outbox publisher started a new
trace when it published, because the outbox row stored the event payload and not the request's trace context.

That gap was closed on 2026-12-14. `TraceProvider` stores the request trace in the outbox row, and
`OutboxBatchPublisher` publishes as a child of that stored trace, so the request trace continues into Kafka. In
one Compose run of all six services, a single trace held the gateway → transaction HTTP spans,
`outbox.publish TransactionCreated`, the `transaction-events`/`payment-events` sends and the consumer spans of
payment, reconciliation and transaction. The original two-trace observation is kept below as the record of the
run that found the gap.

The debug exporter prints spans to the collector log. A backend such as Tempo or Jaeger can replace it without a
service change, because the services only know `OTEL_EXPORTER_OTLP_TRACES_ENDPOINT`.

## Repeat it

```bash
JWT_SECRET=... AUTH_OPERATOR_USERNAME=... AUTH_OPERATOR_PASSWORD_HASH=... \
  docker compose --profile app --profile observability up -d

# one transaction through the gateway
scripts/smoke/compose-smoke.sh

docker logs --since 5m finflow-otel-collector | grep -E "http post /api/v1/transactions|events (send|receive)"
```
