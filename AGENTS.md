# AGENTS.md — FinFlow AI

> Single source of truth for any AI coding agent (Claude Code, Codex, Cursor, Copilot, etc.) working on this repository.
> Read this file fully before writing code. If this file conflicts with a chat instruction from the owner, the owner wins — then update this file.

---

## 0. Quick Context

| Item | Value |
|---|---|
| Project | **FinFlow AI** — Intelligent Transaction Processing & Reconciliation Platform |
| Repo name | `finflow-ai` (monorepo) |
| Owner profile | Java backend developer targeting Senior Java Backend / SDE-2 roles (15–20 LPA target) |
| Owner experience | Java backend, Kafka, SQL, batch processing |
| Dev environment | Windows 11, IntelliJ IDEA, Docker Desktop, Minikube or Kind |
| Purpose | Portfolio-grade flagship project that proves system-design ability, not just REST APIs |
| Build duration | 6 weeks (see Section 14) |

**One-line description:** An event-driven fintech backend that processes payments asynchronously, reconciles settlements against internal transactions, handles failures reliably, and uses a local LLM + RAG to help operations staff investigate exceptions.

---

## 1. Non-Negotiable Rules

These apply to every task. Violating them is a bug.

1. **AI never owns financial truth.** Deterministic Java code decides transaction status, amounts, and reconciliation results. The LLM only explains/assists. It must never create, update, or delete financial records or change a transaction's status.
2. **Each service owns its own database/schema.** Never query or write another service's tables. Cross-service data flows through Kafka events or service APIs.
3. **No business logic in `common/`.** Shared modules contain only event contracts, security utilities, and observability config.
4. **Every Kafka consumer is idempotent.** Duplicate events must not cause duplicate business effects.
5. **No dual writes.** DB update + event publish must go through the transactional outbox.
6. **Use only the stack in Section 2.** Do not add technologies to "look impressive." Ask before adding any dependency of significance.
7. **Money is `BigDecimal` / `NUMERIC(19,2)`.** Never `double` or `float`.
8. **Schema changes only via Flyway migrations.** Never rely on `ddl-auto=update/create`.
9. **No invented numbers.** Never fabricate benchmarks, test coverage, or metrics in code, docs, README, or resume text. Only record measured results.
10. **Never log secrets, JWTs, or full PII.** Secrets come from env vars / Kubernetes Secrets.
11. **Core flow must survive LLM failure.** If Ollama is down, transaction processing and reconciliation continue unaffected.
12. **Work incrementally.** One service / one feature slice at a time. Services must run independently before Kubernetes work begins.

---

## 2. Technology Stack (fixed)

| Layer | Technology |
|---|---|
| Language | Java 21 |
| Framework | Spring Boot 3.x |
| Architecture | Microservices, event-driven |
| Build | Maven multi-module (parent POM) |
| API | REST, OpenAPI (springdoc), versioned `/api/v1/...` |
| Messaging | Apache Kafka |
| Database | PostgreSQL (one schema/DB per service) |
| Migrations | Flyway |
| ORM | Spring Data JPA + Hibernate |
| Cache / short-lived coordination | Redis |
| Security | Spring Security + JWT |
| AI integration | Spring AI |
| LLM | Ollama (local model) |
| RAG | Embeddings + **pgvector** (no separate vector DB) |
| Resilience | Resilience4j |
| Testing | JUnit 5, Mockito, Testcontainers |
| Containers | Docker, Docker Compose |
| Orchestration | Kubernetes (Minikube / Kind) |
| Monitoring | Prometheus, Grafana |
| Tracing | OpenTelemetry |
| CI/CD | GitHub Actions |
| Load testing | k6 or JMeter |

---

## 3. System Architecture

### 3.1 Core flow

```
Client / Payment Simulator
        │  REST
        ▼
API Gateway  (JWT · rate limiting · routing)
        │
        ▼
Transaction Service  (validation · idempotency · outbox)
        │  Kafka
        ▼
Payment Service  (simulated gateway · retries)
        │  Kafka
        ├──► Reconciliation Service  (settlement matching · exceptions)
        ├──► Notification Service    (alerts · webhooks · retries)
        └──► AI Assistant Service    (RAG · LLM · exception investigation)

Infrastructure: PostgreSQL + pgvector · Redis · Kafka · Ollama
```

### 3.2 Services (six deployables)

| Service | Responsibilities | Datastore |
|---|---|---|
| `api-gateway` | Authentication, routing, rate limiting | none |
| `transaction-service` | Create transactions, idempotency, status, outbox | PostgreSQL |
| `payment-service` | Simulated gateway, payment lifecycle, attempts, retry | PostgreSQL |
| `reconciliation-service` | Settlement ingestion, matching, exception management | PostgreSQL |
| `notification-service` | Webhooks, simulated email, retries | PostgreSQL |
| `ai-assistant-service` | RAG, LLM, transaction investigation | PostgreSQL + pgvector |

Redis is shared infrastructure for caching and short-lived idempotency coordination only. It is never the source of truth.

### 3.3 Kafka topics

- `transaction-events`
- `payment-events`
- `settlement-events`
- `reconciliation-events`
- `notification-events`
- Retry topics (bounded attempts) and dead-letter topics (`*.DLT`) per consumer group

Every event carries a **unique event ID**, event type, aggregate ID, timestamp, and trace context. Event schemas live in `common/event-contracts`.

### 3.4 Transaction lifecycle

```
CREATED → PROCESSING → SUCCESS | FAILED
```

On payment failure: do **not** roll back the distributed system. Publish a failure event, update transaction state, and trigger compensation or retry (Saga, choreography style).

---

## 4. Required Engineering Patterns

| Pattern | Location |
|---|---|
| Transactional Outbox | Transaction Service (and any service publishing events) |
| Idempotent Consumer | Every Kafka consumer (dedupe by event ID) |
| Saga | Transaction + Payment workflow |
| Dead Letter Queue | All Kafka consumers |
| Retry with backoff (bounded) | Payment + Notification |
| Circuit Breaker | External payment adapter |
| Optimistic Locking (`@Version`) | Transaction updates |
| Distributed tracing | All cross-service calls and Kafka messages |

### Kafka reliability checklist
- Outbox table in PostgreSQL, written in the same local transaction as the state change.
- Background publisher polls `PENDING` outbox rows, publishes, marks `PUBLISHED`, retries on failure.
- Unique event IDs; consumers keep a processed-event record.
- Retry topics with bounded attempts → then DLT.
- Manual DLT replay is authorized and audit-logged.

### Key interview answer (design must support this)
*"Transaction saved in PostgreSQL but Kafka is unavailable?"* → The outbox row is committed atomically with the transaction. The publisher retries until Kafka recovers. Consumer idempotency prevents duplicate business effects when events are delivered more than once.

---

## 5. Database Design

Use PostgreSQL. Migrations via Flyway in `src/main/resources/db/migration/` of each service.

### 5.1 Transaction Service

**`transactions`**

| Column | Type | Notes |
|---|---|---|
| id | UUID | PK |
| transaction_ref | VARCHAR(50) | Business reference, **unique** |
| customer_id | UUID | |
| amount | NUMERIC(19,2) | **CHECK > 0** |
| currency | VARCHAR(3) | INR, USD, … |
| status | VARCHAR(30) | CREATED / PROCESSING / SUCCESS / FAILED (plus cancel states as designed) |
| payment_method | VARCHAR(30) | UPI, CARD, … |
| idempotency_key | VARCHAR(100) | Unique within merchant/customer scope |
| created_at | TIMESTAMP | |
| updated_at | TIMESTAMP | |
| version | BIGINT | `@Version` optimistic lock |

**`outbox_events`**: `id UUID`, `aggregate_id UUID`, `event_type VARCHAR(100)`, `payload JSONB`, `status VARCHAR(20)`, `created_at`, `published_at`.

### 5.2 Payment Service
- **`payments`**: id, transaction_id, gateway_reference, amount, status, failure_code, failure_reason, attempt_number, created_at, updated_at
- **`payment_attempts`**: id, payment_id, attempt_number, request_payload, response_payload, status, created_at

### 5.3 Reconciliation Service
- **`settlement_batches`**: id, batch_reference, source, business_date, total_records, matched_records, unmatched_records, status, created_at
- **`settlement_records`**: id, batch_id, external_reference, transaction_reference, amount, currency, settlement_status, created_at
- **`reconciliation_results`**: id, settlement_record_id, transaction_reference, match_status, mismatch_reason, expected_amount, actual_amount, created_at
- **`reconciliation_exceptions`**: id, reconciliation_result_id, severity, category, status, assigned_to, resolution_notes, created_at, resolved_at
- **`reconciliation_exception_reopen_audit`**: id, exception_id, previous_status, reason, reopened_by, reopened_at (Flyway `V7`, ADR 0026)

### 5.4 AI Assistant Service
- **`knowledge_documents`**: id, document_name, document_type, content, created_at
- **`document_chunks`**: id, document_id, chunk_content, embedding (pgvector), metadata (JSONB)
- **`ai_investigations`**: id, exception_id, question, retrieved_context, ai_response, model_name, created_at

### 5.5 Indexes (add based on real query patterns; keep `EXPLAIN ANALYZE` examples in `docs/database/`)

```sql
CREATE INDEX idx_transactions_status_created ON transactions(status, created_at DESC);
CREATE INDEX idx_transactions_customer ON transactions(customer_id, created_at DESC);
CREATE INDEX idx_payments_transaction ON payments(transaction_id);
CREATE INDEX idx_settlement_external_ref ON settlement_records(external_reference);
CREATE INDEX idx_exceptions_status_severity ON reconciliation_exceptions(status, severity);
CREATE INDEX idx_outbox_unpublished ON outbox_events(created_at) WHERE status = 'PENDING';
```

---

## 6. REST API Contract

All endpoints are versioned under `/api/v1`. Document with OpenAPI.

### Transaction
| Method | Endpoint | Purpose |
|---|---|---|
| POST | `/api/v1/transactions` | Create (requires `Idempotency-Key` header) |
| GET | `/api/v1/transactions/{id}` | Get transaction |
| GET | `/api/v1/transactions` | Search (paginated, filtered) |
| GET | `/api/v1/transactions/{id}/events` | Event history |
| POST | `/api/v1/transactions/{id}/cancel` | Request cancellation |

Sample create body:
```json
{ "customerId": "3f6b1c2e-8a4d-4f6a-9c1e-2b7d5a0e9c31", "amount": 2500.00, "currency": "INR", "paymentMethod": "UPI" }
```

### Payment
| Method | Endpoint | Purpose |
|---|---|---|
| POST | `/api/v1/payments/process` | Initiate payment |
| GET | `/api/v1/payments/{id}` | Payment status |
| POST | `/api/v1/payments/{id}/retry` | Retry eligible payment |
| POST | `/api/v1/payments/webhooks` | Simulated gateway callback |

### Reconciliation
| Method | Endpoint | Purpose |
|---|---|---|
| POST | `/api/v1/settlements/upload` | Upload settlement CSV |
| POST | `/api/v1/reconciliation/run` | Start reconciliation |
| GET | `/api/v1/reconciliation/batches/{id}` | Batch results |
| GET | `/api/v1/reconciliation/exceptions` | List exceptions |
| PATCH | `/api/v1/reconciliation/exceptions/{id}` | Resolve exception |
| PATCH | `/api/v1/reconciliation/exceptions/{id}/assignment` | Assign an open exception |
| PATCH | `/api/v1/reconciliation/exceptions/{id}/ignore` | Close an open exception as `IGNORED` |
| PATCH | `/api/v1/reconciliation/exceptions/{id}/reopen` | Reopen a closed exception, audited |

### AI
| Method | Endpoint | Purpose |
|---|---|---|
| POST | `/api/v1/ai/investigations` | Investigate exception |
| POST | `/api/v1/ai/knowledge/upload` | Upload runbook/document |
| POST | `/api/v1/ai/knowledge/search` | Search knowledge base |
| GET | `/api/v1/ai/investigations/{id}` | Get investigation result |

Sample AI request:
```json
{ "exceptionId": "exception-123", "question": "Why did this transaction fail reconciliation?" }
```

Required AI response shape:
```json
{
  "exceptionId": "exception-123",
  "category": "AMOUNT_MISMATCH",
  "summary": "The settlement amount differs from the internal transaction amount.",
  "possibleCauses": ["Settlement adjustment", "Incorrect gateway record"],
  "recommendedActions": ["Verify gateway settlement report", "Review transaction audit history"],
  "sources": ["payment-reconciliation-runbook.pdf"]
}
```

