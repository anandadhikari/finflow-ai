# ADR 0008 — Redis rate limiting and a circuit breaker around the payment adapter

- **Date:** 2026-12-06
- **Status:** accepted
- **Applies to:** `services/api-gateway`, `services/payment-service`, `docker-compose.yml`

## Context

`AGENTS.md` §2 puts Redis and Resilience4j in the fixed stack, §4 lists "Circuit Breaker — external payment
adapter", and §11 requires rate limiting at the gateway. §3.2 is explicit about Redis's role: caching and
short-lived coordination only, never a source of truth.

Three things needed a decision before writing code:

1. What the gateway's rate limit counts, where the counter lives, and what happens when Redis is down.
2. Whether Redis should also cache financial reads (transactions, exceptions), which is the obvious "caching"
   use and the usual temptation in a portfolio project.
3. Where the circuit breaker goes and how an open circuit is reported, given that the event-driven path relies
   on exceptions reaching the Kafka error handler.

## Decision

**Rate limiting is a fixed one-minute window per caller, counted in Redis.**
`RateLimitFilter` runs after the security filter chain, so the caller is the authenticated subject where there
is one and the remote address for anonymous traffic such as the token endpoint. The counter is one Lua script
(`INCR` + `PEXPIRE` on the first hit), so a crash between the two calls cannot leave a counter without a TTL and
lock a caller out forever. Health and API documentation endpoints are excluded. A rejected request returns `429`
with the API's single error shape and `Retry-After: 60`.

**Redis failure fails open.** Losing Redis must not stop operators from signing in or reading data. The counter
logs a warning and reports "not counted", and the gateway serves the request. Rate limiting is protective, not
authoritative; the cost is a minute of unenforced limits during an outage.

**Financial reads are not cached.** A stale transaction status, payment status or exception queue is worse than
an extra indexed query, and invalidation would couple every write path to Redis for a latency win that has never
been measured. Redis therefore holds coordination state only (today the rate-limit window). §9 already treats the
database as the source of truth; the cache would add a second place where "what is the state" could be answered
wrongly. If a cache is added later, it will be for a read that is expensive and tolerant of staleness, with an
ADR of its own.

**A Resilience4j circuit breaker guards the payment gateway adapter.** `PaymentGatewayClient` is the only path
from the service to `SimulatedPaymentGateway`; it wraps the call in a count-based circuit (20 calls, at least 10
of them, 50% failure rate, 15 s open, 10 probes to close — see the revision at the end of this ADR).

- While the circuit is **closed**, exceptions are rethrown unchanged. A `GatewayTimeoutException` must still
  reach the Kafka error handler so the record is retried with a bounded backoff, and the REST path must still
  record a `GATEWAY_TIMEOUT` attempt. A fallback method on the adapter would have silently swallowed both.
- While the circuit is **open**, the client throws `GatewayUnavailableException`. The gateway was *not* called, so
  nothing may be settled: the payment stays `PENDING`, no attempt is recorded, and no `PaymentFailed` event is
  published. The event-driven path lets the Kafka error handler retry the record; the REST path answers `503` so
  the caller can retry later. An infrastructure failure is never converted into a financial outcome.

**A transient failure advances the attempt number.** A retry that replays the attempt which just timed out can
only time out again, so `PaymentStateWriter.recordTransientFailure` records the failed attempt row, keeps the
payment `PENDING`, and increments `attempt_number` (bounded by `max-attempts`) before the exception propagates.
The Kafka retry then charges a genuinely new attempt, which is what makes the bounded retry able to succeed.

## Consequences

- The programs handling the two sides differ on purpose: the event path never settles on a transient failure
  (it retries, then dead-letters with the payment `PENDING`), while a REST timeout still records
  `GATEWAY_TIMEOUT` on the payment and offers the retry endpoint, because a synchronous caller needs an answer
  and already holds the payment id.
- A payment parked `PENDING` after the dead-letter **is recoverable through the API**: `POST
  /api/v1/payments/{id}/retry` charges it again on a new attempt. That retry is an operator decision, so it is
  not bounded by the attempt budget the automatic path already spent — otherwise the budget would also block the
  only way out. A `FAILED` payment stays bounded by the budget as before, and a `SUCCEEDED` payment answers `409`.
  The automatic path keeps its bound, so nothing turns into an unbounded retry loop on its own.
- An operator retry of a `PENDING` payment can race the consumer's own attempt. `@Version` makes one of the two
  updates lose with `409`/an optimistic-lock conflict, and the gateway idempotency key includes the attempt
  number, so a replayed attempt is not charged twice by a gateway that honours idempotency keys. The simulator
  is stateless, so this is a reasoning argument, not something the tests can prove end to end.
