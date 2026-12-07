# ADR 0009 — Metrics with Micrometer/Prometheus, tracing with OpenTelemetry

- **Date:** 2026-12-06
- **Status:** accepted
- **Applies to:** `common/observability`, every service, `docker-compose.yml`, `infrastructure/`

## Context

`AGENTS.md` §13 asks for Prometheus metrics, Grafana dashboards and OpenTelemetry tracing across services and
Kafka; §4 lists distributed tracing as a required pattern; §6 wants a trace/correlation id in logs. Nothing was
exposed before this change, so there was no way to answer "how many requests, how slow, which ones failed" without
reading logs.

Three questions had to be answered first: what to instrument, where the shared wiring lives, and how much tracing
to claim.

## Decision

### 1. One shared module, no custom instrumentation

`common/observability` pulls in Actuator, the Prometheus registry, the Micrometer Tracing bridge for OpenTelemetry
and the OTLP exporter, and contributes exactly one thing of its own: a common `application` tag on every meter.
Every service imports `FinflowObservabilityConfiguration` next to the security configuration, so metrics and
tracing arrive by being on the classpath.

The numbers come from Micrometer's existing instrumentation — HTTP server requests (count, latency percentiles,
status), the JVM, HikariCP, the Kafka clients, Spring Kafka listeners and the Resilience4j circuit breaker — not
from hand-rolled counters. Rule 9 forbids invented metrics, and a counter that exists only to look impressive is an
invented metric; dashboards therefore measure what the runtime already knows.

### 2. Scrape over HTTP, not a push gateway

Every service exposes `/actuator/prometheus` and `/actuator/metrics`. `docker compose --profile observability up -d`
starts Prometheus, which scrapes the five services through `host.docker.internal` (they run on the host), and
Grafana, which reads Prometheus with a provisioned datasource and one provisioned dashboard
(`FinFlow services`: request rate, p95 latency, 5xx rate, JVM heap, Kafka consumer lag).

Prometheus export is enabled explicitly (`management.prometheus.metrics.export.enabled=true`). With more than one
registry on the classpath — the test scope adds a simple one — Spring Boot stops opting a backend in by default,
and without that flag the `prometheus` endpoint is never created, which is exactly the 404 the first test run hit.
Making it explicit is also clearer than depending on a default.

Those actuator endpoints are permitted without a token because a scraper has none. That is a deliberate local
choice, recorded here: in a deployment the ingress must expose the actuator paths only inside the cluster.

### 3. Tracing: HTTP is real, Kafka producers are real, consumers are not yet

Micrometer Tracing over OpenTelemetry creates HTTP server spans automatically, and the OTLP exporter ships them to
`OTEL_EXPORTER_OTLP_TRACES_ENDPOINT` (the collector in compose, which logs spans locally; swapping in Tempo or
Jaeger is a configuration change, not a code change). Sampling is
`TRACING_SAMPLING_PROBABILITY` (0.1 by default) so a local run can trace everything while a shared environment
samples.

The three services that publish set `observationEnabled` on their `KafkaTemplate`, so every send creates a span and
carries W3C trace headers on the record. **Consumer-side spans are not created yet**: the listener factories are
custom (they own retries and the DLT), and enabling observation there needs the registry wired explicitly rather
than by Spring Boot's auto-configuration. The event envelope already carries its own `traceId`/`spanId`, recorded
at commit time, which is what currently links an event to the request that produced it. This gap is recorded in
`AGENTS.md` rather than papered over.

### 4. Logging stays structured, not traced-in-code

Services already log with the event's trace id where it exists. Adding the current span's trace id to the log
pattern is a small follow-up that belongs with the deployment milestone, where the collector and a log backend
exist. No log line contains a token, secret or full PII (rule 10).

## Consequences

- `/actuator/prometheus` must answer without a token, which the gateway test pins.
- Metrics, spans and dashboards work in tests and locally without any external service; only the trace *export*
  needs the collector, and its absence degrades to log noise, never to a request failure.
- Adding a service means adding it to `infrastructure/prometheus/prometheus.yml`; there is no service discovery at
  this size.
- The provisioned dashboard is intentionally small. It is a starting point that measures real series, not a
  reproduction of a vendor dashboard.
- No alert rules yet: alerting needs a target service and an on-call story that this project does not have.

## Alternatives considered

- **`spring-boot-starter-actuator` alone** — no Prometheus format, so no scraping.
- **A vendor APM agent** — outside the fixed stack (§2) and adds a runtime agent to every JVM.
- **OpenTelemetry Java agent** — would instrument without code changes, but it hides the dependency boundary and
  conflicts with the "only the Section 2 stack" rule; the Micrometer bridge is the Spring-native path.
- **Zipkin/Jaeger in compose instead of a collector** — the collector is the seam that lets the backend change
  without touching the services, and its debug exporter proves the pipeline without another UI.
- **Custom business counters (payments processed, exceptions raised)** — would be genuine, but each one needs an
  owner, a unit and a query; the HTTP/Kafka/JVM series already answer the questions this milestone needs.
