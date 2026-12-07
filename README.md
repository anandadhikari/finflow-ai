# FinFlow AI

Event-driven fintech backend that processes payments asynchronously, and later reconciles settlements against
internal transactions and uses a local LLM with RAG so operations staff can investigate exceptions.

The LLM is advisory only. Java code owns transaction status, amounts, and reconciliation results.

This repository is a portfolio project for Senior Java Backend / SDE-2 practice. It is not a production
payments system, and it does not claim production traffic or benchmark numbers.

## Implementation status

Verified on 2026-12-06 with `mvn clean verify` (see **Testing** for what actually ran):

- Maven multi-module parent on Java 21 and Spring Boot 3.5.16
- **API Gateway** (`services/api-gateway`): issues JWT access tokens for the demo user directory and applies a
  Redis-backed one-minute rate limit per caller (`429` with `Retry-After`); every service validates the token
  itself through `common/security` (signature, issuer, expiry, `roles` claim)
- Shared Kafka contract module `common/event-contracts`: event envelope, payload records, topic names, trace
  context, canonical JSON mapper, with unit tests
- **Transaction Service** (`services/transaction-service`): idempotent create, get, paginated search, cancel,
  event history, Flyway `transactions` + `outbox_events` + `processed_events` schema, transactional outbox
  publisher, and a consumer that applies payment outcomes
- **Payment Service** (`services/payment-service`): consumes `transaction-events`, owns `payments`,
  `payment_attempts`, `outbox_events` and `processed_events`, charges a deterministic simulated gateway behind a
  Resilience4j circuit breaker, retries bounded attempts, publishes payment events through its own outbox
- **Reconciliation Service** (`services/reconciliation-service`): strict settlement CSV ingestion, a
  deterministic matching engine (amount/currency mismatch, missing internal transaction, missing settlement
  record, duplicate reference, pending transaction, pending settlement), idempotent uploads and runs, and
  batch results with paging and filtering. Matches against `internal_transactions`, a projection fed by
  `transaction-events`, never another service's schema
- **Exception work queue** in the Reconciliation Service: paginated listing filtered by `status`, `severity`,
  `category` and `batchId`, and a one-shot resolution that records the operator, timestamp and notes
  (optimistic locking makes concurrent resolutions   a `409`, not a silent overwrite)
- **AI Assistant Service** (`services/ai-assistant-service`): runbook ingestion into pgvector, cosine-similarity
  search, and an LLM-assisted investigation that combines verified facts with retrieved excerpts. Answers are
  validated as JSON, sources are attached by Java, and an unavailable or misbehaving model degrades to a
  deterministic fact-only answer instead of failing
- Bounded Kafka retries with a dead-letter topic per consumed topic, and idempotent consumers keyed by event id
- Local PostgreSQL 16, Kafka (single-node KRaft) and Redis in `docker-compose.yml`, plus Prometheus,
  Grafana and an OpenTelemetry collector under the `observability` profile
- Prometheus metrics on every service and OpenTelemetry tracing (HTTP spans and Kafka send spans), described in
  **Observability**
- Unit tests plus Testcontainers integration tests against PostgreSQL 16 and Kafka
- **One container image definition** for all five services, a Compose `app` profile that runs the services next to
  PostgreSQL, Kafka and Redis, and Kubernetes manifests (namespace, ConfigMap, Secret template, StatefulSets,
  Deployments with requests/limits and health-group probes, HPAs, Ingress) — see **Docker images** and
  **Kubernetes** below
- **CI workflows** (`.github/workflows`): package, `mvn verify` and a GHCR image matrix; committed but never run,
  because the repository has no GitHub remote yet
- **Documentation**: `docs/architecture/README.md` (Mermaid: containers, event flow, saga, reconciliation, outbox,
  deployment) and `docs/api/README.md` (every implemented endpoint, auth, roles, error shape)

Not implemented or not yet exercised: GitHub remote, notification service, Kafka consumer spans, capacity and
reconciliation load testing (one client-paced k6 run exists — see **Performance**), PDF ingestion, AI answer
evaluation, gateway routing, token refresh/revocation, caching
(Redis holds coordination state only — see ADR 0008). The Kubernetes manifests have never been applied to a cluster,
and the workflows have never executed; neither is claimed to work.

## Architecture of what exists

```
Client ── bearer token ──► API Gateway (POST /api/v1/auth/token)
  │  REST
  ▼
Transaction Service ── outbox ──► transaction-events ──► Payment Service
  ▲                                   │                     │
  │                                   └──► Reconciliation Service
  │                                        (internal projection)
  └──────────── payment-events ◄──────── outbox ◄────────────┘

Reconciliation Service ── REST ──► AI Assistant Service ──► Ollama (chat + embeddings)
                                        │
                                        └──► PostgreSQL + pgvector (runbooks, audit log)
```

