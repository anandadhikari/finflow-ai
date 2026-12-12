# 0017 — Event contracts are guarded by checked-in wire fixtures

**Date:** 2026-12-09
**Status:** Accepted

## Context

Every service shares `common/event-contracts`, so a payload rename or type change compiles everywhere and can
still break a consumer that reads an event produced before the deploy. Milestone 18 asks for consumer-driven
contract tests; a Pact broker would add a dependency and infrastructure that this local-first project does not
need for events defined in one shared module.

## Decision

Each published event has a complete `DomainEvent` envelope fixture under
`common/event-contracts/src/test/resources/contracts/`. `EventContractSchemaTest`:

- parses the fixture with the canonical `DomainEventMapper`;
- binds the payload to the record the consumer uses;
- serializes the payload again and requires the JSON trees to be identical, so a renamed, added or removed
  payload field fails;
- fails when an `EventTypes` constant has no fixture, so a new event cannot ship without a wire example;
- rejects an unknown envelope field.

## Consequences

- A contract change is a deliberate two-part edit: the record and its fixture. The fixture doubles as
  documentation of what is on the topic.
- The test protects the wire shape, not consumer business behaviour; consumer idempotency and retries remain
  covered by the service integration tests.
- No Pact broker, no extra dependency, and the suite runs in the normal `mvn test`.