The AI response **must** include retrieved sources and clearly separate **verified transaction facts** (from Java/DB) from **possible explanations** (from LLM).

---

## 7. Reconciliation Logic (deterministic)

The engine ingests settlement CSVs, matches each record to an internal transaction, and records a result. It must detect at minimum:

- **Amount mismatch** — settlement amount ≠ internal amount
- **Missing record** — in gateway/settlement but not internal (or vice versa)
- **Reference mismatch**
- **Duplicate entries**
- **Stuck/pending transactions**

Each non-matching result creates a `reconciliation_exception` with severity and category. Processing is batch-oriented, paginated, and idempotent (re-running a batch must not duplicate results or exceptions).

---

## 8. AI / RAG Design

AI is the differentiator, **not** the core. Build it after the Java/Kafka/reconciliation foundation works.

### Hybrid investigation pipeline
1. **Java** fetches actual transaction/exception facts (status, amounts, history) — authorized per user role.
2. **RAG** retrieves relevant operational documentation (runbooks, troubleshooting guides).
3. **LLM** (Ollama via Spring AI) generates a human-readable explanation from the combined context.
4. **Java validates** the response structure before returning it. Invalid output → fallback response.

### Ingestion pipeline
Upload (PDF/Markdown) → extract text → chunk → embed (local embedding model) → store in pgvector → Top-K retrieval with metadata filtering at query time.

### Required AI engineering features
- Prompt templates (versioned, stored in resources)
- Context window management
- Top-K vector retrieval + metadata filtering
- Source attribution in every answer
- Hallucination safeguards (answer only from provided context; say "unknown" otherwise)
- Timeouts and fallbacks (LLM down ⇒ graceful degraded response; core flow unaffected)
- Audit log of every AI request/response (`ai_investigations`)
- Role-based access to retrieved information

### Example operator questions to support
- Why is transaction TXN-1001 stuck in pending?
- Why did reconciliation fail for this batch?
- Show similar historical payment failures.
- What is the recommended procedure for an amount mismatch?
- Summarize all high-priority unresolved exceptions.
- Which payment failure category increased this week?

---

## 9. Repository Structure

```
finflow-ai/
├── services/
│   ├── api-gateway/
│   ├── transaction-service/
│   │   ├── src/main/java/com/finflow/transaction/
│   │   │   ├── controller/  service/  repository/  entity/  dto/
│   │   │   ├── mapper/  event/  outbox/  config/  exception/
│   │   └── src/main/resources/db/migration/
│   ├── payment-service/
│   ├── reconciliation-service/
│   ├── notification-service/
│   └── ai-assistant-service/
├── common/
│   ├── event-contracts/
│   ├── security/
│   └── observability/
├── infrastructure/
│   ├── docker/  kafka/  postgres/  redis/
│   └── kubernetes/  (namespace.yaml, deployments/, services/, configmaps/, secrets/, ingress/)
├── docs/
│   ├── architecture/  api/  database/  decisions/  diagrams/
├── scripts/
│   ├── seed-data/  load-testing/  settlement-generator/
├── .github/workflows/  (build.yml, test.yml, docker-publish.yml)
├── docker-compose.yml
├── pom.xml
├── AGENTS.md
├── README.md
└── LICENSE
```

Base package convention: `com.finflow.<service>` (e.g. `com.finflow.transaction`, `com.finflow.payment`).

---

## 10. Coding Conventions

- **Layering:** controller → service → repository. Controllers contain no business logic. Entities are never returned directly from APIs — use DTOs + mappers.
- **Validation:** Bean Validation on DTOs; consistent error response format via a global `@RestControllerAdvice`.
- **Transactions:** `@Transactional` on service methods only; keep transactions short; never call Kafka inside a DB transaction (use outbox).
- **Pagination:** All list/search endpoints are paginated.
- **JPA:** Watch N+1 queries; prefer fetch joins / projections; `@Version` on concurrently updated aggregates.
- **Config:** Externalized via `application.yml` + env vars; profiles `local`, `docker`, `k8s`.
- **Logging:** Structured, with trace/correlation ID; no secrets/PII.
- **Errors:** Domain-specific exceptions mapped to proper HTTP status codes.
- **Naming:** Java standard (PascalCase classes, camelCase members); DB snake_case; topics kebab-case.
- **Dependencies:** Keep service POMs minimal; pin versions in parent POM `dependencyManagement`.
- **Docs-as-you-go:** Non-trivial design choices get an ADR in `docs/decisions/`.

---

## 11. Security

- JWT authentication enforced at the gateway; services validate tokens/roles via the shared `common/security` module.
- Role-based authorization (e.g., `OPERATOR`, `ADMIN`, `SERVICE`); AI endpoints and retrieved data are role-restricted.
- DLT replay and exception resolution require authorization and are audit-logged.
- Rate limiting at the gateway.
- Secrets via env vars locally, Kubernetes Secrets in cluster. Never commit secrets.

---

## 12. Testing Strategy

Test failure behavior, not just happy paths. Use JUnit 5, Mockito, and **Testcontainers** (PostgreSQL, Kafka, Redis) for integration tests.

| Scenario | Expected behavior |
|---|---|
| Duplicate transaction request | Same result, no duplicate processing |
| Kafka consumer crashes | Event processed after recovery |
| Payment gateway timeout | Retry with bounded backoff, as a **new** attempt; the payment is never failed for it |
| Duplicate Kafka event | Consumer ignores duplicate |
| Incorrect settlement amount | Exception created |
| PostgreSQL unavailable | Service fails gracefully |
| LLM unavailable | Core transaction processing continues |
| Unauthorized AI request | Access denied (403) |
| Concurrent transaction update | Optimistic locking resolves conflict |
| Kafka down at commit time | Outbox row persists; published after recovery |

### Performance testing (k6 / JMeter)
Measure: throughput (RPS), p50/p95/p99 latency, Kafka consumer lag, DB query performance, reconciliation throughput, failure/retry rates. **Record only real, measured results** in `docs/` and README.

---

## 13. Deployment

### Local (build first)
Docker Compose runs: six Spring Boot services, Kafka, PostgreSQL, Redis, Ollama, Prometheus, Grafana.

### Kubernetes (after services work independently)
Minikube or Kind on Windows 11.

| Component | Resource |
|---|---|
| Each Spring Boot service | Deployment + Service |
| Kafka | StatefulSet or local operator |
| PostgreSQL | StatefulSet |
| Redis | Deployment |
| API Gateway | Deployment + Ingress |
| Config | ConfigMap |
| Credentials | Secret |
| Health | Readiness + liveness probes |

Also: resource requests/limits, HPA, rolling updates, persistent volumes, graceful shutdown.

### CI/CD
GitHub Actions: `build.yml`, `test.yml`, `docker-publish.yml`.

### Observability
Prometheus metrics (Spring Actuator/Micrometer), Grafana dashboards, OpenTelemetry tracing across services and Kafka.

---

## 14. Implementation Roadmap (6 weeks)

> Get Weeks 1–3 solid before investing heavily in AI.

| Week | Focus | Deliverable |
|---|---|---|
| 1 | Foundation: Maven multi-module, Java 21, Spring Boot, Transaction Service, PostgreSQL + Flyway, JWT, JUnit tests | Working transaction APIs |
| 2 | Kafka, event publishing, transactional outbox, Payment Service, idempotent consumers, retry + DLQ | Async payment processing |
| 3 | Settlement CSV ingestion, matching, amount/reference mismatch detection, batch processing, exception management, pagination/filtering | Working reconciliation engine |
| 4 | Spring AI, Ollama, embeddings, pgvector, document ingestion, RAG retrieval, AI investigation endpoints | AI-powered exception investigation |
| 5 | Redis, Resilience4j, OpenTelemetry, Prometheus/Grafana, Testcontainers integration tests, failure/recovery tests | Production-style reliability |
| 6 | Dockerize all services, Compose, Minikube/Kind, GitHub Actions, load tests, architecture docs, demo recording | Portfolio-ready project |

---

## 15. Progress Tracker

> **Agents:** update this checklist when a milestone is *implemented and tested*. Do not tick items that are only partially done.

**Milestones (15 / 15)**

- [x] 1. Create GitHub repository and Maven parent project
      Local parent POM and `common/event-contracts` build and test. Remote `origin` is
      `https://github.com/anandadhikari/finflow-ai.git` on branch `main`; pushed and up to date.
- [x] 2. Implement Transaction Service and PostgreSQL schema
      `services/transaction-service`: idempotent create, get, paginated search, cancel, event history, one
      error shape for every failure, Flyway `transactions` migration. Covered by unit tests and
      Testcontainers API tests against PostgreSQL 16 (migration applied, `ddl-auto=validate` accepted the
      entity mapping). Kafka/outbox wiring arrived with milestones 3-4.
- [x] 3. Implement Payment Service and Kafka integration
      `services/payment-service`: consumes `transaction-events` in group `payment-service`, deterministic
      simulated gateway, `payments` + `payment_attempts` schema, bounded retries into `transaction-events.DLT`,
      REST process/get/retry/webhook. Publishes `PaymentInitiated`/`PaymentSucceeded`/`PaymentFailed` through
      its own outbox so the Transaction Service can drive the saga. `mvn clean verify` green with a gateway
      unit test and Testcontainers tests against PostgreSQL 16 + Kafka.
- [x] 4. Implement transactional outbox and idempotent consumers
      Both services write `outbox_events` in the same local transaction as the state change
      (`Propagation.MANDATORY` enforces it), a scheduled publisher takes `FOR UPDATE SKIP LOCKED` batches and
      retries `PENDING` rows, the outbox row id is the event id, and `processed_events` dedupe is committed
      with the business change. Bounded retries (2 s, 3 attempts) then `<topic>.DLT`; malformed JSON is not
      retried. `GET /api/v1/transactions/{id}/events` now serves the outbox history. See ADR 0003.
- [x] 5. Build settlement ingestion and reconciliation engine
      `services/reconciliation-service`: strict CSV ingestion (`POST /api/v1/settlements/upload`, all-or-nothing,
      idempotent by `source | business_date | sha256(file)`), a deterministic `SettlementMatcher` covering
      amount/currency mismatch, missing internal transaction, missing settlement record, duplicate reference,
      pending transaction and pending settlement, `POST /api/v1/reconciliation/run` and
      `GET /api/v1/reconciliation/batches/{id}`. Matching runs against `internal_transactions`, an event-fed
      projection of `transaction-events`, never another service's schema. Results and exceptions are written in
      the transaction that completes the batch and protected by unique indexes, so re-running cannot duplicate
      them. Covered by matcher and parser unit tests plus Testcontainers tests against PostgreSQL 16 + Kafka.
- [x] 6. Implement exception management APIs
      `GET /api/v1/reconciliation/exceptions` pages the work queue newest first with optional `status`,
      `severity`, `category` and `batchId` filters; `PATCH /api/v1/reconciliation/exceptions/{id}` resolves an
      `OPEN` exception once, recording `resolution_notes`, `resolved_by` and `resolved_at`. A second resolution
      is `409`, and `@Version` makes two concurrent resolutions conflict instead of overwriting. The operator
      is read from `X-Operator-Id` until JWT arrives (ADR 0005). Flyway `V2` adds `resolved_by`, `version` and
      a list index. Covered by a Testcontainers test over the full flow and its failure paths.
- [x] 7. Integrate Spring AI, Ollama and pgvector
      `services/ai-assistant-service`: runbook ingestion (Markdown/text, word-window chunking with overlap,
      `nomic-embed-text` embeddings into `vector(768)` with an HNSW cosine index), similarity search, and
      `POST /api/v1/ai/investigations` — verified facts loaded from the reconciliation API, RAG excerpts, then a
      `llama3.2` answer that Java validates as JSON and to which Java attaches the sources. A timeout, an
      Ollama failure or an unparseable answer returns the deterministic fallback (`degraded=true`) instead of
      an error, and every request is written to `ai_investigations`. Spring AI sits behind two ports, so the
      pipeline is tested end to end against PostgreSQL 16 + pgvector with a fake model. See ADR 0006.