```
POST /api/v1/transactions
  └─ one transaction: INSERT transactions + INSERT outbox_events(TransactionCreated)
OutboxPublisher (every 1 s, FOR UPDATE SKIP LOCKED)
  └─ publish to transaction-events, mark PUBLISHED
Payment Service consumer (group payment-service, dedupes by event id)
  ├─ INSERT payments (PENDING) + outbox(PaymentInitiated)
  ├─ charge the simulated gateway
  └─ UPDATE payments + INSERT payment_attempts + outbox(PaymentSucceeded|PaymentFailed)
Transaction Service consumer (group transaction-service, dedupes by event id)
  └─ TransactionStatusChanged: CREATED → PROCESSING → SUCCESS | FAILED

POST /api/v1/settlements/upload
  └─ parse the whole file, then one transaction: INSERT settlement_batches + settlement_records
POST /api/v1/reconciliation/run
  └─ lock the batch, match against the projection,
     INSERT reconciliation_results + reconciliation_exceptions, mark the batch COMPLETED
Reconciliation Service consumer (group reconciliation-service, dedupes by event id)
  └─ projects TransactionCreated / TransactionStatusChanged into internal_transactions
```

Deterministic Java code performs every status transition; nothing else may change financial state.

## Running locally

Infrastructure (PostgreSQL with one database per service, Kafka, and Redis):

```bash
docker compose up -d
docker compose ps        # wait for all three containers to report healthy
```

`infrastructure/postgres/init-databases.sh` creates one database per service, but it only runs on an empty
data volume. If your volume predates a service, create that database once (or recreate the volume, which
discards local data):

```bash
docker exec finflow-postgres psql -U finflow -d postgres \
  -c 'CREATE DATABASE finflow_reconciliation OWNER finflow'
docker compose down -v && docker compose up -d
```

Every service requires a JWT secret; nothing starts with an empty or short one:

```bash
export JWT_SECRET=$(openssl rand -hex 32)
```

Then the Spring Boot services, each in its own terminal:

```bash
mvn -pl services/api-gateway            spring-boot:run     # http://localhost:8080
mvn -pl services/transaction-service    spring-boot:run     # http://localhost:8081
mvn -pl services/payment-service        spring-boot:run     # http://localhost:8082
mvn -pl services/reconciliation-service spring-boot:run     # http://localhost:8083
mvn -pl services/ai-assistant-service   spring-boot:run     # http://localhost:8084
```

The AI service needs a local Ollama. It is in the optional `ai` profile so the default stack stays light:

```bash
docker compose --profile ai up -d ollama
docker compose exec ollama ollama pull llama3.2
docker compose exec ollama ollama pull nomic-embed-text
```

The knowledge base and the audit log live in PostgreSQL with pgvector; the compose file runs the `pgvector`
build of PostgreSQL 16.

The gateway needs at least one user, configured as a BCrypt hash:

```bash
export AUTH_OPERATOR_USERNAME=ops.alice
export AUTH_OPERATOR_PASSWORD_HASH=$(docker run --rm httpd:alpine htpasswd -nbB '' 'your-password' | cut -d: -f2)
export AUTH_ADMIN_USERNAME=admin.bob
export AUTH_ADMIN_PASSWORD_HASH=$(docker run --rm httpd:alpine htpasswd -nbB '' 'another-password' | cut -d: -f2)
```

`JWT_ISSUER` (default `finflow`) and `JWT_TTL` (default `PT1H`) are optional; the same `JWT_SECRET` must reach
every service.

Flyway creates each schema at startup, and `spring.jpa.hibernate.ddl-auto=validate` refuses to start if the
entity mapping and the migration disagree.

Configuration is environment-driven (`application.yml` → env): `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`,
`KAFKA_BOOTSTRAP_SERVERS`, `SERVER_PORT`, `OUTBOX_POLL_INTERVAL_MS`, for the gateway `REDIS_HOST`, `REDIS_PORT`,
`RATE_LIMIT_ENABLED`, `RATE_LIMIT_REQUESTS_PER_MINUTE` (default 60),
`GATEWAY_DECLINE_PERCENT`, `GATEWAY_TIMEOUT_PERCENT`, `GATEWAY_MAX_ATTEMPTS`, and for settlements
`SETTLEMENT_MAX_RECORDS`.

### Docker images and the Compose app profile

One image definition serves all five services; the module name is a build argument (ADR 0010). Build the jars,
then the images and the whole stack:

