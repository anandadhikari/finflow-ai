# 0018 — Identical investigations reuse an answer for a short TTL

**Date:** 2026-12-09
**Status:** Accepted

## Context

Operators often ask the same question about the same exception more than once (a refreshed page, a colleague
repeating the investigation, a retry after a slow response). Every request previously re-embedded the query,
retrieved context and called the local model, which is the slowest and most resource-hungry part of the AI
service. Milestone 18 asks for caching keyed on `(exceptionId, question hash)` with a short TTL.

## Decision

- The key is SHA-256 of `exceptionId + "\n" + role + "\n" + trimmed question`; the question is not lower-cased,
  because two differently-cased questions can legitimately differ, and the role keeps answers with role-filtered
  sources from crossing between an admin and an operator.
- `ai_investigations` gains `question_hash` and `cached` (Flyway `V2`) plus an index on
  `(exception_id, question_hash, created_at DESC)`.
- A request reuses the latest row with the same key inside `finflow.ai.cache-ttl` (default 10 minutes) **only if
  it was not degraded**. A fallback answer is never cached, so a recovered model is asked again immediately.
- A cache hit still fetches the verified facts (authorization and freshness) and writes its own audit row with
  `cached=true`; it does not re-embed or call the model. The response carries `cached`.
- Old rows have a null hash and are never reused, which makes the migration safe on an existing audit log.

## Consequences

- Repeated questions are fast and do not spend model capacity, while every request remains auditable.
- Within the TTL, a cached summary can lag a change in the underlying exception facts; the category is taken
  from the current facts, and the TTL bounds the window. Shortening `AI_CACHE_TTL` trades cost for freshness.
- The cache is per exception, question **and retrieval role**, not per operator. Two operators with the same
  role share an answer, which is safe because they can retrieve the same documents; an admin and an operator do
  not, so an answer whose sources came from an admin-only runbook cannot be served to an operator (ADR 0019).
