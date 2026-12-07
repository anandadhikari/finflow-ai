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

**Milestones (14 / 15)**

- [ ] 1. Create GitHub repository and Maven parent project
      Local parent POM and `common/event-contracts` build and test. GitHub remote is not created, so this milestone stays open.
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
      `services/api-gateway` issues HS256 tokens (`POST /api/v1/auth/token`) for a BCrypt user directory supplied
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
      publishing services create a span per Kafka send with W3C headers, and sampling/export are properties. Consumer
      spans are not created yet (custom listener factories) and are recorded as an open question. Covered by tests
      asserting the metrics endpoint and its `application` tag. See ADR 0009.
- [x] 12. Dockerize services and deploy to Kubernetes
      `infrastructure/docker/service.Dockerfile` builds any of the five services from the repository root
      (`--build-arg SERVICE=<module>`); every container listens on `SERVER_PORT=8080` and keeps the documented host
      ports. `docker compose --profile app up -d --build` runs the five services with PostgreSQL, Kafka (two
      advertised listeners, host + in-network) and Redis; the `observability` profile adds Prometheus, Grafana and
      the collector. `infrastructure/kubernetes/` has the namespace, ConfigMap, Secret template, PostgreSQL/Kafka
      StatefulSets with PVCs, Redis, the five Deployments/Services with requests, limits and startup/readiness/
      liveness probes, five HPAs and an Ingress. Probes target the health groups, not the aggregate, because the
      aggregate reports optional dependencies (Redis) that must not eject a pod. All five images build, the gateway
      image was run (probes and metrics `200`, aggregate honestly `503` without Redis), and the manifests are
      YAML-validated — **not applied: no cluster is available**. See ADR 0010.