- [x] 8. Add authentication and role-based authorization
      `services/api-gateway` issues tokens (`POST /api/v1/auth/token`) for a BCrypt user directory supplied
      (HS256 at first, RS256 since 2026-12-14)
      through env vars; `common/security` provides the decoder (signature, issuer, expiry), the `roles` claim
      mapping to `ROLE_*`, the stateless filter-chain defaults and JSON 401/403 bodies. Every service declares
      its own URL rules with `OPERATOR`/`ADMIN`/`SERVICE`, `anyRequest().denyAll()`, and public health/docs.
      Exception resolution now records the token subject instead of an `X-Operator-Id` header, and the AI
      assistant uses a short-lived `SERVICE` token for its reconciliation call. Covering tests: shared JWT unit
      tests and gateway token tests; all service integration tests run authenticated. See ADR 0007.
- [x] 9. Write JUnit, integration and failure-recovery tests
      Failure behaviour is tested, not only happy paths. `OutboxRecoveryIntegrationTest` pauses the broker
      container: the API still returns `201`, the outbox row stays `PENDING` with an attempt recorded, and the
      publisher delivers it once the broker answers again. `TransactionIntegrationTest` adds two concurrent
      cancels (exactly one `200` and one `409` from the state check or `@Version`), and
      `DatabaseOutageIntegrationTest` points the service at a closed port and expects `503` with the shared error
      body for reads and writes. In the payment service a crashed consumer is redelivered and settles exactly
      once, and a gateway timeout records `GATEWAY_TIMEOUT` with the retry settling the payment on attempt 2.
      The outage test forced one behaviour change: every service maps `DataAccessResourceFailureException` and
      `CannotCreateTransactionException` to `503` instead of the catch-all `500`.
- [x] 10. Add Redis and Resilience4j
      Redis is now in `docker-compose.yml` and used for what §3.2 allows: short-lived coordination. The gateway
      counts a fixed one-minute window per caller (subject when authenticated, remote address otherwise) with one
      Lua `INCR`+`PEXPIRE` script, excludes health and API docs, returns `429` with `Retry-After`, and **fails open**
      when Redis is unreachable. Financial reads are deliberately not cached (ADR 0008). `PaymentGatewayClient`
      wraps the simulated gateway in a Resilience4j circuit breaker: while closed, exceptions are rethrown so the
      Kafka retry still works; while open, it throws `GatewayUnavailableException` (the gateway was never called),
      so nothing is settled — the event path retries and the REST path answers `503`. A transient failure records
      the attempt, keeps the payment `PENDING` and advances `attempt_number`, so a retry is a new attempt instead of
      a replay of the one that just timed out. Covered by Redis rate-limit and fail-open tests, a circuit-breaker
      integration test, an attempt-progression integration test, a dead-letter recovery integration test and four
      unit tests (ADR 0008, revised after the load test). A payment the automatic path abandoned stays recoverable:
      `POST /api/v1/payments/{id}/retry` charges a parked `PENDING` payment on a new attempt, unbounded by the
      budget the automation spent.
- [x] 11. Configure Prometheus, Grafana and OpenTelemetry
      `common/observability` adds Actuator, the Prometheus registry, the Micrometer Tracing bridge for OpenTelemetry
      and the OTLP exporter, plus one `application` common tag; every service imports it and exposes
      `/actuator/prometheus` and `/actuator/metrics`. `docker compose --profile observability up -d` starts
      Prometheus (scraping the five services through `host.docker.internal`), Grafana with a provisioned datasource
      and a `FinFlow services` dashboard (request rate, p95 latency, 5xx rate, JVM heap, Kafka consumer lag), and an
      OpenTelemetry collector that receives OTLP and logs spans locally. HTTP server spans are automatic, the three
      publishing services create a span per Kafka send with W3C headers, and sampling/export are properties. Every
      consumer's listener container factory sets the `ObservationRegistry`, so consumer spans are created; an
      inspected producer → broker → consumer trace in the collector is still open (see the known blockers). Covered
      by tests asserting the metrics endpoint and its `application` tag. See ADR 0009.
- [x] 12. Dockerize services and deploy to Kubernetes
      `infrastructure/docker/service.Dockerfile` builds any of the five services from the repository root
      (`--build-arg SERVICE=<module>`); every container listens on `SERVER_PORT=8080` and keeps the documented host
      ports. `docker compose --profile app up -d --build` runs the five services with PostgreSQL, Kafka (two
      advertised listeners, host + in-network) and Redis; the `observability` profile adds Prometheus, Grafana and
      the collector. `infrastructure/kubernetes/` has the namespace, ConfigMap, Secret template, PostgreSQL/Kafka
      StatefulSets with PVCs, Redis, the five Deployments/Services with requests, limits and startup/readiness/
      liveness probes, five HPAs and an Ingress. Probes target the health groups, not the aggregate, because the
      aggregate reports optional dependencies (Redis) that must not eject a pod.       All five images build and were loaded into minikube (`minikube image load`). On a running cluster
      (minikube v1.39.0, docker driver, Kubernetes v1.37.0) all thirteen pods reached `1/1` Ready, the five HPAs
      reported real CPU (2-6% of 70%), the Ingress got address `192.168.49.2` and routed to the gateway (`200`
      through the Ingress), and in-cluster `curl` returned `200` from the transaction and gateway readiness
      endpoints. Applying them fixed three probe defects: PostgreSQL's liveness probe killed the database during
      first-time init (now a startupProbe with a five-minute budget), Kafka's readiness exec timed out on the JVM
      admin script (now a TCP socket check), and the Spring services needed a longer startup budget (~90 s). HPA
      scale-out under load, rolling update and pod-kill recovery were exercised later (see the connection-budget
      entry in §19). See ADR 0010.
