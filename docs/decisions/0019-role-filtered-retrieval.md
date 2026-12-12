# 0019 — Retrieval is filtered by the caller's role

**Date:** 2026-12-09
**Status:** Accepted

## Context

`AGENTS.md` §8 and §11 require role-based access to retrieved information. Every operator previously saw every
runbook excerpt, including material intended for administrators. Filtering in Java after retrieval would still
rank and load restricted chunks, and a new caller could forget to filter at all.

## Decision

- `knowledge_document_roles` (Flyway `V3`) stores the roles allowed to retrieve a document, with a foreign key to
  `knowledge_documents`, a primary key of `(document_id, role)` and a check limiting roles to `OPERATOR`/`ADMIN`.
  Existing documents are backfilled as visible to both human roles.
- Upload accepts an optional `roles` form field (comma-separated `OPERATOR`/`ADMIN`, default both). Unknown or
  empty role sets are rejected with `400`; the upload response echoes `allowedRoles`.
- The embedding query joins the role table with `r.role = :role`, so restricted chunks are never ranked or
  returned. `KnowledgeSearchService` has no role-less retrieval overload, and the investigation pipeline passes
  the authenticated caller's role into the same method.
- The caller's role comes from the JWT authorities (`ROLE_ADMIN` wins; otherwise `OPERATOR`). ADMIN does not
  implicitly see OPERATOR-only documents; the allowed set is explicit per document.

## Consequences

- An operator's `/api/v1/ai/knowledge/search` and investigation `sources` cannot contain an admin-only runbook.
- Documents ingested before the migration stay visible to both roles, so the change does not hide existing
  documentation.
- The document's role set is fixed at upload; changing it needs a new endpoint or a migration, which is not
  implemented. The investigation cache (ADR 0018) includes the retrieval role in its key, so an answer whose
  sources were retrieved for an admin is never reused for an operator.
