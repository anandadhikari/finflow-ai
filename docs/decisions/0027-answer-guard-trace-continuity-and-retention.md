# ADR 0027 — Answer guard, trace continuity, stuck detection and outbox retention

- **Date:** 2026-12-13
- **Status:** Accepted

## Context

Four follow-ups came out of the trace inspection and the live-model evaluation:

1. `AnswerFactChecker` rejected a false statement about an absent amount, but a wrong amount (for example
   "settled at 9999.00") still reached the operator. The test harness checked grounding; production did not.
2. The outbox stored a random trace context, so the Kafka span started a new trace instead of continuing the
   request trace.
3. A transaction that never receives a payment outcome stays `PROCESSING` forever; nothing reported it, and the
   time from creation to a terminal decision was not measured.
4. `outbox_events` grows with every event the service ever wrote; nothing deleted published rows.

## Decision

1. `AnswerFactChecker` also checks every money value in the summary. The only accepted values are the expected
   amount, the settled amount and their absolute difference. A summary with any other amount is discarded and the
   deterministic fallback is returned, so Java decides what is true (rule 1).
2. `TraceProvider` reads the current trace when a row is written and stores it in the outbox row. The publisher
   starts its span as a child of that stored context, so the trace continues into the consumer. A write without an
   active trace (scheduled job, test) still gets a random context.
3. `TransactionHealthMonitor` reports stuck transactions; it does not change their state. A timeout is a business
   decision and must stay explicit. `SettlementMetrics` records the terminal latency tagged by status.
4. `OutboxRetentionJob` deletes `PUBLISHED` rows after `P7D` (configurable) and never touches `PENDING` or
   `FAILED` rows, which are still work to do.

## Consequences

- A wrong or contradictory answer costs a fallback: the operator loses the model's wording but keeps correct
  facts. This is the intended trade.
- The stored trace context is a parent that has usually ended by publish time. That is valid in tracing; the
  publisher span is a child of the request span, not a sibling.
- The monitor only observes. An alert rule on `finflow.transaction.stuck` is the next step and is not configured
  by this change.
- Retention is implemented in the Transaction Service first; the other three publishers still grow and need the
  same job.
- The number of scenarios covered by the corpus changes only through a corpus version bump, never by editing an
  old version.