```bash
mvn -DskipTests package
docker compose --profile app up -d --build     # five services + postgres, kafka, redis
docker compose --profile app --profile observability up -d --build   # plus metrics and traces
```

Containers listen on `8080` (`SERVER_PORT`) and keep the documented host ports `8080`-`8084`. `JWT_SECRET` and the
`AUTH_*` hashes are passed through from the environment, exactly as for the IDE run. Anything not started with the
`app` profile is still just infrastructure, so `docker compose up -d` remains the light path.

### Kubernetes

`infrastructure/kubernetes/` holds the namespace, ConfigMap, a Secret **template**, PostgreSQL and Kafka
StatefulSets, Redis, the five Deployments/Services with resource requests/limits and startup/readiness/liveness
probes, five HPAs and an Ingress in front of the gateway. The run order:

```bash
kubectl apply -f infrastructure/kubernetes/namespace.yaml
kubectl -n finflow create configmap finflow-postgres-init \
  --from-file=00-init-databases.sh=infrastructure/postgres/init-databases.sh
kubectl -n finflow create secret generic finflow-secrets \
  --from-literal=JWT_SECRET="$(openssl rand -hex 32)" \
  --from-literal=POSTGRES_PASSWORD='<password>' --from-literal=DB_USERNAME=finflow \
  --from-literal=DB_PASSWORD='<password>' \
  --from-literal=AUTH_OPERATOR_USERNAME=ops.alice \
  --from-literal=AUTH_OPERATOR_PASSWORD_HASH='<bcrypt hash>' \
  --from-literal=AUTH_ADMIN_USERNAME=admin.bob \
  --from-literal=AUTH_ADMIN_PASSWORD_HASH='<bcrypt hash>'
kind load docker-image finflow/api-gateway:0.1.0-SNAPSHOT   # and the other four
kubectl apply -f infrastructure/kubernetes/
```

Probes use `/actuator/health/liveness` and `/actuator/health/readiness` — the health **groups**, not the aggregate,
whose optional dependencies (Redis) must not remove a pod from rotation. **No cluster was available on this machine:**
the manifests are YAML-validated and the gateway image was built and run with its probes answering `200`, but
nothing here has been applied to a real cluster, and the Ingress cannot route to the services until the gateway
forwards requests.

## REST API

Versioned under `/api/v1`; OpenAPI JSON at `/v3/api-docs`, Swagger UI at `/swagger-ui.html`, health at
`/actuator/health`.

### API Gateway (8080)

| Method | Endpoint | Status |
|---|---|---|
| POST | `/api/v1/auth/token` | implemented; body `{username, password}`, returns a bearer token with the user's roles |

Any request over the rate limit (60 per caller per minute by default) is `429` with `Retry-After: 60`. The
counter lives in Redis; when Redis is unreachable the gateway logs it and keeps serving (fail open).

```bash
TOKEN=$(curl -s -X POST http://localhost:8080/api/v1/auth/token \
  -H 'Content-Type: application/json' \
  -d '{"username":"ops.alice","password":"your-password"}' | sed -n 's/.*"accessToken":"\([^"]*\)".*/\1/p')
curl -H "Authorization: Bearer $TOKEN" http://localhost:8081/api/v1/transactions
```

### Transaction Service (8081)

| Method | Endpoint | Status |
|---|---|---|
| POST | `/api/v1/transactions` | implemented; requires an `Idempotency-Key` header |
| GET | `/api/v1/transactions/{id}` | implemented |
| GET | `/api/v1/transactions` | implemented; filters `status`, `customerId`, `createdFrom`, `createdTo`, paged with `page` and `size` (max 100) |
| GET | `/api/v1/transactions/{id}/events` | implemented; event history read from the outbox, oldest first |
| POST | `/api/v1/transactions/{id}/cancel` | implemented; only a `CREATED` transaction can be cancelled |

```bash
curl -X POST http://localhost:8081/api/v1/transactions \
  -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: 8f2c1a44-1c1f-4b0e-9d57-demo-key-01' \
  -d '{"customerId":"0b4d6c2e-8f11-4c3a-9d1c-0d9d2f3a1b11","amount":2500.00,"currency":"INR","paymentMethod":"UPI"}'
```

A new transaction returns `201 Created`; replaying the same key for the same customer returns the original
transaction with `200 OK` (keys are unique per `(customer_id, idempotency_key)`, ADR 0002).

### Payment Service (8082)

