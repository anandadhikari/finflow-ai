# AI investigation endpoint under concurrency, 2026-12-17

`POST /api/v1/ai/investigations` measured through the gateway with more than one request in flight. The
2026-12-14 report (`ai-2026-12-14.md`) is a sequential latency measurement; this one shows what happens when
requests overlap.

## Method

- One host, Docker Compose (`app` and `ai` profiles), one instance of each service, one `finflow-ollama`
  container (no GPU, `size_vram: 0`).
- `llama3.2` for answers and `nomic-embed-text` for embeddings. After the code change on this date the chat call
  sends `num_predict=512` and `repeat_penalty=1.3`.
- Before each concurrency batch: Ollama was restarted, then both models were loaded with a direct warm-up call so
  no batch paid the cold-start cost. Each measured call used a different `OPEN` reconciliation exception and the
  same question ("Why did this transaction fail reconciliation?"), so no answer came from the investigation cache.
- One warm-up call through the endpoint before each batch, then the batch. All requests were started together
  with one operator token; `curl`-equivalent timing was taken in the client from request start to response body.
- 15 measured calls in total: 1 + 2 + 4 at each level and 8 at the last level.

## Result

| Concurrent calls | Answers from `llama3.2` | Deterministic fallbacks | Wall time | One model answer | Fastest fallback |
|---|---|---|---|---|---|
| 1 | 1 | 0 | 15.09 s | 15.09 s | — |
| 2 | 1 | 1 | 20.11 s | 14.82 s | 20.11 s |
| 4 | 1 | 3 | 20.19 s | 15.75 s | 20.16 s |
| 8 | 1 | 7 | 20.24 s | 15.11 s | 20.15 s |

- Every call returned `HTTP 201` with one source; 0 client errors, 0 HTTP errors, 0 cache hits.
- Each batch had exactly one model answer. The other calls reached the 20 s chat timeout
  (`AI_CHAT_TIMEOUT`) and got the deterministic fallback with the verified facts.
- The endpoint stayed near 20.1–20.3 s wall time at every level: the chat timeout bounds a degraded answer, so a
  concurrent caller does not wait longer than about 20 s.

## What it means

One Ollama instance with this model handles one generation at a time on this host. The next request waits in
Ollama's queue; when the wait pushes the call past 20 s, the service returns the fallback instead of an error or
a partial answer (rule 11). The fallback is a fast, deterministic answer with the recorded facts, not a failed
request. This is a latency/fallback result for one instance, not a throughput claim for a scaled deployment.

Observed during the run: after a timed-out request, Ollama kept generating the abandoned work. A batch of 8 that
timed out left the server busy long enough that the next single call also timed out at 20 s until Ollama was
restarted (or its queue drained). Any capacity plan for this endpoint must account for that queue as well as
the timeout.

## Limits

- One host, one Ollama container, no GPU. The numbers are not a throughput or scale claim.
- 15 measured calls across four concurrency levels: enough to show the boundary on this host, not enough for a
  p95 or p99 estimate.
- The knowledge base held one document (13 chunks), so retrieval was constant across calls.
- The 8-way batch is the largest tested level; higher concurrency was not measured.
- Answer quality is a separate question; see `docs/evaluation/README.md`.