- [x] 13. Add GitHub Actions CI/CD
      Three workflows exist in `.github/workflows/`: `build.yml` (reactor package, jars uploaded), `test.yml`
      (`mvn verify` with the runner's Docker for Testcontainers, surefire reports uploaded on failure) and
      `docker-publish.yml` (matrix over the five services, GHCR tags on `v*`). They now run on the remote
      `https://github.com/anandadhikari/finflow-ai.git` (branch `main`); the push triggered the first runs and
      the run was green, so the workflows are verified end to end. Milestones 2-15 all complete.
- [x] 14. Publish architecture diagrams and API documentation
      `docs/architecture/README.md` carries Mermaid diagrams for containers, the event flow, the payment saga,
      reconciliation, the outbox timeline and the deployment topology; `docs/api/README.md` documents every
      implemented endpoint (taken from the controllers, not from memory), the token flow, roles, the shared error
      shape, pagination and the per-service Swagger UI paths. springdoc was already serving OpenAPI on each service.
- [x] 15. Run load tests and record real benchmark results
      `scripts/load-testing/transactions.js` (k6: ramping 1 → 30 VUs, create + read with a 1 s think time) was run
      four times against the full Compose stack. Final measured result at a client-paced ~29.5 req/s: 3,558
      requests, 0% failed, p50 5.26 ms / p90 7.39 ms / p95 7.78 ms / max 18.45 ms, and all 1,779 transactions
      created during the run settled (1,631 `SUCCESS`, 148 real `CARD_DECLINED`), with zero `GATEWAY_UNAVAILABLE`,
      zero stuck `PENDING` payments and consumer lag 0 for all three consumer groups. The earlier runs measured the
      failures that drove the ADR 0008 revision (187 of 1,779 settled) and the 2 s in-place retry backlog (lag
      2,045 and growing) — kept in the report rather than overwritten. Numbers, method and limitations:
      `docs/performance/load-test-2026-12-06.md`. A separate saturation run on Kubernetes measured maximum
      throughput (see `docs/performance/load-test-2026-12-07.md`); reconciliation batch throughput is measured
      separately (`docs/performance/reconciliation-2026-12-08.md`), and the AI investigation endpoint is measured
      on its own (`docs/performance/ai-2026-12-14.md`: median 13.88 s end to end over nine calls).

**Current focus:** _Milestones 1-15 are complete and CI is green. Tier 1 (Milestone 16) is closed: an end-to-end
producer → broker → consumer trace was captured and inspected on 2026-12-13
(`docs/observability/end-to-end-trace-2026-12-13.md`). Reconciliation batch throughput is measured
(all-unmatched workload, 751 rows/s at 5k and 799–944 rows/s at 10k; see
`docs/performance/reconciliation-2026-12-08.md`). The connection budget (Hikari cap 5, `max_connections` 150, HPA caps), rolling update
and pod-kill recovery are verified; the other services still need a rebuild/redeploy to pick up the Hikari cap.
Tier 2a (Milestone 17) is complete: saga compensation/refund, outbox terminal state, `reconciliation-events`
publication, the notification service, idempotency-key TTL cleanup and the audited projection rebuild are all
implemented and tested. Milestone 18 is complete except live-model answer quality, which stays unmeasured: contract
schema tests, investigation dedupe, role-filtered retrieval and the evaluation harness are done. The harness gates
CI on the parser contract and grounding over a versioned corpus; a live run with the tuned prompt v3 recorded
8/10 content-rubric cases and 0 grounding violations, and the rubric is a completeness proxy, not an accuracy
score (ADR 0025). The 2026-12-17 live run over the reviewed labelled set `2026-12-16.1` stated 24 of 30 points
(80.0%) in 4 of 10 cases, with 0 grounding violations, 0 model errors and 0 timeouts; that is point agreement with
the reviewed label set, not accuracy. The AI investigation endpoint was also measured under concurrency on
2026-12-17 (`docs/performance/ai-concurrency-2026-12-17.md`).
Milestone 19 implementation is complete except deliberate scope decisions and external verification: PDF
ingestion (PDFBox, ADR 0020), exception assignment/`IGNORED` (ADR 0021), the remaining consumer DLT replay
endpoints (ADR 0022) and the implementation backlog (ADR 0024) are implemented and tested. Refresh tokens and
access-token revocation were implemented on 2026-12-17 (ADR 0030); an external IdP remains a deliberate scope
decision (ADR 0007). The chaos/canary exercise on a cluster was run on 2026-12-16 (see the last entry). Release operations — alerts with Alertmanager routing, a deploy workflow, per-database backup/restore and
TLS on the Ingress — are documented in `docs/operations/` (ADR 0028).
**Last updated:** _2026-12-17 — refresh tokens and revocation (ADR 0030), bounded AI generation with a new live
labelled run, an AI concurrency measurement, the old-token check straight at transaction-service, and the cluster
re-run of refresh, revocation and rotation with the new images (see the last entries below)._

**2026-12-08 — Milestone 17:** the reconciliation service publishes `ReconciliationExceptionOpened`
through its own outbox (Flyway `V3`), and the new `notification-service` consumes it in group
`notification-service`, stores one notification per event in `finflow_notification`, delivers through a simulated
sender with bounded retries and exposes read-only history. Compose, gateway, Prometheus and Kubernetes wiring is
included. Two Testcontainers tests in the notification service, one in reconciliation, and ADR 0014.
Idempotency keys now expire and are cleaned up: the lock moved to an `idempotency_keys` table with `expires_at`
(default 24h), `IdempotencyCleanupJob` deletes expired locks, and the key can be reused while the transaction
keeps the original response. Flyway `V5`, a unit test and an integration test, and ADR 0015.
The internal-transaction projection can now be rebuilt on demand through `POST /api/v1/admin/projection/rebuild`
(ADMIN). Each attempt is audited in `projection_rebuild_audit` (Flyway `V4`) with the caller and outcome; the
projection and dedupe tables are cleared in one transaction and `transaction-events` is replayed from the
beginning with a temporary consumer group. A Testcontainers test covers the audit, the ADMIN check and replay
convergence, the gateway routes the projection path ahead of the generic admin path, and ADR 0016 records the
decision.
**2026-12-09 — Milestone 18 (partial):** event contracts are guarded by checked-in wire fixtures (ADR 0017); an
identical investigation is reused for `AI_CACHE_TTL` (default 10 minutes) with the retrieval role in the key
(ADR 0018); retrieval is filtered by the caller's role through `knowledge_document_roles` (ADR 0019). The
notification service was also exercised in Compose: readiness `200`, all three partitions assigned, and a
duplicated event produced one `SENT` notification. The evaluation harness now runs in CI over a versioned
corpus and checks the parser contract and grounding; it makes no accuracy claim for a live model (ADR 0025).
**2026-12-09 — Backlog completion (ADR 0024):** audited outbox requeue for transaction, payment and
reconciliation; cancellation of `PROCESSING` transactions and a `SUCCESS` refund API; notification receipt
events with webhook/Spring Mail delivery; `SettlementBatchCompleted`; deterministic aggregate AI questions;
RFC 4180 CSV quoting and header reordering; `docs/database/`; and graceful shutdown in every service and
Kubernetes deployment. The full reactor `mvn clean verify` passes.
**2026-12-09 — Milestone 19 (partial):** PDF runbooks are extracted in memory with Apache PDFBox and tested
(generated PDF upload → search); exceptions support assignment and `IGNORED`; every consumer now has a
fixed-topic, ADMIN-only, audited DLT replay endpoint (payment, transaction, reconciliation, notification);
reconciliation batch throughput was measured (751 rows/s at 5k, 799–944 rows/s at 10k all-unmatched) and recorded
in `docs/performance/reconciliation-2026-12-08.md`; canary/blue-green manifests and a rollback runbook were added
under `infrastructure/kubernetes/canary/` (YAML parsed, not applied — no cluster in this environment). Auth
hardening is an explicit scope decision (ADR 0023). Remaining blockers are external: a cluster for the
broker-drop chaos and live canary exercise, and an AI latency measurement.

**2026-12-12 — Exception reopen (ADR 0026):** a `RESOLVED` or `IGNORED` exception returns to `OPEN` through
`PATCH /api/v1/reconciliation/exceptions/{id}/reopen` with a required `reason`. The row's resolution fields are
cleared and `reconciliation_exception_reopen_audit` (Flyway `V7`) records the previous status, reason, operator and
time in the same transaction. `ExceptionManagementIntegrationTest` covers the reopen, the second reopen (`409`),
the ignored → open path, a blank reason (`400`) and an unknown id (`404`); `ExceptionInsightsServiceTest` unit-tests
the aggregate arithmetic and window clamp without a database.

**2026-12-12 — Evaluation harness (ADR 0025):** `services/ai-assistant-service/src/test/resources/evaluation/golden-set.json`
is a versioned corpus (10 cases) that names the prompt template and target model. `InvestigationEvaluationTest`
runs the real parser and `AnswerEvaluator` over it: answer shape, required facts and actions, forbidden text, and
grounding of every amount, reference and status against the facts and retrieved context. It runs in CI without a
model server. `LiveModelEvaluationTest` is enabled only by `FINFLOW_EVAL_LIVE=true`, calls Ollama and writes
answers to `target/ai-eval/report.json`; live-model accuracy remains unmeasured and is not claimed.

**2026-12-13 — Evaluation rubric, shared prompt inputs and prompt v3:** `OllamaAnswerGeneratorTest` starts a JDK
`HttpServer` and asserts the real Spring AI request on the wire (`format=json`, `stream=false`, model `llama3.2`,
system and user messages). `InvestigationPromptInputs` now renders the facts and context blocks for both
`InvestigationService` and the live test, which closes the gap where the live helper left out the `batch` and
`raised at` lines. `AnswerEvaluator.evaluateContent` scores the corpus rubric without checking the parser outcome.
`prompts/investigation-v3.st` adds the completeness rule (state the reference, state the amounts, do not claim a
settlement is confirmed), and corpus `2026-12-12.5` targets it. The first v3 run left the reference and the
amounts out of most summaries (4/10); the prompt then gained field-level rules that require naming the reference
and both amounts and copying the values exactly. One run also wrote "The settled amount is not recorded" in the
duplicate case, where the facts contain 1200.00. That false sentence names no number, so the grounding check could
not catch it. Java now checks the summary against the facts in `AnswerFactChecker` and discards an answer that
claims an amount is absent while the facts record it; the caller returns the deterministic fallback, and the live
test applies the same check and records `rejected` with the contradictions. Two live runs after the change
(`docs/evaluation/reports/2026-12-12-llama3.2-prompt-v3.json`) each passed 8/10 content-rubric cases with 0
grounding violations and no rejection, and every summary names the reference and both amounts. The same two
exact-phrase items miss in both runs: "appears twice" in the duplicate summary and "cannot be confirmed" in
the pending summary. The exact-phrase rubric is a completeness proxy, not an accuracy measure. The open external items, the checked reasons and the rechecked free
space (about 160 GB on `C:` on 2026-12-13, so disk space is no longer the blocker) are recorded in
`docs/evaluation/README.md`.

**2026-12-13 — End-to-end trace inspected and a Compose smoke test added:** the full Compose stack ran with
sampling at 1.0. One transaction through the gateway reached `SUCCESS`, and the collector log held both a
gateway → transaction HTTP trace and a `payment-events` producer → consumer trace with the same trace id. The
inspection also found that the outbox publisher starts a new trace, so the request trace and the Kafka trace are
separate; carrying the trace context in the outbox row is recorded as an open improvement. `scripts/smoke/compose-smoke.sh`
now repeats the token → create → settle check and passed against the running stack. See
`docs/observability/end-to-end-trace-2026-12-13.md`.

**2026-12-13 — Reachable answers, trace continuity, stuck detection, retention and a CI gate:** `AnswerFactChecker`
now also rejects a summary that states a money value which is neither recorded amount nor their difference, and
`AnswerFactCheckerTest` covers the wrong amount, the allowed difference and a thousands separator. Corpus
`2026-12-12.6` adds `summaryAnyOf` (accepted alternatives per summary requirement, so "appears twice" / "more than
once" / "duplicate" all pass) and two regression cases that are recorded llama3.2 answers; the offline harness
passes 12/12. `TraceProvider` stores the request trace in the outbox row instead of a random one, and
`OutboxBatchPublisher` publishes as a child of that stored trace, so the request trace continues into Kafka.
`TransactionHealthMonitor` reports `PROCESSING` rows older than `PT5M` (log WARN plus
`finflow.transaction.stuck`; it never changes state), `SettlementMetrics` records
`finflow.transaction.settlement{status}` from created to terminal, and `OutboxRetentionJob` deletes `PUBLISHED`
rows older than `P7D`. Query plans for five real queries were measured against seeded data and recorded in
`docs/database/query-plans-2026-12-13.md`. A Checkstyle import-hygiene gate (`config/checkstyle/checkstyle.xml`,
bound to `validate`) now makes `mvn verify` and CI fail on a star, duplicate or unused import; it found and fixed
nine unused imports. See ADR 0027. One live run over corpus `2026-12-12.6` passed 10/12 with 0 grounding violations
and 0 rejected answers (`docs/evaluation/reports/2026-12-13-llama3.2-prompt-v3-corpus-6.json`). The same run
recorded the first model latency: 12 `/api/chat` calls, 89.4 s total, 4.1 s minimum, 7.4 s median, 14.7 s maximum.
That is model-call time; the investigation endpoint latency is still unmeasured. `TraceContexts` in
`common/observability` now supplies the current trace to all four producers and `OutboxRetentionJob` runs in all
four, so `PUBLISHED` rows in every service expire after `P7D`. `BrokerDropRecoveryIntegrationTest` in the
notification service pauses the Kafka container while the listeners start, confirms that nothing is consumed, and
requires the event to be processed exactly once after the broker returns.

**2026-12-14 — Release operations, a startup defect and two measurements:** rebuilding all six images for a release
found a real defect: `notification-service` had no `Clock` bean while its outbox publisher and retention job both
need one, so the service could not start. `notification/config/ClockConfig` fixes it and the module's four tests
(including `BrokerDropRecoveryIntegrationTest`) pass. `infrastructure/prometheus/alerts.yml` adds seven rules over
series the services export (service down, 5xx ratio, terminal outbox failure, stuck transactions, average
settlement latency, consumer lag, dead-letter publications); Alertmanager routes them to one webhook, and
`alert-sink` prints what arrives so the path can be followed locally. Every series was checked against a live
scrape. That check changed three things: the settlement rule now uses the mean because a plain timer publishes no
`_bucket` series; Spring Boot's Kafka metrics auto-configuration skips factories the application builds, so each of
the four Kafka services now adds `MicrometerProducerListener`/`MicrometerConsumerListener` to its own factories; and
since Kafka metrics carry no topic label, each service counts dead-letter publications in
`finflow.kafka.deadletter`, registered at zero at startup. `prometheus.yml` now maps each scrape address to its service, so
`up` carries `application` and the inhibition rule suppresses only the alerts of a service that is down (checked
against Alertmanager: a lag alert for the down service was inhibited, the same alert for a healthy service was not).
Grafana's lag panel read `..._records_lag`, which is never published, and now reads `..._lag_max`. `promtool test rules` covers all seven rules with a firing and a quiet case each
(`infrastructure/prometheus/tests/alerts_test.yml`, run by `scripts/observability/check-alerts.sh` in CI), and three
real alerts reached the sink: `FinflowServiceDown` after stopping the notification container,
`FinflowTransactionStuck` from the live metric, and `FinflowDeadLetter` after a malformed record was published to
`transaction-events`. `deploy.yml` applies the manifests and rolls
the six Deployments to a tag, refusing to run without `KUBE_CONFIG` or the `finflow-secrets` Secret.
`scripts/database/backup.sh` dumps all five databases and `restore.sh` restores one into a scratch database. The
Ingress now terminates TLS with the `finflow-tls` Secret and `scripts/deploy/self-signed-tls.sh` creates one for a
local cluster. Three retention-job unit tests were added (payment, reconciliation, notification). Measured on one
host: `POST /api/v1/ai/investigations` takes a median 13.88 s end to end over nine calls through the gateway, with
the first call exceeding the 20 s chat timeout and returning the deterministic fallback
(`docs/performance/ai-2026-12-14.md`); a second live evaluation over corpus `2026-12-12.6` passed 10/12 cases with
0 grounding violations and 0 rejected answers, 79.1 s of model time in total
(`docs/evaluation/reports/2026-12-14-llama3.2-prompt-v3-corpus-6.json`). All six services then ran together in
Compose, and one trace held the gateway → transaction HTTP spans, `outbox.publish TransactionCreated`, the
`transaction-events`/`payment-events` sends and the consumer spans of payment, reconciliation and transaction,
which closes the trace-continuity gap. See ADR 0028 and `docs/operations/`.

**2026-12-14 — Inhibition restored, a broken panel, rotation and an outage drill:** the inhibition rule is back and
correct. `prometheus.yml` maps each scrape address to its service, so `up` carries `application`, and Alertmanager
suppresses only the alerts of the service that is down — checked live: a `FinflowConsumerLag` for a service with a
firing `FinflowServiceDown` was inhibited, the same alert for a healthy service was not. Grafana's lag panel used
`kafka_consumer_fetch_manager_records_lag`, a series that is never published, and now reads `_lag_max` like the
alert. The JWT rotation runbook was run on Compose: a token obtained before the change answered `200`, the same
token answered `401` after recreating all six services with a new secret, and a token obtained with the new secret
answered `200` (`docs/operations/secrets.md`). Pausing PostgreSQL produced `503` on every request and fired
`FinflowHighErrorRate` for `transaction-service` and `api-gateway`; after the unpause three requests answered `200`.
A second latency set of 20 calls brings the AI endpoint sample to 29: median 14.15 s, p95 17.28 s, two cold-start
fallbacks (`docs/performance/ai-2026-12-14.md`).

**2026-12-14 — A labelled set for the AI answers:** the corpus holds one answer per case, so it can check the
contract and the guard but cannot say how much of a correct answer a model states. A second set,
`labelled-qa.json`, holds ten cases with a written reference answer and the points that answer must state;
`LabelledAnswerEvaluationTest` proves the labels offline (every reference answer meets its own points; a vague answer
fails all ten) and, with `FINFLOW_EVAL_LIVE=true`, reports point agreement. llama3.2 through Ollama stated 21 of
30 points (70.0%) in 3 of 10 cases, with no invented number, reference or status, and one 300 s timeout recorded
as a miss (`docs/evaluation/reports/2026-12-14-labelled-qa-10.json`). The reference answers are a draft written
from the facts and are not reviewed yet, so the figure is agreement with a draft label set, not accuracy.

**2026-12-14 — Alerts reach a real Slack channel:** the webhook receiver could not post to Slack, because a Slack
incoming webhook rejects the Alertmanager notification JSON with `invalid_payload`. `alertmanager.yml` now uses
Slack's own receiver type with `SLACK_WEBHOOK_URL`, and `alertmanager-local.yml` keeps the `webhook` path to
`alert-sink` for a machine with no Slack workspace; Compose picks the file and renders the URL with the same `sed`
line as before. `check-alerts.sh` now runs `amtool check-config` over both files, so the two copies of the route and
the inhibition rule cannot drift unseen. Checked live with the six services stopped: all six `FinflowServiceDown`
alerts reached Alertmanager with an `application` label, `alertmanager_notifications_total{integration="slack"}`
reached 6, and every `alertmanager_notifications_failed_total` series stayed at 0. The URL lives only in the
private env file, never in the repository.

**2026-12-14 — The wording experiment and a new guard:** corpus `2026-12-12.7` and label set `2026-12-14.2` accept
more wording for the duplicate and the pending point, and the live run scored the same 21 of 30 points (70.0%), so
the miss is not the choice of words. Prompt `investigation-v4.st` forced the condition into the summary and was
rejected the same day: the model wrote "The settlement file lists this reference more than once" for a
missing-internal and a pending exception, which is false, and the score rose to 24 of 30 because of it. The prompt
is deleted; `AnswerFactChecker` now rejects that claim unless the match status is `DUPLICATE_SETTLEMENT`, covered
by `AnswerFactCheckerTest`, and the v4 report is kept as the evidence
(`docs/evaluation/reports/2026-12-14-labelled-qa-10-v4.json`).

**2026-12-14 — Access tokens move to RS256:** the gateway signs with an RSA private key and every service verifies
with the public key, so a service that validates a token can no longer mint one. The AI assistant also holds the
private key because it mints its own `SERVICE` token; that is the remaining trade-off. `SecurityProperties` now
names key files (`JWT_PRIVATE_KEY_PATH`, `JWT_PUBLIC_KEY_PATH`), `scripts/deploy/jwt-keys.sh` creates a pair into
the git-ignored `secrets/jwt`, and the decoder accepts RS256 only. Compose mounts the public key as a single file
into the four verifier services and the whole directory into the gateway and the AI assistant; the Kubernetes
Deployments mount the new `finflow-jwt-keys` Secret the same way. Checked on the running Compose stack: a real
token answered `200` at the gateway and straight at transaction-service, a token signed with another RSA key and an
HS256 token both answered `401` at both, and transaction-service held no private key. Rotation was run as
documented: the old token answered `401` after a new pair and a recreate, and the new token answered `200`.
`JwtIssuerTest` (10 tests), the gateway tests (21) and the transaction tests (44) pass. The Kubernetes Secret and
rollout are not verified; there is no cluster here.

**2026-12-16 — The platform stays single-tenant (ADR 0029):** the owner chose single-tenant and recorded it as
scope. Each service owns one database with no tenant column, tokens carry no tenant claim, events carry no tenant
id, and the gateway rate limit is per caller. No code change was made. Multi-tenancy and per-tenant rate limiting
stay out of scope unless the project pivots toward SaaS; that would need its own ADR and migration plan.
`docs/decisions/0029-single-tenant-scope.md` records the decision and its consequences, and the README scope line
points to it.

**2026-12-16 — Restore drill over a live database:** with the Compose stack stopped, PostgreSQL was started and
`scripts/database/backup.sh` wrote all five dumps to `backups/20261216T085130Z` (checksums OK).
`finflow_transaction` was fingerprinted per table (row count plus MD5 of the ordered rows), then restored over the
live database with `restore.sh` while `transaction-service` stayed stopped: exit code 0, no error line, and the
fingerprint matched before and after. The dump was also restored into a scratch database and matched the live
one table for table (`transactions` 7,118 rows, `outbox_events` 21,333, `processed_events` 14,215,
`idempotency_keys` 4, `flyway_schema_history` 7). The scratch database was dropped, `transaction-service` was
started again and readiness answered `200`. PostgreSQL, Kafka and `transaction-service` were left running. See
`docs/operations/backup-restore.md`.

**2026-12-16 — The three remaining alert rules exercised live:** all six services and the observability profile ran
in Compose with Alertmanager on the Slack receiver. `FinflowOutboxPublishFailed`: with `OUTBOX_MAX_PUBLISH_ATTEMPTS=3`
and Kafka paused, one transaction left its outbox row `FAILED` (3 attempts, `finflow_outbox_failed_total` 1); alert
fired, then the row was requeued through the ADMIN endpoint (`PUBLISHED`, transaction `SUCCESS`, one audit row).
`FinflowSettlementLatency`: `payment-service` stopped for 60 s while 12 transactions were created, then started;
the samples averaged 78.97 s and the alert fired after its 10-minute window. `FinflowConsumerLag`: a temporary
trigger slowed the reconciliation consumer while about 9,000 transactions were created; the alert fired after 10
minutes with lag around 5,000 records. The trigger was dropped, lag drained to 0 and the alert resolved. All three
appeared in Alertmanager, `alertmanager_notifications_total{integration="slack"}` rose each time (to 16) and no
Slack delivery failed. The lag gauge reads `NaN` between fetches, so a slow consumer only fires when the value is
refreshed often enough; the 2026-12-16 run used a 0.05 s per-record delay. See `docs/operations/alerts.md`.

**2026-12-16 — Local Kubernetes cluster checks, one by one:** minikube v1.39.0 (Docker driver, 6 CPU, 8 GB,
Kubernetes v1.37.0) ran the full stack in namespace `finflow`. Six images were loaded with `minikube image load`;
`finflow-secrets`, `finflow-jwt-keys` and `finflow-tls` were created; all 15 pods reached `1/1` Running and the six
HPAs reported real CPU (2-14% of 70%). Checks, in order:
- **Deploy (local equivalent of `deploy.yml`):** manifests applied and all six `rollout status` commands passed.
  The first run showed two gaps, both fixed. `deploy.yml` did not create the `finflow-postgres-init` ConfigMap
  that `postgres.yaml` mounts (now it creates it after the namespace and before the manifests, waits for
  `statefulset/postgres`, and also checks `finflow-jwt-keys`). And `infrastructure/postgres/init-databases.sh` had
  CRLF endings from a Windows checkout, so PostgreSQL skipped the init script and the five service databases were
  missing (`.gitattributes` now forces LF for `*.sh`).
- **TLS:** `scripts/deploy/self-signed-tls.sh` was fixed for Git Bash on Windows (`cygpath -m` and
  `MSYS_NO_PATHCONV=1`) and created `finflow-tls`. The Ingress served CN/SAN `finflow.local`, HTTPS
  `GET /actuator/health/liveness` answered `200`, and HTTP answered `308` to HTTPS.
- **Canary and rollback:** weight 0 sent 0 of 20 requests to the canary, weight 50 sent 7 of 20, weight 0 again
  sent 0 of 20; every request answered `200`. Promotion (`set image` to the canary tag, delete the canary) rolled
  out, and `kubectl rollout undo` restored `0.1.0-SNAPSHOT`. The drill found and fixed two manifest defects: the
  canary pod carried `app: transaction-service`, so the stable Service selected it and bypassed the weight
  (canary pods and Service now use `app: transaction-service-canary`); and the canary Ingress path
  `/api/v1/transactions` had no matching path on the main Ingress, so nginx rendered no split (the main Ingress
  now lists that path with the gateway backend).
- **Secret rotation:** a token from the pair before the change answered `200` at the gateway; after
  `scripts/deploy/jwt-keys.sh`, replacing `finflow-jwt-keys` and restarting all six Deployments, the same token
  answered `401` and a fresh token answered `200`. Straight at transaction-service a valid token answered `200`
  and a token with the same claims signed by an unknown RSA key answered `401`. The mounted public key matched
  the new Secret and the verifier pod held only `jwt-public.pem`.
- **Broker drop:** Kafka scaled to 0; `POST /api/v1/transactions` still answered `201` (`CREATED`) and the outbox
  row stayed `PENDING`; the same `Idempotency-Key` retry answered `200` with the same id, one transaction row and
  one `TransactionCreated` row. After Kafka returned, `TransactionCreated` was `PUBLISHED` (5 attempts recorded
  while the broker was down), the transaction reached `SUCCESS`, `payments` held one row (`SUCCEEDED`) and the
  three outbox rows (one created, two status changes) were all `PUBLISHED`.
Not verified: the GitHub Actions run of `deploy.yml` itself, which needs a `KUBE_CONFIG` secret for a cluster
GitHub can reach; the same commands were run by hand on minikube. With the Docker driver the Ingress address
`192.168.49.2` is not reachable from the Windows host, so traffic checks used `kubectl port-forward` to the
Ingress controller. Details are in `docs/operations/{releases,tls,secrets}.md` and
`infrastructure/kubernetes/canary/README.md`.

**2026-12-16 — The owner reviewed the labelled answer set:** the owner reviewed all ten reference answers and
their required points in `labelled-qa.json` and accepted them as written (no corrections). `labelledBy` stays
`Buffy`; the set version is now `2026-12-16.1`; the reference text and scoring points are unchanged. The owner
chose that results from the set are quoted as **point agreement with the reviewed label set**, not as an accuracy
figure. No live re-run was made: the recorded 21/30 points (70.0%), 3/10 cases fully stated, 0 grounding
violations and 1 timeout from 2026-12-14 stay as point agreement with the same ten answers under the draft version
numbers. The `LabelledSet` and `LabelledAnswerEvaluationTest` wording and the report note were updated, the two
open rows in `docs/evaluation/README.md` are closed, and `LabelledAnswerEvaluationTest` passes offline.

**2026-12-17 — Refresh tokens and revocation; AI timeout fix, live run and concurrency; rotation gap closed:**
- **Refresh tokens and revocation (ADR 0030):** access tokens carry `token_use=access` and live `JWT_TTL`
  (default `PT15M`); refresh tokens carry `token_use=refresh` and live `JWT_REFRESH_TTL` (default `PT8H`). The
  shared decoder rejects refresh tokens on every API; the gateway's refresh decoder accepts only refresh tokens.
  `POST /api/v1/auth/refresh` rotates the pair and revokes the old refresh token with an atomic Redis `SET NX`;
  `POST /api/v1/auth/logout` revokes the presented access and refresh tokens and answers `204`. Revoked token ids
  are kept in Redis only until the token expires; refresh and logout answer `503` when Redis is unreachable, while
  login and normal requests do not need Redis. A gateway filter rejects revoked access tokens. Checks:
  `JwtIssuerTest` (12), gateway tests incl. `TokenRefreshAndRevocationIntegrationTest` (13 in the selected run,
  with a real Redis container), and a live Compose check: refresh token as bearer `401`, refresh `200` with a new
  pair, reused refresh `401`, logout `204`, revoked access `401`, revoked refresh `401`. An external IdP remains
  the production target.
- **AI timeout fix and live run:** on `amount-mismatch-small` llama3.2 looped in `possibleCauses` until the client
  timeout; the chat call now caps output at 512 tokens (`AI_CHAT_MAX_TOKENS`, default 512) and sets Ollama
  `repeat_penalty` to 1.3 (`AI_CHAT_REPEAT_PENALTY`), and the live harness sends the same options. The
  2026-12-17 live run on reviewed label set `2026-12-16.1`
  (`docs/evaluation/reports/2026-12-17-labelled-qa-10.json`) stated 24 of 30 points (80.0%) in 4 of 10 cases,
  with 0 grounding violations, 0 rejected answers, 0 model errors and 0 timeouts; that case now scores 3/3 in
  4.3 s, and all cases answered in 4.2–6.9 s. The duplicate and pending conditions are still missed; this is
  point agreement with the reviewed label set, not accuracy.
- **AI concurrency measurement:** after a warm-up and fresh exceptions, 1, 2, 4 and 8 concurrent calls through
  the gateway produced 15 measured calls in total: one `llama3.2` answer per batch and the remaining calls fell
  back to the deterministic answer at the 20 s chat timeout; all returned `HTTP 201` within about 20.2 s
  (`docs/performance/ai-concurrency-2026-12-17.md`). A timed-out request keeps Ollama busy, so a burst can delay
  the next call until the queue drains or Ollama restarts; this is not a throughput claim for a scaled setup.
- **Rotation old-token check:** on Compose, after `scripts/deploy/jwt-keys.sh` and recreating all six services, an
  access token from before rotation answered `401` at the gateway and straight at transaction-service `:8081`,
  the old refresh token answered `401` at `/api/v1/auth/refresh`, and a new login answered `200` at the gateway
  and at the service with a new refresh `200`. The original pair was restored and the services recreated
  (`docs/operations/secrets.md`).
- **Still external / closed:** the GitHub Actions `deploy.yml` run still needs `KUBE_CONFIG` for a cluster GitHub
  can reach; steps for that run are now written in `docs/operations/releases.md`. The outbox trace-continuity gap
  found on 2026-12-13 was already closed on 2026-12-14, and the 2026-12-13 note now says so.

**2026-12-17 — Refresh, revocation and rotation re-run on minikube with the new images:** minikube (v1.39.0, Docker
driver, Kubernetes v1.37.0) restarted; the six current images were loaded with `minikube image load` and the six
Deployments rolled one at a time. The HPAs were removed and each service was held at one replica during the run
(the 8 GB node thrashed when all HPAs scaled to maximum on startup) and re-applied from `hpa.yaml` afterwards.
Applying the updated `configmap.yaml` was needed to move `JWT_TTL` from the old `PT1H` to `PT15M`: before that a
login showed `expiresIn=3600`, after it `expiresIn=900`.
- Through the Ingress with the new gateway image: login `200` with a refresh token; refresh token used as bearer
  `401`; access token `200`; refresh `200` with a new pair; old refresh reused `401`; new access `200`; logout
  `204`; revoked access `401`; revoked refresh `401`; valid token straight at transaction-service `200`.
- Rotation on the cluster: new pair from `scripts/deploy/jwt-keys.sh`, `finflow-jwt-keys` replaced, all six
  Deployments restarted with rollouts finished; the cluster Secret and `secrets/jwt` public keys matched; the old
  access token answered `401` at the gateway and `401` straight at transaction-service, the old refresh token
  `401`; a new login (`expiresIn=900`) answered `200` at the gateway and straight at the service, new refresh
  `200`; logout `204` and the revoked access token `401`; `transaction-service` mounted only `jwt-public.pem`,
  `api-gateway` mounted both keys. `secrets/jwt` and the cluster Secret now hold this new pair. Details are in
  `docs/operations/secrets.md`.

### Decision log
_Record key decisions here and as ADRs in `docs/decisions/`._

| Date | Decision | Reason |
|---|---|---|
| 2026-12-06 | Stay on Spring Boot 3.5.16 and Spring AI BOM 1.1.8. Reactor starts with `common/event-contracts` only. | `AGENTS.md` requires Boot 3.x. Spring AI 2.x targets Boot 4. Empty service modules are not added ahead of real code. See ADR 0001. |
| 2026-12-06 | Idempotency keys are unique per `(customer_id, idempotency_key)`; cancellation adds a terminal `CANCELLED` reachable only from `CREATED`. | Prevents a key reused by another customer from returning someone else's transaction. Cancel of in-flight payments belongs to the payment saga. See ADR 0002. |
| 2026-12-06 | Events are published only through the transactional outbox; consumers dedupe by event id in the same transaction as the change; failures retry twice then go to `<topic>.DLT`. Payment outcomes are applied by choreographed consumption, not a central orchestrator. | Rule 5 (no dual writes) and rule 4 (idempotent consumers). The outbox row id is the event id, so retries keep one identity. `CREATED → SUCCESS\|FAILED` is allowed because the payment outcome travels on another topic. See ADR 0003. |
| 2026-12-06 | Reconciliation matches against `internal_transactions`, a projection fed by `transaction-events`, instead of querying or calling the Transaction Service. Uploads are keyed by `source \| business_date \| sha256(file)`; a completed batch returns its stored summary. | Rule 2 forbids reading another service's schema, and a projection keeps reconciliation working when the Transaction Service is down. Batch reference plus partial unique indexes make re-upload and re-run idempotent by construction. See ADR 0004. |
| 2026-12-06 | The gateway is the only token issuer; services validate with a shared `JwtDecoder`. Roles are `OPERATOR`, `ADMIN` and `SERVICE`; `anyRequest().denyAll()` closes anything without a rule. The resolving operator is the token subject. Secrets come from `JWT_SECRET` with no default. | §11 requires validated tokens and role checks; one issuer keeps credential handling in one place. HS256 means every service holds the signing secret, which is acceptable locally and recorded as a limitation to replace with RS256/IdP. See ADR 0007. |
| 2026-12-06 | AI sits behind two ports (`AnswerGenerator`, `TextEmbedder`); pgvector tables are accessed with `NamedParameterJdbcTemplate`; model answers are validated as JSON and `sources` is filled by Java; retrieval/model failures return a fact-only fallback with `degraded=true`. Chat `llama3.2`, embeddings `nomic-embed-text` at 768 dimensions. | Rule 1 forbids the model owning financial truth, so facts come from the API and the model only explains; ports keep the pipeline testable without Ollama, and JDBC is the only way to use `vector` + `<=>`. Rule 11 (LLM failure must not break the core flow) becomes a deterministic fallback instead of a 500. See ADR 0006. |
| 2026-12-06 | A payment parked `PENDING` after its event dead-lettered is recovered through `POST /api/v1/payments/{id}/retry`. The operator retry bypasses the automatic attempt budget for a `PENDING` payment (the automation already spent it) and keeps the budget bound for a `FAILED` one; `SUCCEEDED` answers `409`. | Leaving that state to manual DLT tooling means an operator cannot settle a customer's payment at all. The budget exists to stop unbounded *automatic* retries, not to veto a human decision that is one request per call and fully audited in `payment_attempts`. See ADR 0008. |
| 2026-12-06 | Transient gateway trouble never settles a payment: a timeout records the attempt, keeps it `PENDING` and advances `attempt_number`, then retries **inside the delivery** until the answer is definitive or `max-attempts` is spent; an open circuit throws `GatewayUnavailableException` (Kafka retry on the event path, `503` on REST). Breaker thresholds widened to 20 calls / 10 minimum / 50% / 15 s / 10 probes. | The load test showed a retry replaying attempt 1, which can only time out again, and an open circuit turning a local dependency problem into thousands of `FAILED` payments. A second measurement showed the Kafka in-place retry parking the partition for 2 s per timeout, which could not keep up (~6 payments/s, lag growing); retrying in the delivery keeps lag at 0. Only a gateway answer may settle a payment (rule 1). See the revision in ADR 0008. |
| 2026-12-06 | Load-test results are published with their limits (client-paced ~30 req/s, single host, one instance per service) and with the saga outcome that only 10% of transactions settled, instead of reporting ingress latency alone. | Rule 9 forbids inventing numbers; the ingress latency is real, but a 0% HTTP failure rate hides that the circuit breaker failed most payments. Reporting both keeps the result honest and turns the run into a finding. See `docs/performance/load-test-2026-12-06.md`. |
| 2026-12-06 | CI is three workflows (package, `mvn verify`, GHCR image matrix); they are committed untested because no GitHub remote exists. Load testing ships as a k6 script with no recorded numbers. | §13 asks for `build.yml`, `test.yml`, `docker-publish.yml`, and Testcontainers works on the standard runner's Docker daemon, so the workflows need no extra services. Rule 9 forbids publishing benchmark numbers that were never measured, so the k6 script records none. |
| 2026-12-06 | One parameterized Dockerfile builds all five services; containers listen on `SERVER_PORT=8080`; Kubernetes probes hit the health **groups** (`/actuator/health/readiness`, `/actuator/health/liveness`) and never the aggregate; secrets are created with `kubectl create secret`, only a template is committed. | Six copies of a Dockerfile drift, and a uniform internal port keeps one probe definition correct everywhere. The aggregate health includes optional dependencies (Redis, circuit breaker), so probing it would remove working pods from rotation — the first image run returned `503` for exactly that reason. See ADR 0010. |
| 2026-12-06 | Observability is one shared module (`common/observability`) with Micrometer, Prometheus, the OpenTelemetry tracing bridge and the OTLP exporter; metrics are the runtime's own series with an `application` tag, `/actuator/prometheus` is unauthenticated inside the network, and tracing samples via `TRACING_SAMPLING_PROBABILITY`. | §13 requires Prometheus/Grafana/OpenTelemetry, and duplicating the wiring per service would drift. Hand-written counters would be invented metrics (rule 9); the scraper cannot present a token, so the actuator paths are permitted and the ingress restricts them (ADR 0009). |
| 2026-12-06 | Redis holds coordination state only (the gateway's one-minute rate-limit window) and the gateway **fails open** when Redis is down; financial reads are not cached. Resilience4j guards the payment adapter through `PaymentGatewayClient`: exceptions are rethrown while the circuit is closed (so Kafka retries still work) and an open circuit returns a declined `GATEWAY_UNAVAILABLE` result. _The open-circuit sentence is superseded by the transient-failure decision above (ADR 0008 revision)._ | §3.2 limits Redis to caching and short-lived coordination, and a stale financial status is worse than an extra query. A `@CircuitBreaker` fallback would have converted every timeout into a non-retryable failure, breaking the outbox/Kafka recovery path. See ADR 0008. |
| 2026-12-06 | A lost database connection returns `503` (`DataAccessResourceFailureException`, `CannotCreateTransactionException`) instead of the catch-all `500`. | §12 requires the service to fail gracefully when PostgreSQL is unavailable; `503` tells a client to retry, `500` reads as a bug, and the response keeps the one error shape. |
| 2026-12-14 | Alerts are Prometheus rules over existing series, routed through Alertmanager to one webhook; releases run through a `deploy.yml` workflow that needs `KUBE_CONFIG` and an existing `finflow-secrets`; backups are one `pg_dump` per database with a restore-into-scratch rule; the Ingress terminates TLS with the `finflow-tls` Secret. | Metrics without an alert are decoration, and a hand-run deploy leaves no record of what shipped. Per-database dumps follow rule 2, and a scratch restore is the only honest way to claim a backup works. Alertmanager has no env substitution, so Compose renders the receiver URL into a temporary copy at start. See ADR 0028 and `docs/operations/`. |
| 2026-12-06 | Exception resolution writes `resolution_notes`/`resolved_by`/`resolved_at` on the exception row, happens once (`409` afterwards), and is guarded by `@Version`. The operator comes from `X-Operator-Id` until JWT exists. | Rule 11 of §11 needs resolution audited; a write-once row is the smallest honest audit trail. The header is an identity placeholder, not authorization, and is documented as such. See ADR 0005. |

| 2026-12-07 | Gateway routing uses **Spring Cloud Gateway Server MVC** (`spring-cloud-starter-gateway-server-webmvc`, Spring Cloud 2025.0.3) inside the existing servlet gateway; the Kubernetes Ingress forwards external traffic only to the gateway, and backend Services are ClusterIP. | The gateway is already a Spring MVC servlet app with servlet security and a Redis rate limiter, so the MVC variant adds routing without a WebFlux rewrite. Spring Cloud 2025.0.x is the release train for Boot 3.5.x; the gateway owns authentication, filters, rate limiting and correlation ids, while the Ingress owns external entry and TLS. Backends must not be reachable directly, so only the gateway is exposed. See ADR 0011. |
| 2026-12-07 | A payment that settles after its transaction was cancelled is compensated through `RefundRequested` / `PaymentRefunded`: the payment becomes terminal `REFUNDED` and the transaction stays `CANCELLED` with `refundedAt`. | Cancellation was allowed only from `CREATED` at the time, so the race was real and previously left a manual refund; ADR 0024 later added `PROCESSING` cancellation and a `SUCCESS` refund endpoint. Choreographed events keep the outbox/no-dual-write rules and reuse the gateway adapter's circuit breaker; deterministic refund references and `processed_events` make replay safe. See ADR 0012. |
| 2026-12-08 | Outbox publish retries are bounded by `finflow.outbox.max-publish-attempts` (default 100). The attempt that reaches the budget marks the row terminal `FAILED`, increments `finflow.outbox.failed` and logs at ERROR; `FAILED` rows are retained, not polled, and were requeued by SQL until ADR 0024 added the audited ADMIN endpoint. | An unbounded retry loop left an unpublishable event `PENDING` forever with only a WARN line, so a stuck financial event was invisible. A visible terminal state plus a metric is the alert path; retaining the row keeps the event history, and requeueing is safe because consumers dedupe by the outbox event id. See ADR 0013. |
| 2026-12-08 | The reconciliation service publishes `ReconciliationExceptionOpened` per exception through its own outbox; `notification-service` consumes `reconciliation-events` in group `notification-service`, dedupes by event id, stores one notification per event and delivers it with bounded retries; ADR 0024 replaced the simulated-only sender with webhook/Spring Mail adapters and added `notification-events` receipts (no in-repo consumer). | Operators had no signal for a non-match, and the sixth deployable had to exist for the architecture to be true. An event per exception keeps reconciliation and notification independent and lets the outbox absorb a notification outage; the unique `event_id` plus `processed_events` makes duplicate delivery harmless. See ADR 0014. |
| 2026-12-09 | Projection rebuild is ADMIN-only, audited in `projection_rebuild_audit` (Flyway `V4`), clears the projection and dedupe tables in one transaction and replays `transaction-events` through the normal projector. The gateway declares `Path=/api/v1/admin/projection/**` before `Path=/api/v1/admin/**`. | A rebuild is a destructive administrative action, so the caller and outcome must be attributable, and a `STARTED` row written before the clear makes an interrupted rebuild visible. Replaying through the existing projector keeps the rebuild identical to normal consumption, and dedupe by event id makes a second rebuild converge. The MVC gateway picks the first matching route, so the more specific path must precede the payment-admin path; a route-definition test guards the order. See ADR 0016. |
| 2026-12-09 | Every published event has a complete `DomainEvent` wire fixture under `common/event-contracts/src/test/resources/contracts/`; the schema test parses it, binds the payload record, requires an identical serialized tree, rejects unknown envelope fields and fails when an `EventTypes` constant has no fixture. | Producers and consumers share one module, so a rename compiles but breaks old events. A Pact broker would add infrastructure for no extra protection here; checked-in fixtures make a wire change explicit and run in the normal test suite. See ADR 0017. |
| 2026-12-09 | An identical investigation `(exceptionId, retrievalRole, question)` reuses the latest non-degraded answer inside `AI_CACHE_TTL` (default 10 minutes), writes its own audit row with `cached=true` and does not re-embed or call the model. Degraded answers are never reused; the role is part of the SHA-256 key. | Repeated operator questions were paying for embedding and the model twice. Auditing every request is a §8 requirement, so a cache hit still records a row; excluding degraded answers lets a recovered model answer immediately, and the role in the key prevents an admin-only source list from being served to an operator. See ADR 0018. |
| 2026-12-09 | Knowledge documents carry explicit roles in `knowledge_document_roles` (Flyway `V3`); upload accepts `roles` (default `OPERATOR,ADMIN`), and every retrieval query joins the caller's role. Existing documents are backfilled to both roles and there is no role-less search overload. | §8/§11 require role-restricted retrieved data. Filtering in Java after ranking would still load restricted chunks and future callers could forget it, so the restriction is in the SQL join and in the service signature. See ADR 0019. |
| 2026-12-09 | PDF ingestion uses Apache PDFBox 3 (Apache-2.0) to extract the text layer in memory, then runs the same chunking/embedding path as Markdown and text. A PDF with no extractable text is rejected with `400`; uploaded bytes are never written to disk. | Rule 6 required owner approval for a parsing dependency; PDFBox is the reference Apache-2.0 implementation and adds no service or runtime. In-memory extraction avoids a temporary-file store, and refusing an empty text layer prevents a scanned document from becoming invisible knowledge. See ADR 0020. |
| 2026-12-09 | Exception assignment and the `IGNORED` closing state are explicit endpoints (`PATCH .../{id}/assignment`, `PATCH .../{id}/ignore`), not free-form status edits. Both require `OPERATOR`/`ADMIN`, are allowed only while the exception is `OPEN`, and record the JWT subject. | Operations needed to route a queue item and to close a known-benign exception without pretending it was fixed. Keeping them separate from resolution preserves the meaning of `RESOLVED` and the audit trail; the optimistic version makes a concurrent resolve/assign conflict visible as `409`. See ADR 0021. |
| 2026-12-09 | Every consumer service owns a fixed-topic DLT replay endpoint for the topic it consumes: payment and reconciliation replay `transaction-events.DLT`, transaction replays `payment-events.DLT`, notification replays `reconciliation-events.DLT`. Paths name the dead-letter topic (`/api/v1/admin/dlt/transaction-events/replay`), each is ADMIN-only, and each record is audited in that service's `dlt_replay_audit`. | Leaving replay as SQL or a manual console step makes recovery unauditable and easy to get wrong. A fixed topic removes the "replay anything" failure mode; because each consumer dedupes by event id, republishing is safe even when two services can replay the same shared DLT topic. Gateway routes are specific paths ordered before `/api/v1/admin/**`. See ADR 0022. |
| 2026-12-09 | Backlog completion: per-service audited outbox requeue; cancel from `PROCESSING` and a `SUCCESS` refund endpoint; notification receipt outbox and real webhook/Spring Mail adapters; `SettlementBatchCompleted`; deterministic aggregate AI questions; RFC 4180 CSV quoting and header reordering; `docs/database/`; graceful shutdown. | These were the remaining open implementation gaps. Each change keeps state changes deterministic, writes events through an outbox, and makes administrative actions attributable. Conditional pooler/multi-tenancy work remains out of scope. See ADR 0024. |
| 2026-12-12 | A `RESOLVED` or `IGNORED` exception can be reopened to `OPEN` through `PATCH /api/v1/reconciliation/exceptions/{id}/reopen` with a required `reason`. The action clears `resolutionNotes`, `resolvedBy` and `resolvedAt` on the row and writes `reconciliation_exception_reopen_audit` (Flyway `V7`) with the previous status, reason, operator and time. | A wrong resolution previously needed a database edit or a new exception, which breaks the audit story. Clearing the row alone would erase who closed it and why, so the transition is recorded separately; requiring a state check plus `@Version` keeps a reopen race with a close visible as `409`. See ADR 0026. |
| 2026-12-16 | The platform stays single-tenant: no tenant column, tenant claim or tenant rate limit. | The owner chose to keep the current single-tenant scope instead of building multi-tenancy for a portfolio/reference implementation. One database per service, tokens, event contracts and the per-caller rate limit all assume one organisation; multi-tenancy would touch all of them. If the project pivots toward SaaS, it needs its own ADR and migration plan. See ADR 0029. |
| 2026-12-16 | The owner accepted the ten labelled reference answers as written; results are quoted as point agreement with the reviewed label set (`2026-12-16.1`), not as accuracy. | The owner reviewed the labels and chose the conservative wording. The set is ten cases with 30 required points, so its score is agreement with those reference answers, not an accuracy measure. |
| 2026-12-17 | Refresh tokens and access-token revocation are implemented at the gateway: two RS256 token types separated by `token_use`, 15-minute access tokens and 8-hour refresh tokens by default, refresh rotates the pair and revokes the old refresh token atomically, logout revokes the presented pair, and the gateway checks a Redis deny list of revoked token ids. Backends stay stateless; refresh and logout fail closed with `503` when Redis is down, login and normal requests do not need Redis. | The owner chose to close the gap ADR 0023 had left open. Self-contained refresh tokens keep login free of Redis; short access tokens bound the exposure if the per-request deny-list check cannot reach Redis; checking revocation at the gateway keeps every backend stateless and avoids a new dependency on the request path of five services. Logout revokes one pair, not every session. See ADR 0030. |
| 2026-12-17 | The chat call caps output at 512 tokens (`AI_CHAT_MAX_TOKENS`) and sets Ollama `repeat_penalty` to 1.3 (`AI_CHAT_REPEAT_PENALTY`); the live harness sends the same options. | On `amount-mismatch-small` llama3.2 fell into a repetition loop in `possibleCauses` that ran until the client timeout (300 s) in all three 2026-12-14 labelled runs. The cap ends a runaway generation and the penalty makes the loop unlikely; on 2026-12-17 the case parsed and met its three points in 4.3 s. |
| 2026-12-12 | AI evaluation is split in two: a versioned corpus plus a deterministic parser/grounding rubric gates CI, and a live Ollama run is an opt-in recording run that writes `target/ai-eval/report.json`. The corpus result is reported as rubric cases passed, never as model accuracy. | Hosted CI has no model server, and rule 9 forbids an unmeasured accuracy claim. The parser contract and the no-invented-facts guard are deterministic and worth gating; answer quality needs a fixed model and human inspection, so it stays a documented external run. See ADR 0025. |
| 2026-12-13 | The live evaluation builds its prompt with `InvestigationPromptInputs`, the same class production uses, and scores answers with a rubric-only `evaluateContent` beside the grounding check. Prompt v3 adds a completeness rule; corpus `2026-12-12.3` targets it. The first v3 live run passed 4/10 and omitted the reference and amounts; after the prompt required them, the final run passed 8/10 with 0 grounding violations and every summary naming the reference and both amounts. | The live helper had its own formatting and omitted the `batch` and `raised at` facts, so earlier runs evaluated a prompt production never sent. A rubric-only check separates content completeness from parser acceptance and from grounding. The rubric is a completeness proxy, not an accuracy measure, so the run's numbers are reported as rubric and grounding results only. See ADR 0025 revision. |

---

## 16. Documentation Requirements

**README.md must contain:** problem statement, architecture diagram, tech stack, how to run locally, sample API requests, database schema, Kafka event flow, AI/RAG architecture, testing strategy, performance benchmark results (measured only).

**ADRs to write (`docs/decisions/`):**
1. Why Kafka instead of synchronous REST between services
2. Why transactional outbox
3. Why PostgreSQL + pgvector
4. Why separate database ownership per service
5. How duplicate event processing is prevented

---

## 17. How Agents Should Work in This Repo

### Before starting a task
1. Read this file and the relevant section(s).
2. Check the Progress Tracker for current focus.
3. Confirm the task fits within a single service/feature slice. If it's larger, propose a breakdown first.

### While working
- Make small, reviewable changes; keep the build green.
- Follow Section 1 rules and Section 10 conventions.
- Write tests alongside code (unit + Testcontainers integration for anything touching DB/Kafka).
- Add/modify Flyway migrations rather than editing applied ones.
- Prefer asking over guessing when requirements are ambiguous or a new dependency seems necessary.
- Do **not** generate all six services in one session.

### Definition of Done (per feature)
- [ ] Code compiles; existing tests pass
- [ ] New unit tests and (where relevant) integration tests added
- [ ] Failure paths handled (timeouts, duplicates, unavailable dependencies)
- [ ] Flyway migration included if schema changed
- [ ] OpenAPI annotations/docs updated for API changes
- [ ] Idempotency and outbox rules respected for event-related work
- [ ] Progress Tracker / ADR updated if applicable
- [ ] No secrets, no fabricated metrics

### Useful commands (update as the project evolves)
```bash
# Build everything
mvn clean verify

# Build one service
mvn -pl services/transaction-service -am clean verify

# Start local infrastructure + services
docker compose up -d

# Run tests for one module
mvn -pl services/payment-service test
```

---

## 18. Resume Alignment (owner use)

Resume bullets for this project are **targets, not current claims**. Only features that are implemented *and* tested may be listed, and any metrics must come from real measurements.

**Target bullets (use only once verified):**
- Designed and developed an event-driven fintech transaction processing platform using Java 21, Spring Boot and microservices to manage payment lifecycles and settlement reconciliation.
- Implemented asynchronous communication with Apache Kafka, transactional outbox, idempotent consumers, retries and Dead Letter Queues to improve event-processing reliability.
- Developed a reconciliation engine to ingest settlement records, match transactions and identify amount mismatches, missing records and duplicates.
- Implemented resilience using circuit breakers, optimistic locking, Redis caching and fault-tolerant processing.
- Integrated an AI operations assistant using Spring AI and RAG to investigate transaction exceptions from operational documentation and contextual data.
- Containerized services with Docker and deployed on Kubernetes with CI/CD via GitHub Actions.
- Implemented monitoring and observability using Prometheus, Grafana and OpenTelemetry.

**Interview topics this project should prepare the owner for:** Java (collections, concurrency, CompletableFuture, JVM), Spring Boot (DI, transactions, filters, security), microservices (boundaries, consistency), Kafka (partitions, offsets, consumer groups, retries, DLQ), SQL (indexing, execution plans, isolation levels), Hibernate (N+1, lazy loading, optimistic locking), distributed systems (saga, outbox, idempotency), Redis (caching, TTL, invalidation), Kubernetes (pods, deployments, probes), AI (embeddings, RAG, vector search, hallucinations).

---

## 19. Open Questions / Assumptions

_Agents: list unresolved questions here instead of silently guessing._

- Idempotency key scope — **decided**: per customer, `UNIQUE (customer_id, idempotency_key)` (ADR 0002).
- Cancellation states — **updated (ADR 0024)**: `CANCELLED` is terminal and reachable from `CREATED` or `PROCESSING` through `POST /transactions/{id}/cancel`; a settled `SUCCESS` transaction is cancelled through `POST /transactions/{id}/refund`, which also requests compensation. The original `CREATED`-only decision is ADR 0002.
- `/api/v1/transactions/{id}/events` — **implemented** in Milestone 4: it lists the aggregate's outbox rows,
  including events still waiting for Kafka.
- Outbox publish failures — **handled (Milestone 17)**: retries are bounded by
  `finflow.outbox.max-publish-attempts`; a row that spends the budget becomes terminal `FAILED`, is observable
  through `finflow.outbox.failed` and the ERROR log, and stops being polled. A `FAILED` row is retained and can be
  requeued by an ADMIN through `/api/v1/admin/outbox/{owner}/requeue`; every attempt is audited in
  `outbox_requeue_audit` (ADR 0024).
- Cancel racing an in-flight payment — **handled (Milestone 17)**: if a payment settles after the cancel, the
  Transaction Service publishes `RefundRequested`, the Payment Service refunds it (`SUCCEEDED → REFUNDED`,
  `PaymentRefunded`), and the transaction records `refundedAt` while staying `CANCELLED`. Cancelling a
  `PROCESSING` transaction is implemented; a settled transaction is refunded through the user-initiated
  `POST /transactions/{id}/refund` endpoint. See ADR 0012 and ADR 0024.
- Dead-letter replay — **implemented for every consumer (Milestones 16 and 19)**: ADMIN-only endpoints replay
  the topic each service consumes (`payment-events.DLT` in transaction, `transaction-events.DLT` in payment and
  reconciliation, `reconciliation-events.DLT` in notification), auditing each record in that service's
  `dlt_replay_audit`. Consumers dedupe by event id, so replay is idempotent on the business side. ADR 0022.
- `reconciliation-events` — **published (Milestone 17)**: each run writes one `ReconciliationExceptionOpened`
  per exception through the reconciliation outbox, and `notification-service` consumes it idempotently. Each run
  also publishes one `SettlementBatchCompleted` to `settlement-events` with the match counts (ADR 0024).
- `notification-events` — **produced (ADR 0024)**. A terminal delivery writes `NotificationSent` or
  `NotificationDeliveryFailed` through the notification outbox. Nothing consumes the topic in this repository;
  the contract is stable for an external consumer.
- Internal-transaction projection rebuild — **implemented and tested (Milestone 17)**:
  `POST /api/v1/admin/projection/rebuild` (ADMIN) audits every attempt in `projection_rebuild_audit` (Flyway
  `V4`) with the caller and outcome, clears `internal_transactions` and `processed_events` in one transaction,
  then replays `transaction-events` from the beginning with a temporary consumer group. Replaying the same topic
  converges on the same projection. The gateway routes `/api/v1/admin/projection/**` before the generic
  payment-admin route (guarded by a route-definition test). See ADR 0016.
- PostgreSQL connection budget under HPA — **addressed (Tier 1)**. Each DB-backed service now caps its Hikari
  pool at `DB_POOL_MAX` (default 5, `DB_POOL_MIN` 2) via `spring.datasource.hikari`, PostgreSQL runs with
  `max_connections=150` / `shared_buffers=256MB` (compose and the k8s StatefulSet), and the HPA `maxReplicas`
  were lowered (transaction/payment/reconciliation 4, AI/gateway/notification 3) so the worst case (21 pods × 5
  = 105 connections) stays below the limit with headroom for admin/monitoring connections. The 300 s scale-down
  degradation is mitigated but not eliminated; a pooler remains an option if measured demand exceeds it. See
  `docs/performance/load-test-2026-12-07.md` and ADR 0010.
- Settlement CSV — **quoted fields and header order supported (ADR 0024)**. A quoted field may contain commas,
  newlines and doubled quotes; a header row may be in any order. Without a header the canonical five-column order
  is required, and the column names themselves are fixed.
- Exception resolution — **authorized (Milestone 8)**: `PATCH /api/v1/reconciliation/exceptions/{id}` requires
  `OPERATOR`/`ADMIN` and stores the JWT subject as `resolved_by`. `X-Operator-Id` is no longer read by the
  controller; a stale header in an older test is ignored.
- Exception lifecycle — **assignment, `IGNORED` and reopen implemented**: `PATCH .../{id}/assignment` sets
  `assignedTo` on an `OPEN` exception, `PATCH .../{id}/ignore` closes it as `IGNORED` with notes and the JWT
  subject as `resolvedBy`, and `PATCH .../{id}/reopen` returns a `RESOLVED` or `IGNORED` exception to `OPEN` with
  a required `reason`. Reopen clears the resolution fields and writes `reconciliation_exception_reopen_audit`
  (Flyway `V7`) with the previous state, reason, operator and time in the same transaction. Every action answers
  `409` in a state that does not allow it; the optimistic `version` moves on each write. See ADR 0021 and 0026.
- PDF/Markdown ingestion — **implemented (Milestone 19)**: Markdown, plain text and PDF are accepted. PDF text is
  extracted in memory with Apache PDFBox 3 (Apache-2.0), chunked and embedded through the same path; a PDF with no
  extractable text layer is rejected with `400`. See ADR 0020.
- Ollama chat and embedding models — **decided**: chat `llama3.2` (temperature 0.1), embeddings
  `nomic-embed-text` at 768 dimensions, both recorded in ADR 0006. Changing the embedding model needs a migration
  because `vector(768)` is fixed.
- AI answer quality — **harness implemented (ADR 0025)**. A versioned corpus and `InvestigationEvaluationTest`
  check the parser contract, required facts/actions, forbidden text and grounding of every amount, reference and
  status in CI; the measured result is `10/10 rubric cases passed` on corpus `2026-12-12.5`. That result is not an
  accuracy score: the answers are constructed fixtures. The first live prompt-v3 run passed 4/10 and left out the
  reference and amounts; after the prompt was tightened, two consecutive live runs passed 8/10 each with 0
  grounding violations, with every summary naming the reference and both amounts. An answer that contradicts a
  recorded amount is now discarded by `AnswerFactChecker` and replaced with the deterministic fallback. No
  live-model accuracy has been measured, so none is claimed. See `docs/evaluation/README.md`.
- Authentication is RS256: the gateway and the AI assistant sign, the other four services verify with the public
  key only. An external IdP remains the production target. See ADR 0007 and `docs/operations/secrets.md`.
- Refresh tokens and revocation — **implemented (2026-12-17, ADR 0030)**: access tokens carry `token_use=access`
  and live `JWT_TTL` (default `PT15M`); refresh tokens carry `token_use=refresh` and live `JWT_REFRESH_TTL`
  (default `PT8H`). The shared decoder rejects refresh tokens on every API. `POST /api/v1/auth/refresh` rotates
  the pair and revokes the old refresh token atomically; `POST /api/v1/auth/logout` revokes the presented access
  and refresh tokens. Revoked token ids are kept in Redis until the token expires; refresh and logout answer `503`
  if Redis is down, while login and normal requests do not need Redis. Backend services stay stateless and the
  gateway enforces revocation; logout revokes one pair, not every session. An external IdP remains the production
  target.
- Gateway routing — **implemented** (Milestone 16): `spring-cloud-starter-gateway-server-webmvc` routes
  `/api/v1/transactions|payments|admin|settlements|reconciliation|ai` to the owning service, authenticates the
  bearer token, applies the Redis rate limit and adds `X-Correlation-Id` on the same servlet path. The Ingress
  forwards external traffic only to the gateway; backend Services are ClusterIP and their Compose ports are
  loopback-only (local development and monitoring). See ADR 0011.
- The user directory is configuration (`AUTH_*` env vars with BCrypt hashes), not a table: no password policy,
  lockout, user management or self-service.
- Retrieved AI context — **filtered per role (Milestone 18)**: `knowledge_document_roles` (Flyway `V3`) scopes a
  document to `OPERATOR`, `ADMIN` or both (default both), upload accepts `roles`, and every search/investigation
  query joins the role. An operator's sources cannot contain an admin-only runbook, and the investigation cache
  key includes the role so a cached admin answer is not reused for an operator. See ADR 0019.
- Kubernetes manifests — **applied and verified on minikube** (v1.39.0 with the docker driver, Kubernetes
      v1.37.0, `metrics-server` and `ingress` addons): all pods Ready, the HPAs report CPU, the Ingress routes to the
gateway. Three probe defects were found and fixed (PostgreSQL liveness killing first-time init, Kafka's slow
JVM readiness script, the Spring services' startup budget). HPA scale-out under load is now exercised
(2 → 5 transaction pods) and exposed the PostgreSQL connection-budget issue above; that issue is now addressed
by capping Hikari pools at 5, raising `max_connections` to 150 and capping HPA `maxReplicas`. **Pod-kill recovery**
was exercised (deleted both transaction-service pods; replacements reached Ready and the deployment stayed
available via the surviving old ReplicaSet during rollout). **Rolling update** was exercised
(`kubectl rollout restart deployment/transaction-service`); with the connection-budget fix in place the new
ReplicaSet reached Ready and the rollout completed instead of crashing on `FATAL: sorry, too many clients already`.
Only transaction-service was rebuilt/redeployed for this verification; the other services keep their previous
images and pick up the Hikari/postgres/HPA changes on their next build. The gateway now routes `/api/v1` behind the Ingress.
- GitHub Actions — the three workflows have now executed against the remote on branch `main` and the run was
  green, so milestone 13 is ticked. Future pushes re-run `build.yml`, `test.yml` and `docker-publish.yml`.
- Load tests — **two measured reports exist**: `docs/performance/load-test-2026-12-06.md` (client-paced
  ~30 req/s on Compose), `docs/performance/load-test-2026-12-07.md` (saturation on Kubernetes, ~23 req/s
  plateau) and `docs/performance/reconciliation-2026-12-08.md` (all-unmatched batch: 751 rows/s at 5k, 799–944
  rows/s at 10k). AI investigation latency is measured separately and is a single-host, sequential number
  (`docs/performance/ai-2026-12-14.md`); the 2026-12-17 concurrency measurement
  (`docs/performance/ai-concurrency-2026-12-17.md`) shows one model answer per batch and 20 s fallbacks for the
  rest at 2, 4 and 8 concurrent calls (15 measured calls on one host, one Ollama container). That is a
  fallback/latency result, not a throughput claim for a scaled deployment.
- Circuit-breaker policy — **decided** (ADR 0008 revision): a transient failure never settles a payment, the
  attempt number advances so retries are real new attempts, and an open circuit is a retry/`503` rather than a
  declined payment. A payment parked `PENDING` after its event dead-letters is **recoverable** through
  `POST /api/v1/payments/{id}/retry`, which is not bounded by the automatic attempt budget because that budget
  was spent by the automation itself (a `FAILED` payment stays bounded; a `SUCCEEDED` one answers `409`). DLT
  replay for the other consumers is still manual tooling, and an operator retry racing the consumer is only
  guarded by `@Version` plus the gateway's idempotency key.
- `notification-service` — **implemented and tested (Milestone 17)**: consumes `reconciliation-events` in group
  `notification-service`, stores notifications in `finflow_notification`, simulates delivery with bounded retries
  and DLT, and serves read-only history. Compose, gateway, Prometheus and Kubernetes manifests are wired. The
  Compose runtime was exercised on 2026-12-09: readiness returned `200`, the consumer joined all three
  partitions, and producing the same `ReconciliationExceptionOpened` event twice created exactly one `SENT`
  notification and one processed-event marker. Delivery is a JSON webhook when `NOTIFICATION_WEBHOOK_URL` is
  set, Spring Mail when `NOTIFICATION_EMAIL_FROM` and `SPRING_MAIL_HOST` are set, and a logged simulated delivery
  otherwise; a terminal outcome publishes a receipt event (ADR 0024).
- GitHub remote — **created** (`origin` -> `https://github.com/anandadhikari/finflow-ai.git`, branch `main`) and
  the three workflows have run green, so Milestones 1 and 13 are ticked.
- Kafka **consumer-side spans are enabled** (Milestone 16) on the listener containers of transaction, payment,
  reconciliation and notification (observation registry + `setObservationEnabled(true)`), alongside the producer
  send spans. One producer → broker → consumer trace was captured and inspected on 2026-12-13 (trace
  `861559927f823017321606072a526023`: `payment-events send` in the payment outbox publisher and
  `payment-events receive` in the transaction consumer), and a gateway → transaction HTTP trace was inspected too.
  The check also found a limit: the outbox publisher started a new trace, so one trace did not run from the HTTP
  request to the consumer. That gap was closed on 2026-12-14 by `TraceProvider` storing the request trace in the
  outbox row: one Compose trace then held the HTTP spans, `outbox.publish TransactionCreated`, both Kafka sends
  and the consumer spans of payment, reconciliation and transaction. See
  `docs/observability/end-to-end-trace-2026-12-13.md`.
- Grafana ships one provisioned dashboard and no alert rules; alerting needs a target service and an on-call
  story this project does not have.
- Spring Boot 3.5 OSS support ended June 2026. Staying on 3.5.16 is deliberate (ADR 0001). Moving to Boot 4 would also move Spring AI to 2.x and needs an explicit `AGENTS.md` change.