| Method | Endpoint | Status |
|---|---|---|
| POST | `/api/v1/payments/process` | implemented; manual start, reuses an existing payment for the transaction |
| GET | `/api/v1/payments/{id}` | implemented; payment plus gateway attempt history |
| POST | `/api/v1/payments/{id}/retry` | implemented; retries a `FAILED` payment within its attempt budget, and recovers a `PENDING` payment parked by a dead-lettered event (that one is not budget-bounded); `SUCCEEDED` answers 409 |
| POST | `/api/v1/payments/webhooks` | implemented; simulated gateway callback for a `PENDING` payment |

### Reconciliation Service (8083)

| Method | Endpoint | Status |
|---|---|---|
| POST | `/api/v1/settlements/upload` | implemented; multipart `file` + `source` + `businessDate`; `201` for a new batch, `200` for identical content already ingested |
| POST | `/api/v1/reconciliation/run` | implemented; body `{"batchId":"…"}`; a completed batch returns its stored summary |
| GET | `/api/v1/reconciliation/batches/{id}` | implemented; batch header, counts per match status, paged results, optional `matchStatus` filter |
| GET | `/api/v1/reconciliation/exceptions` | implemented; paginated newest first, filters `status`, `severity`, `category`, `batchId` |
| PATCH | `/api/v1/reconciliation/exceptions/{id}` | implemented; resolves an `OPEN` exception once, requires `X-Operator-Id`; `409` on a second attempt |

```bash
curl -X POST http://localhost:8083/api/v1/settlements/upload \
  -F 'file=@scripts/seed-data/settlement-sample.csv;type=text/csv' \
  -F 'source=GATEWAY_CSV' \
  -F 'businessDate=2026-12-06'

curl -X POST http://localhost:8083/api/v1/reconciliation/run \
  -H 'Content-Type: application/json' \
  -d '{"batchId":"<id from the upload response>"}'

# the work queue
curl 'http://localhost:8083/api/v1/reconciliation/exceptions?status=OPEN&severity=HIGH&size=20'

# resolve one (one-shot: a second call is 409)
curl -X PATCH http://localhost:8083/api/v1/reconciliation/exceptions/<exception id> \
  -H 'Content-Type: application/json' \
  -H 'X-Operator-Id: ops.alice' \
  -d '{"resolutionNotes":"Settlement adjustment confirmed with the gateway"}'
```

### AI Assistant Service (8084)

| Method | Endpoint | Status |
|---|---|---|
| POST | `/api/v1/ai/investigations` | implemented; body `{exceptionId, question}`; `201` with the answer, `degraded=true` when the model is unavailable |
| GET | `/api/v1/ai/investigations/{id}` | implemented; reads the stored investigation from the audit log |
| POST | `/api/v1/ai/knowledge/upload` | implemented; Markdown or text file, chunked and embedded into pgvector; `409` for a duplicate name |
| POST | `/api/v1/ai/knowledge/search` | implemented; cosine similarity, optional `documentType` filter, `topK` up to 20 |

```bash
curl -X POST http://localhost:8084/api/v1/ai/investigations \
  -H 'Content-Type: application/json' \
  -d '{"exceptionId":"<exception id>","question":"Why did this transaction fail reconciliation?"}'
```

Every service answers every failure with the same body: `timestamp`, `status`, `error`, `message`, `path`, and
`fieldErrors` for validation failures.

## Kafka

| Topic | Producer | Consumer | Key |
|---|---|---|---|
| `transaction-events` | Transaction Service (outbox) | Payment Service, Reconciliation Service | transaction id |
| `payment-events` | Payment Service (outbox) | Transaction Service | transaction id |
| `transaction-events.DLT` | error handler | – | original key (one DLT per consumed topic) |
| `payment-events.DLT` | error handler | – | original key |

Event types: `TransactionCreated`, `TransactionCancelled`, `TransactionStatusChanged`, `PaymentInitiated`,
`PaymentSucceeded`, `PaymentFailed`. The envelope is `com.finflow.common.events.DomainEvent`: event id, event
type, aggregate id, occurred-at, trace context, payload. Monetary amounts inside payloads are JSON strings so
consumers parse them as `BigDecimal`.

Reliability rules implemented here (ADR 0003):

- an event is written in the **same local transaction** as the state change, and `OutboxWriter` enforces it
  with `Propagation.MANDATORY`
- the publisher takes `FOR UPDATE SKIP LOCKED` batches, retries `PENDING` rows, and never deletes history
- consumers dedupe by event id in `processed_events`, committed together with the business change
- failing records are retried twice (2 s apart) and then published to `<topic>.DLT`; unreadable JSON goes
  straight to the DLT
- the simulated gateway is idempotent per `gatewayReference:attemptNumber`

## Database

Each service owns its database (`AGENTS.md` rule 2 and §3.2); no service reads another service's tables.
Cross-service data travels through Kafka events.

