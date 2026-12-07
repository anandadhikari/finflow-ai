# ADR 0001: Stay on Spring Boot 3.5 and start with event contracts

- Status: Accepted
- Date: 2026-12-06

## Context

`AGENTS.md` fixes the stack at Spring Boot 3.x, Java 21, and Spring AI with Ollama. As of December 2026, Spring Boot 3.5.16 (June 2026) is the last open-source 3.5 release. Spring Boot 4 and Spring AI 2.x are current lines, and Spring AI 2.x targets Boot 4. Spring AI 1.1.8 is built against Spring Boot 3.5.15 and is the matching 1.x release for Ollama and pgvector.

The repository had no build. Milestone 1 is a Maven parent project. Generating all six services up front would violate the incremental-delivery rule, and empty service modules would look like implementations that do not exist.

## Decision

- Parent POM inherits `spring-boot-starter-parent` 3.5.16 and sets Java 21.
- Spring AI BOM 1.1.8, springdoc-openapi 2.8.17, Resilience4j BOM 2.3.0, and jjwt 0.12.6 are version-managed only. No service depends on them yet.
- The reactor contains `common/event-contracts` only: the Kafka envelope, a shared JSON mapper, and the topic names from `AGENTS.md`.
- `common/security`, `common/observability`, and the six services are added when each has real code and tests.
- Monetary values inside event payloads are JSON strings so they survive as `BigDecimal`, not floating point.

## Consequences

- AI and Boot upgrades stay on the 3.5 / Spring AI 1.1 line until `AGENTS.md` is explicitly changed.
- Spring Boot 3.5 open-source support has ended. That is an accepted portfolio constraint, not a claim of production patch coverage.
- The first service (Transaction Service) can publish events without inventing a second envelope.