- [ ] 13. Add GitHub Actions CI/CD
      Three workflows exist in `.github/workflows/`: `build.yml` (reactor package, jars uploaded), `test.yml`
      (`mvn verify` with the runner's Docker for Testcontainers, surefire reports uploaded on failure) and
      `docker-publish.yml` (matrix over the five services, GHCR tags on `v*`). **They have never run**: the
      repository has no GitHub remote yet (milestone 1), so this item stays unticked until a real run is green.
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
      `docs/performance/load-test-2026-12-06.md`. Maximum throughput, reconciliation throughput and AI latency
      remain unmeasured and are not claimed.

**Current focus:** _Milestones 2-12, 14 and 15 are complete. Milestone 13 (CI) is written but awaits a GitHub remote,
which is the owner's action (milestone 1); the Kubernetes manifests likewise await a cluster._
**Last updated:** _2026-12-06 — Ran the k6 load test against the containerised stack and recorded the measured
latency, throughput and saga outcomes, alongside the container/Kubernetes work (ADR 0010) and the architecture and
API documentation._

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
| 2026-12-06 | Exception resolution writes `resolution_notes`/`resolved_by`/`resolved_at` on the exception row, happens once (`409` afterwards), and is guarded by `@Version`. The operator comes from `X-Operator-Id` until JWT exists. | Rule 11 of §11 needs resolution audited; a write-once row is the smallest honest audit trail. The header is an identity placeholder, not authorization, and is documented as such. See ADR 0005. |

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
- Cancellation states — **decided**: `CANCELLED` is terminal and reachable only from `CREATED` (ADR 0002). Cancelling a `PROCESSING` transaction needs the payment saga and is not implemented.
- `/api/v1/transactions/{id}/events` — **implemented** in Milestone 4: it lists the aggregate's outbox rows,
  including events still waiting for Kafka.
- Cancel racing an in-flight payment — **not handled**. Cancellation is allowed only from `CREATED`, but a
  payment can settle after the cancel; the Transaction Service logs it and keeps `CANCELLED`, and no refund or
  compensating event is published. A `PaymentRefunded` compensation path is future work.
- Dead-letter replay — the DLT is written but there is no authorized, audit-logged replay action yet
  (Milestone 4 requirement recorded in §4); replay is manual Kafka tooling for now.
- `reconciliation-events` — **not published yet**. The reconciliation engine records results and exceptions but
  nothing consumes them, so no outbox/producer was added to this service. It arrives with the notification and
  AI services.
- Internal-transaction projection rebuild — the table can be rebuilt from `transaction-events`, but no replay
  command or endpoint exists yet. Today a fresh volume simply replays the retained topic.
- Settlement CSV has no quoted fields and a fixed column order; a source that needs quoting or a different
  layout requires a parser change rather than configuration.
- Exception resolution is **not authorized** yet: `X-Operator-Id` is a placeholder that anyone can send. Real
  authentication and role checks arrive with Milestone 8; the stored value already has the final shape.
- `IGNORED` is accepted by the `reconciliation_exceptions` check and the enum, but no endpoint sets it. Closing
  an exception as "expected" would be a small follow-up slice if operations needs it.
- `assigned_to` is stored and returned but no endpoint assigns an exception, so it is always null today.
- Ollama chat and embedding models — **decided**: chat `llama3.2` (temperature 0.1), embeddings
  `nomic-embed-text` at 768 dimensions, both recorded in ADR 0006. Changing the embedding model needs a migration
  because `vector(768)` is fixed.
- PDF/Markdown ingestion — **only Markdown and plain text are ingested**. PDF extraction needs a parsing
  dependency (rule 6), so it is not implemented rather than half-built.
- AI answer quality — no golden question/answer set and no evaluation has been run, so no accuracy claim is made
  anywhere.
- Authentication is HS256 with a **shared secret**, so any service holding `JWT_SECRET` could mint an ADMIN
  token. Production would use RS256 (private key only in the issuer) or an external IdP. See ADR 0007.
- No refresh tokens and no revocation: a token is valid until it expires (`JWT_TTL`, one hour by default).
- The gateway issues tokens but does **not route** yet; routing, rate limiting and ingress are part of the
  deployment milestone, and services are still reached on their own ports.
- The user directory is configuration (`AUTH_*` env vars with BCrypt hashes), not a table: no password policy,
  lockout, user management or self-service.
- Retrieved AI context is **not filtered per role**; every operator sees every runbook excerpt.
- Kubernetes manifests — **written and YAML-validated, never applied**. No cluster or kubectl context exists on
  the development machine, so probes, HPAs, the Ingress and the StatefulSets have not been exercised. The gateway
  image was run with Docker and its probe endpoints answered `200`.
- GitHub Actions — the three workflows have **never executed**, because the repository has no remote. A green CI run
  is required before milestone 13 can be ticked.
- Load tests — **one run exists** (`docs/performance/load-test-2026-12-06.md`), client-paced at ~30 req/s on a
  single host. Maximum throughput, reconciliation throughput, consumer lag under load and AI latency are still
  unmeasured and must not be quoted.
- Circuit-breaker policy — **decided** (ADR 0008 revision): a transient failure never settles a payment, the
  attempt number advances so retries are real new attempts, and an open circuit is a retry/`503` rather than a
  declined payment. A payment parked `PENDING` after its event dead-letters is **recoverable** through
  `POST /api/v1/payments/{id}/retry`, which is not bounded by the automatic attempt budget because that budget
  was spent by the automation itself (a `FAILED` payment stays bounded; a `SUCCEEDED` one answers `409`). DLT
  replay for the other consumers is still manual tooling, and an operator retry racing the consumer is only
  guarded by `@Version` plus the gateway's idempotency key.
- `notification-service` — in the target architecture only; not built. Nothing consumes `reconciliation-events` or
  `notification-events` yet.
- GitHub remote — **not created**. Needs the owner's GitHub account before Milestone 1 can be closed.
- Kafka **consumer-side spans are not created**: the listener factories are custom and observation is not enabled
  on them, so a trace ends at the producer. The event envelope's own `traceId`/`spanId` is the current correlation
  link between an event and the request that committed it (ADR 0009).
- Grafana ships one provisioned dashboard and no alert rules; alerting needs a target service and an on-call
  story this project does not have.
- Spring Boot 3.5 OSS support ended June 2026. Staying on 3.5.16 is deliberate (ADR 0001). Moving to Boot 4 would also move Spring AI to 2.x and needs an explicit `AGENTS.md` change.