**`finflow_transaction`** — `V1__create_transactions.sql`, `V2__create_outbox_and_processed_events.sql`

| Table | Key columns |
|---|---|
| `transactions` | `amount NUMERIC(19,2)` with `CHECK (amount > 0)`, unique `transaction_ref`, unique `(customer_id, idempotency_key)`, `status`, `version` for optimistic locking |
| `outbox_events` | `topic`, `partition_key`, `aggregate_id`, `event_type`, `payload JSONB`, `status`, `trace_id`, `attempts`, `published_at` |
| `processed_events` | `event_id` primary key, `consumer_group`, `event_type`, `processed_at` |

Indexes: `(status, created_at DESC)`, `(customer_id, created_at DESC)`, partial `outbox_events(created_at)
WHERE status = 'PENDING'`, `outbox_events(aggregate_id, created_at)`.

**`finflow_payment`** — `V1__create_payments.sql`

| Table | Key columns |
|---|---|
| `payments` | unique `transaction_id` and `gateway_reference`, `amount NUMERIC(19,2)`, `status`, `failure_code`, `attempt_number`, `version` |
| `payment_attempts` | `payment_id` + unique `(payment_id, attempt_number)`, `request_payload JSONB`, `response_payload JSONB`, `status` |
| `outbox_events` | same shape as the transaction outbox |
| `processed_events` | dedupe for the `payment-service` consumer group |

**`finflow_reconciliation`** — `V1__create_reconciliation_schema.sql`, `V2__add_exception_resolution_audit.sql`

| Table | Key columns |
|---|---|
| `settlement_batches` | unique `batch_reference`, `source`, `business_date`, `file_checksum`, `total_records`, `matched_records`, `unmatched_records`, `status` (`RECEIVED`/`COMPLETED`), `completed_at` |
| `settlement_records` | `batch_id` + unique `(batch_id, external_reference)`, `transaction_reference`, `amount NUMERIC(19,2)` with `CHECK (amount > 0)`, `currency`, `settlement_status` |
| `reconciliation_results` | `batch_id`, `settlement_record_id` (null for a record-less finding), `transaction_reference`, `match_status`, `mismatch_reason`, `expected_amount`, `actual_amount`; partial unique indexes on `settlement_record_id` and on `(batch_id, transaction_reference)` where the record id is null |
| `reconciliation_exceptions` | unique `reconciliation_result_id`, `severity`, `category`, `status`, `assigned_to`, `resolution_notes`, `resolved_by`, `resolved_at`, `version` (`V2`) — the resolution fields are the audit trail |
| `internal_transactions` | `transaction_ref` unique, `amount`, `currency`, `status`, `occurred_at` — a projection of `transaction-events`, rebuildable from the topic |
| `processed_events` | dedupe for the `reconciliation-service` consumer group |

## Reconciliation

Settlement CSV, strict on purpose (no quoted fields and a fixed column order, so a stray comma is an error and
not a shifted row):

```
external_reference,transaction_reference,amount,currency,settlement_status
SET-1001,TXN-AB68208F6BB74E73,2500.00,INR,SETTLED
```

The header is optional; blank lines are ignored; `amount` must be positive with at most two decimals;
`currency` is three upper-case letters; `settlement_status` is `SETTLED` or `PENDING`. One bad row rejects the
whole file with every offending line number — a batch never holds half a file.

The matcher (`engine/SettlementMatcher`, a pure component with no clock and no I/O) applies one fixed order:

| # | Condition | Result |
|---|---|---|
| 1 | the reference appears more than once in the batch | `DUPLICATE_SETTLEMENT` |
| 2 | no internal transaction with that reference | `MISSING_INTERNAL` |
| 3 | currency differs | `AMOUNT_MISMATCH` |
| 4 | amount differs (`BigDecimal.compareTo`, so scale is ignored) | `AMOUNT_MISMATCH` |
| 5 | internal transaction is not `SUCCESS` | `PENDING_TRANSACTION` |
| 6 | the settlement source reports `PENDING` | `PENDING_SETTLEMENT` |
| 7 | otherwise | `MATCHED` |
| 8 | internal `SUCCESS` transaction in the business date with no settlement line | `MISSING_IN_SETTLEMENT` |

Idempotency (ADR 0004): the batch reference is `BATCH-` + the first 16 hex of
`sha256(source | business_date | file)`, so re-uploading identical content returns the original batch; the
batch row is locked for the run and results plus exceptions are written in the transaction that marks it
`COMPLETED`, so re-running returns the stored summary and cannot duplicate findings.

## Gateway simulation

`SimulatedPaymentGateway` is deterministic, not random: a stable hash of the transaction reference picks a
bucket, so the same reference always gives the same answer and demos and tests are repeatable.