- DLT replay for the *other* consumers is still manual tooling: only the payment recovery above has an endpoint.
- Open circuits cost a bounded amount of work instead of a false failure: the record retries (2 s, 2 attempts)
  and then lands in `transaction-events.DLT`, which is shorter than the 15 s open window — so a sustained outage
  parks the event with the payment pending rather than losing it.
- The rate-limit window is shared by all gateway instances because it lives in Redis; no per-instance drift.
- Authenticated callers are limited per subject, so one noisy operator cannot exhaust another's budget; anonymous
  traffic is limited per address, which is best-effort behind a proxy.
- Half-open probes give the circuit a way back. Metrics and health surfacing for both the limiter and the breaker
  belong to the observability milestone; this ADR only fixes behaviour.
- The payment service now depends on `resilience4j-spring-boot3`; the registry is configured from
  `application.yml`, so the thresholds are tunable per environment.
- Not covered here: retry with backoff inside the process (Kafka's bounded retry already owns that), bulkheads,
  and rate limiting for anything other than the gateway.

## Revision — 2026-12-06, after the load test

The behaviour above was wrong under sustained load, and the load test (`docs/performance/load-test-2026-12-06.md`)
showed it with numbers: of 1,779 transactions created during a two-minute run, 187 settled. 1,551 payments were
recorded `FAILED` with `GATEWAY_UNAVAILABLE`. Two causes, both now fixed:

1. **A retry replayed attempt 1.** The simulator times out ~10% of references on their first attempt. The Kafka
   retry re-entered the gateway with the same `attempt_number = 1`, and attempt 1 always times out with that
   reference, so those payments could never succeed: after the bounded retries they dead-lettered and stayed
   `PENDING`. The failure rate on the circuit was therefore not 10% but roughly 30% (every attempt of a timed-out
   reference counts), and `attempt_number` never advanced, so the "retry with backoff" feature could not work at
   all on the event path.
2. **An open circuit settled payments as `FAILED`.** Once the circuit opened, every new payment was recorded as
   declined `GATEWAY_UNAVAILABLE` and published `PaymentFailed`, so the breaker — a local decision about a
   local dependency — changed the financial truth of thousands of transactions.

What changed:

- `GatewayUnavailableException` replaces the synthetic declined result. It carries no gateway answer, so callers
  must retry rather than settle; `GlobalExceptionHandler` maps it to `503`.
- `PaymentProcessor.chargeForEvent` records the timed-out attempt, advances the attempt number and **retries inside
the same delivery** until the answer is definitive or `max-attempts` is spent. A new integration test
  (`PaymentTransientFailureIntegrationTest`) proves a payment that times out on every first attempt now settles
  `SUCCEEDED` on attempt 2 with both attempts audited and no `PaymentFailed` event.
- Retrying inside the delivery, rather than handing every timeout to the Kafka error handler, is a throughput
  requirement: the in-place `FixedBackOff` of 2 s parks the partition thread, and with one thread for three
  partitions a 10% timeout rate costs more than the arrival rate. Measured before the change: lag 2,045 and
  growing, payments created at ~6/s; after it, lag 0 and every transaction settled. Kafka's retry and the DLT
  still own the cases that escape (budget spent, circuit open).
- Thresholds widened from 10/5/50%/10 s/2 probes to 20/10/50%/15 s/10 probes: the 10% first-attempt timeout
  baseline is below the breaker's concern, while a dead gateway still opens it after 10 straight failures.

What deliberately did **not** change: a REST timeout still records `GATEWAY_TIMEOUT` and returns the payment with
the retry endpoint, because a synchronous caller needs an outcome and the retry path is already tested end to end.

## Alternatives considered

- **Spring Cloud Gateway's `RequestRateLimiter`** — would replace the servlet stack with a reactive gateway. The
  gateway is a small servlet service today; a whole different runtime for one filter is not worth it, and routing
  is still a later milestone.
- **In-memory counters** — no shared limit across instances and no expiry discipline. Redis was already in the
  stack for exactly this kind of short-lived state.
- **`@CircuitBreaker` with a fallback method on the adapter** — simplest to annotate, but it converts every
  failure (not only an open circuit) into the fallback, which would have broken the Kafka retry semantics the
  payment service depends on. The programmatic client keeps those two cases separate.
- **Settling a payment `FAILED` when the circuit is open** (the original behaviour) — rejected after the load
  test: it turns a local, temporary dependency problem into a permanent financial outcome and cannot be undone
  by a later retry.
- **Only tuning the thresholds** — would have hidden the symptom while leaving the replay bug in place: the
  timed-out attempts would still have dead-lettered with the payment stuck `PENDING`, and the breaker would still
  have converted its open state into failed payments.
- **Redis cache for `GET /transactions/{id}`** — rejected for the reason above: financial state stays read from
  its owner, and there is no measured latency problem to solve yet.
