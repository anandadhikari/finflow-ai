# 0022 — Each consumer owns a fixed-topic DLT replay endpoint

**Date:** 2026-12-09
**Status:** Accepted

## Context

The payment service had the only replay endpoint. It accepted any `sourceTopic` and was the de facto recovery
tool for `transaction-events.DLT`, but the transaction service (`payment-events`) and the reconciliation
consumer (`transaction-events`) still required manual console or SQL work. Manual recovery is unaudited and easy
to point at the wrong topic.

## Decision

1. Each service that consumes a topic exposes an ADMIN-only replay endpoint fixed to that topic:
   - payment: `POST /api/v1/admin/dlt/replay` (existing path, now fixed to `transaction-events`),
   - transaction: `POST /api/v1/admin/dlt/payment-events/replay`,
   - reconciliation: `POST /api/v1/admin/dlt/transaction-events/replay`,
   - notification: `POST /api/v1/admin/dlt/reconciliation-events/replay`.
2. The path names the dead-letter topic, not the service that happens to expose it. This makes the operation
   obvious even where two consumers share a DLT topic (`transaction-events.DLT`).
3. The body is optional `{"maxRecords": n}`; the default is 100 and the maximum is 1000. The service reads the DLT
   with a temporary unique consumer group, republishes each record to the source topic and waits for the send to
   be acknowledged.
4. Every attempted record writes a `dlt_replay_audit` row in that service's database: source and DLT topic, key,
   partition, offset, authenticated admin, timestamp and `REPLAYED`/`FAILED` plus an error message. Flyway adds
   the table in the transaction (`V6`), reconciliation (`V5`) and notification (`V2`) schemas; payment already had
   it (`V2`).
5. Replay is idempotent on the business side: consumers dedupe by event id in the same transaction as the change.
6. The gateway declares `Path=/api/v1/admin/dlt/payment-events/**` and
   `Path=/api/v1/admin/dlt/transaction-events/**` before the generic `Path=/api/v1/admin/**` route, because the
   MVC gateway picks the first match. A route-definition test reads the shipped configuration and fails if the
   order changes.

## Consequences

- Recovery is attributable and consistent across services; no direct database or console access is needed.
- Two endpoints can replay `transaction-events.DLT` (payment and reconciliation). That is intentional: each owns
  its consumer group's failures, and duplicate publication is harmless because of event-id dedupe. Operators
  should use the endpoint of the service whose consumer failed.
- Replay republishes records but does not delete them from the DLT, so a second replay of the same range will
  republish again (and audit again). The consumer's dedupe table keeps the business effect once.
- The audit row is written per record with **no database transaction spanning the Kafka send**. If the audit
  insert fails after a successful publish, the request fails and the record can be replayed again later; the
  audit table is an operator log, not a transactional outbox. Wrapping the loop in one transaction was rejected:
  a failure on a later record would roll back the audit rows of records that were already republished, hiding
  successful work, and it put Kafka sends inside a DB transaction (AGENTS.md §10).
- The four implementations are intentionally separate copies. Each service owns its audit table and consumer
  identity, and `common/` may hold only event contracts, security utilities and observability configuration
  (AGENTS.md rule 3); a shared replay engine would require a new shared module and an exception to that rule.
  The duplication is the cost of keeping service boundaries and the common-module rule intact.
- Integration tests cover a successful replay and the ADMIN-only check in both new services; the gateway routing
  order is guarded by a configuration test and the stub-backend routing suite.