```
bucket < declinePercent                              → declined, CARD_DECLINED (permanent)
bucket < declinePercent + timeoutPercent, attempt 1  → GatewayTimeoutException (transient)
otherwise                                            → approved
```

Defaults are 10 % / 10 %, configurable through `GATEWAY_DECLINE_PERCENT` and `GATEWAY_TIMEOUT_PERCENT`.

**`finflow_ai`** — `V1__create_ai_schema.sql` (`CREATE EXTENSION vector`)

| Table | Key columns |
|---|---|
| `knowledge_documents` | unique `document_name`, `document_type`, `content` |
| `document_chunks` | `document_id` + unique `(document_id, chunk_index)`, `chunk_content`, `embedding vector(768)` with an HNSW cosine index, `metadata JSONB` |
| `ai_investigations` | `exception_id`, `question`, `category`, `summary`, `possible_causes JSONB`, `recommended_actions JSONB`, `facts JSONB`, `retrieved_context JSONB`, `sources JSONB`, `model_name`, `degraded` |

## Security

Every `/api/v1` endpoint except the token endpoint requires `Authorization: Bearer <token>`. A missing or
invalid token is `401` with the usual error body; a valid token without the needed role is `403`.

| Role | Can do |
|---|---|
| `OPERATOR` | read and create transactions and payments, upload and reconcile settlements, resolve exceptions, investigate |
| `ADMIN` | everything an operator can do, plus upload AI knowledge documents |
| `SERVICE` | internal service-to-service reads (the AI assistant loading exception facts) |

Rate limiting is per authenticated subject, or per remote address for anonymous traffic such as the token
endpoint. It is coordination state in Redis, never a cache of financial data (ADR 0008).

Operators are configured with BCrypt hashes only (`AUTH_OPERATOR_*`, `AUTH_ADMIN_*`); `JWT_SECRET` has no
default and the services refuse to start without a real one. The resolving operator recorded on an exception is
the token subject, not a header a caller can invent. Tokens are HS256, valid for `JWT_TTL`, with no refresh or
revocation — see ADR 0007 for that and the other deliberate limitations.

## AI assistant

A hybrid pipeline (ADR 0006):

1. Java loads **verified facts** from `GET /api/v1/reconciliation/exceptions/{id}` — amounts, reference, match
   status, severity. The AI service never reads the reconciliation database.
2. **RAG** embeds the question together with the match status and retrieves the closest runbook excerpts from
   pgvector (`<=>`, cosine distance).
3. **Ollama** answers from those facts and excerpts only, via the versioned prompt
   `prompts/investigation-v1.st` (temperature 0.1).
4. Java **validates** the answer: it must be a JSON object with a non-blank summary and at least one cause or
   action, within size limits. `sources` is attached by Java from the retrieval result, so a citation cannot be
   invented. The verified facts and the model answer are stored separately in `ai_investigations`.

If retrieval, the model or the parsing fails, `FallbackPlaybook` returns a fact-only answer built from the
stored amounts plus a fixed checklist for the match status, with `degraded: true` and `modelName: "fallback"`.
Resolution, payment processing and reconciliation never call this service, so an Ollama outage cannot affect
them.

Models: chat `llama3.2`, embeddings `nomic-embed-text` (768 dimensions, fixed by the migration). Only Markdown
and plain text are ingested; PDF extraction needs a parsing dependency that has not been approved.

## Testing

```bash
mvn clean verify                              # everything
mvn -pl services/transaction-service -am test   # one service plus its modules
mvn -pl common/event-contracts test
```

- `common/event-contracts`: envelope validation, JSON round-trip, rejection of unknown envelope fields, topic
  names, payload contracts (money stays a JSON string), trace context factory
- `transaction-service` unit tests: idempotent replay, lost concurrent insert, cancel from the wrong state,
  missing transaction, search mapping, event publishing on cancel, empty history
- `transaction-service` integration tests (PostgreSQL 16 + Kafka in Testcontainers): the REST contract,
  `TransactionCreated` written to the outbox and published, `GET /{id}/events`, a payment event moving the
  transaction to `PROCESSING` then `SUCCESS`, a duplicate payment event applied once, cancel published
- `transaction-service` failure tests: with the broker container paused, the API still answers `201`, the outbox
  row stays `PENDING` with an attempt recorded, and the publisher delivers it once the broker answers again;
  two concurrent cancels produce exactly one `200` and one `409`; an unreachable PostgreSQL makes reads and
  writes return `503` with the ordinary error shape
- `payment-service` unit tests: the deterministic gateway's decline, timeout-then-approve, stability and
  idempotency key
