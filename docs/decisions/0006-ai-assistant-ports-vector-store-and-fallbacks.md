# ADR 0006 — AI assistant: ports around Spring AI, pgvector over JDBC, validated answers

- **Date:** 2026-12-06
- **Status:** accepted
- **Applies to:** `services/ai-assistant-service`

## Context

The AI assistant answers operator questions about a reconciliation exception: *"why did this fail?"*. It must
explain, never decide (`AGENTS.md` rule 1), keep working when Ollama is down (rule 11), and never let a model
invent a number that an operator might act on.

## Decision

### 1. Spring AI sits at the edge, behind two ports

`AnswerGenerator` (`generate(systemPrompt, userPrompt) -> String`) and `TextEmbedder`
(`embed(text) -> float[]`) are the only AI dependencies of the pipeline. `OllamaAnswerGenerator` and
`OllamaTextEmbedder` implement them with `ChatClient` and `EmbeddingModel`.

Consequences: the investigation pipeline imports no Spring AI type at all, tests run the whole flow with a
deterministic embedder and a scripted chat model, and swapping providers is two classes. The cost is one
interface per capability, which is small next to being able to test the pipeline without a model server.

### 2. pgvector tables use `NamedParameterJdbcTemplate`, not JPA

`document_chunks.embedding` is a `vector(768)` column and retrieval orders by the `<=>` cosine-distance
operator. Hibernate cannot map either, and a `@Column(columnDefinition = "vector")` workaround fights schema
validation. Those three tables (`knowledge_documents`, `document_chunks`, `ai_investigations`) are therefore
accessed with explicit SQL. This is the one service where JPA is not used, and the reason is documented here
rather than silently diverging from §2 of `AGENTS.md`.

### 3. The model's answer is untrusted input

The prompt asks for `{"summary","possibleCauses","recommendedActions"}`. `InvestigationAnswerParser` accepts an
answer only when it is a JSON object with a non-blank summary and at least one cause or action; it also caps
lengths and item counts. Everything else — prose, truncated JSON, a wrong type — is discarded and the
deterministic fallback is used.

**`sources` is filled by Java from the retrieval result, never by the model**, so a citation cannot be
hallucinated. The audit row stores the verified facts (`facts` JSONB) separately from the answer, which is what
lets a reader tell database facts from model hypotheses.

### 4. Degrade, never fail, when the AI is unavailable

Retrieval and the chat call each run in a bounded pool with a hard timeout (`finflow.ai.retrieval-timeout`,
`finflow.ai.chat-timeout`). A timeout, a connection failure, an HTTP error or an unparseable answer ends in
`FallbackPlaybook`: a fact-only summary built from the stored amounts and reference, plus a fixed checklist per
match status. The response is `201` with `degraded=true` and `modelName="fallback"`.

A retrieval failure alone does **not** degrade the answer: the model still answers from the facts, with an empty
`contextBlock` and no sources. The failure that matters to the operator is the one that removes the explanation.

Exception resolution and reconciliation never call this service, so an Ollama outage cannot affect them.

### 5. Models and dimensions

- chat: `llama3.2` (local Ollama, temperature 0.1) — recorded on every investigation
- embeddings: `nomic-embed-text`, 768 dimensions
- `vector(768)` is fixed in the migration; changing the embedding model needs a new migration, because vectors
  of different dimensions are not comparable. `VectorFactory` refuses a vector of the wrong length instead of
  letting PostgreSQL fail with a cast error.

A versioned evaluation corpus and a deterministic contract/grounding harness now exist
(`docs/evaluation/README.md`, ADR 0025). They check the parser contract and the anti-hallucination guard in CI;
no live-model accuracy has been measured, and none is claimed.

### 6. Only Markdown and plain text are ingested

§8 mentions PDF ingestion, which needs a document-parsing dependency (`AGENTS.md` rule 6 requires the owner to
approve significant dependencies). Upload therefore rejects anything that is not `.md`, `.markdown` or `.txt`,
and PDF extraction is an open question rather than a half-built feature.

## Consequences

- The whole pipeline is testable without Ollama; the adapters stay thin and are covered by compilation plus the
  live check in the README.
- An operator always gets an answer, and can always tell whether a model was involved.
- Chunking is word-window based with 20-word overlap; semantic chunking is future work.
- The knowledge base is append-only by document name: re-uploading the same name is a `409`, so correcting a
  runbook means a new name.