- `payment-service` integration tests (PostgreSQL 16 + Kafka): a `TransactionCreated` event produces a settled
  payment and published payment events, duplicate delivery is applied once, manual start is idempotent per
  transaction, validation and 404/409 errors
- `payment-service` failure tests: an event whose consumer throws is redelivered and settles exactly once, a
  gateway timeout records `GATEWAY_TIMEOUT` with the retry settling the payment on attempt 2, an event-path timeout
  retries as a new attempt and settles on its own, an open circuit answers `503` while the payment stays `PENDING`
  with nothing charged, and a payment whose event dead-lettered is recovered through the retry endpoint
- `reconciliation-service` unit tests: every matcher rule and its precedence (amount by value, duplicate
  references, record-less findings, pending states), and the CSV parser (header optional, line numbers in
  errors, duplicate external reference, column count, amount scale, record limit)
- `reconciliation-service` integration tests (PostgreSQL 16 + Kafka): transaction events build the projection
  once for duplicate delivery, a mixed batch is ingested and reconciled into the expected findings per status,
  a missing settlement line is reported, re-uploading the file returns the same batch, re-running returns the
  stored summary without new exceptions, and an invalid file is rejected as a whole
- `reconciliation-service` exception tests (PostgreSQL 16 + Kafka): a run raises the expected open exceptions,
  the queue filters by batch/severity/category/status, resolution records operator and notes and moves
  `version`, a second resolution is `409`, and blank notes, an unknown id or a missing token are
  rejected without closing anything, and an unauthenticated resolution is `401`
- `common/security`: issuing and decoding a token, role-to-authority mapping, rejection of a token signed with
  another secret, from another issuer or expired, and refusal to start with a weak secret
- `common/observability`: every meter carries the `application` tag, with an explicit fallback name
- actuator metrics: `/actuator/prometheus` answers without a token and contains the `application` tag, in the
  gateway and in the transaction service
- `api-gateway`: a valid login returns a token whose subject and `roles` claim are the user's and that the
  shared decoder accepts, wrong password and unknown user get the same `401`, an empty body is `400`, and other
  endpoints need a bearer token
- `api-gateway` rate limiting (Redis in Testcontainers): the request over a two-per-minute limit is `429` with
  the shared error body and `Retry-After`, the counter carries an expiry, health endpoints stay unlimited, and the
  gateway still serves logins when Redis is unreachable
- all service integration tests run with an authenticated principal, so the URL rules are exercised on every
  request path
- `ai-assistant-service` unit tests: word-window chunking with overlap and the chunk limit, the answer parser
  (valid JSON, JSON buried in prose or code fences, missing fields, wrong types, size caps), and the facts REST
  adapter (mapping, 404, upstream failure)
- `ai-assistant-service` integration tests (PostgreSQL 16 + pgvector, deterministic embedder and scripted chat
  model): a runbook is chunked, embedded and found by similarity, duplicate names are `409`, a valid model answer
  is returned with Java-attached sources and stored in the audit log, prose or a thrown error degrades to the
  fallback, a retrieval failure still yields a model answer with no sources, and unknown exceptions or
  investigations are `404`

The integration tests skip themselves when no Docker daemon is reachable.

### Failure behaviour (AGENTS.md §12)

| Scenario | What is asserted | Where |
|---|---|---|
| Duplicate transaction request | Same transaction, one row, `200` on replay | `TransactionIntegrationTest` |
| Duplicate Kafka event | Applied once; attempt history stays at one row | `PaymentLifecycleIntegrationTest`, `TransactionIntegrationTest` |
| Kafka consumer crashes | The record is redelivered and settles exactly once | `PaymentLifecycleIntegrationTest` |
| Kafka down at commit time | `201` with a `PENDING` outbox row (attempt recorded), published after recovery | `OutboxRecoveryIntegrationTest` |
| Payment gateway timeout | Recorded as `GATEWAY_TIMEOUT`; the retry succeeds on attempt 2 | `PaymentRetryIntegrationTest` |
| Incorrect settlement amount | An exception is raised by the matcher | `SettlementMatcherTest`, `ReconciliationIntegrationTest` |
| PostgreSQL unavailable | `503` with the shared error shape, for reads and writes | `DatabaseOutageIntegrationTest` |
| LLM unavailable | Fallback answer with `degraded=true`, facts still returned | `AiAssistantIntegrationTest` |
| Unauthorized request | `401` without a token, `403` for the wrong role | all service integration tests, `AiAssistantIntegrationTest` |
| Concurrent transaction update | Two cancellations: one `200`, one `409` (`@Version` or the state check) | `TransactionIntegrationTest` |
| Payment gateway circuit open | `503` with the shared error shape; the payment stays `PENDING`, no attempt recorded | `PaymentCircuitBreakerIntegrationTest` |
| Payment gateway timeout on the event path | Attempt recorded, attempt number advanced, retry inside the delivery settles on attempt 2 | `PaymentTransientFailureIntegrationTest` |
| Event dead-lettered with the payment `PENDING` | `POST /payments/{id}/retry` settles it on a new attempt (beyond the automatic budget), attempt history kept | `PaymentDeadLetterRecoveryIntegrationTest` |
| Redis unavailable | Login and other requests still succeed; the limit is logged and skipped | `RateLimitUnavailableIntegrationTest` |

Not covered yet: recovery of a service after its own PostgreSQL outage (the outage test only proves the
`503`), and a real broker restart (the test pauses and unpauses the same container, because Testcontainers
recreates a stopped container on a new port).

## Observability

Metrics and traces are wired through `common/observability` (ADR 0009); no service hand-rolls them.

- Metrics: every service exposes `/actuator/prometheus` and `/actuator/metrics` — HTTP request count/latency/status,
  JVM, HikariCP, Kafka clients and the Resilience4j circuit breaker, each tagged with `application`.
- Traces: HTTP server spans are automatic; the three publishing services also create a span per Kafka send and put
  the W3C headers on the record. Sampling is `TRACING_SAMPLING_PROBABILITY` (default 0.1) and export goes to
  `OTEL_EXPORTER_OTLP_TRACES_ENDPOINT` (default `http://localhost:4318/v1/traces`). Consumer-side spans are not
  created yet — the custom listener factories own retries and the DLT — so a trace ends at the producer today.
- Stack: `docker compose --profile observability up -d` starts Prometheus (`9090`), Grafana (`3000`, `admin` /
  `GRAFANA_ADMIN_PASSWORD` or `admin`) and the OpenTelemetry collector (`4318`). Prometheus scrapes the five services
  on the host through `host.docker.internal`; the provisioned `FinFlow services` dashboard shows request rate, p95
  latency, 5xx rate, JVM heap and Kafka consumer lag.
- The actuator paths answer without a token because a scraper has none. A deployment must restrict them at the
  ingress; locally they are open for the scraper.

No custom business counters and no alert rules exist. The dashboard measures real series only.

## Performance

One k6 run has been made against the full Compose stack on a single Windows 11 host (Docker Desktop), with the
generator on the same machine. Full method, caveats and raw numbers: `docs/performance/load-test-2026-12-06.md`.

| Metric | Measured (30 VUs, 1 s think time, 2 min) |
|---|---|
| HTTP requests | 3,558 (29.54/s) |
| Failed requests | 0.00% |
| Latency p50 / p90 / p95 | 5.26 ms / 7.39 ms / 7.78 ms |
| Latency max | 18.45 ms |
| Transactions settled | 1,779 of 1,779 (1,631 `SUCCESS`, 148 real declines) |
| Consumer lag after the run | 0 for `payment-service`, `transaction-service`, `reconciliation-service` |

The throughput is **paced by the client** (30 VUs × one iteration per second), so this measures latency at a
steady ~30 req/s, not maximum capacity. The earlier version of this run settled only 187 of 1,779 transactions
because the circuit breaker failed payments as `GATEWAY_UNAVAILABLE`; the policy fix (ADR 0008 revision) retries
transient failures as new attempts and leaves a payment pending instead of failing it, and the measured run above
is the result. No `GATEWAY_UNAVAILABLE` payments and no stuck `PENDING` payments remained.

No other numbers exist: reconciliation throughput, maximum throughput and AI latency have not been measured.
This document records only measured results.

## Decisions

- `docs/decisions/0001-spring-boot-3-5-and-foundation-layout.md`
- `docs/decisions/0002-idempotency-key-scope-and-cancellation-state.md`
- `docs/decisions/0003-transactional-outbox-and-idempotent-consumers.md`
- `docs/decisions/0004-settlement-matching-and-internal-projection.md`
- `docs/decisions/0005-exception-resolution-is-one-shot-and-audited.md`
- `docs/decisions/0006-ai-assistant-ports-vector-store-and-fallbacks.md`
- `docs/decisions/0007-jwt-issuing-and-roles.md`
- `docs/decisions/0008-redis-rate-limiting-and-gateway-circuit-breaker.md`
- `docs/decisions/0009-observability-metrics-and-tracing.md`
- `docs/decisions/0010-container-images-and-kubernetes-manifests.md`

The diagrams live in `docs/architecture/README.md` and the endpoint reference in `docs/api/README.md`; both are
kept in step with the code rather than being an aspiration.
