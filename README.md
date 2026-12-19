# FinFlow AI

Event-driven fintech backend that processes payments asynchronously, and later reconciles settlements against
internal transactions and uses a local LLM with RAG so operations staff can investigate exceptions.

The LLM is advisory only. Java code owns transaction status, amounts, and reconciliation results.

This repository is a portfolio project for Senior Java Backend / SDE-2 practice. It is not a production
payments system, and it does not claim production traffic or benchmark numbers.

## Implementation status

Verified on 2026-12-06 with `mvn clean verify` (see **Testing** for what actually ran):

- Maven multi-module parent on Java 21 and Spring Boot 3.5.16
- **API Gateway** (`services/api-gateway`): issues JWT access tokens for the demo user directory, authenticates
  callers, applies a Redis-backed one-minute rate limit per caller (`429` with `Retry-After`), adds an
  `X-Correlation-Id` to every request and routes `/api/v1` traffic to the owning service with Spring Cloud
  Gateway Server MVC; every service still validates the token itself through `common/security` (signature,
  issuer, expiry, `roles` claim)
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
- **One container image definition** for all six services, a Compose `app` profile that runs the services next to
  PostgreSQL, Kafka and Redis, and Kubernetes manifests (namespace, ConfigMap, Secret template, StatefulSets,
  Deployments with requests/limits and health-group probes, HPAs, Ingress) — see **Docker images** and
  **Kubernetes** below
- **CI workflows** (`.github/workflows`): package, `mvn verify` and a GHCR image matrix; they have run green on
  the remote `main` branch
- **Documentation**: `docs/architecture/README.md` (Mermaid: containers, event flow, saga, reconciliation, outbox,
  deployment), `docs/api/README.md` (every implemented endpoint, auth, roles, error shape) and `docs/operations/`
  (alerts, releases, backup/restore, secrets, TLS)
- **Operations**: Prometheus alert rules with Alertmanager routing (ADR 0028), a deploy workflow, per-database
  backup/restore scripts and TLS on the Ingress

Implemented in the backlog pass: audited outbox requeue for all three producers, cancellation of `PROCESSING`
transactions plus a user-initiated refund API for settled ones, `notification-events` delivery receipts, real
webhook/Spring Mail delivery adapters, `settlement-events` totals, deterministic aggregate AI questions, quoted
CSV fields with header reordering, `docs/database/`, and graceful shutdown (ADR 0024).

Not done or not yet exercised: AI answer **accuracy** as a number (the harness scores a versioned corpus rubric and
grounding — the last corpus live run passed 10/12 with 0 grounding violations — but the rubric is a completeness
proxy, see `docs/evaluation/README.md`), and general caching (Redis holds coordination state only — see ADR 0008).
Token refresh and revocation are implemented at the gateway (ADR 0030). The owner reviewed and accepted the ten
labelled reference answers on 2026-12-16; results from that set are quoted as point agreement with the reviewed
label set, not as an accuracy figure. A live run on 2026-12-17 over the reviewed set `2026-12-16.1` stated 24 of
30 points (80.0%) in 4 of 10 cases, with 0 grounding violations, 0 model errors and 0 timeouts. Broker-drop,
canary/rollback, TLS, secret-rotation and deploy checks were exercised on a local minikube cluster on 2026-12-16
(`docs/operations/`, `infrastructure/kubernetes/canary/README.md`). Measured: reconciliation batch throughput, load
tests, and the AI investigation endpoint (median 13.88 s end to end sequentially,
`docs/performance/ai-2026-12-14.md`; under 2, 4 and 8 concurrent calls one call got the model answer and the rest
fell back to the deterministic answer at the 20 s chat timeout, `docs/performance/ai-concurrency-2026-12-17.md`).
The Kubernetes manifests have been applied and verified on a local minikube cluster, the CI workflows have run
green on the remote, and releases, alerts, backups and TLS are documented in `docs/operations/` (ADR 0028).

## Architecture of what exists

```
Client ── bearer token ──► API Gateway (token · rate limit · routing · X-Correlation-Id)
  │  REST /api/v1/**
  ├──► /api/v1/transactions/**               ──► Transaction Service
  ├──► /api/v1/payments/**, /api/v1/admin/dlt/**  ──► Payment Service
  ├──► /api/v1/admin/projection/**                ──► Reconciliation Service
  ├──► /api/v1/settlements/**, /api/v1/reconciliation/** ──► Reconciliation Service
  ├──► /api/v1/notifications/**                   ──► Notification Service
  └──► /api/v1/ai/**                              ──► AI Assistant Service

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

Every service verifies access tokens with an RS256 public key, and the gateway signs with the private key. Create
one key pair; nothing starts without it:

```bash
scripts/deploy/jwt-keys.sh        # writes ./secrets/jwt/jwt-private.pem and jwt-public.pem
export JWT_PUBLIC_KEY_PATH=./secrets/jwt/jwt-public.pem
export JWT_PRIVATE_KEY_PATH=./secrets/jwt/jwt-private.pem   # gateway and AI assistant only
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

`JWT_ISSUER` (default `finflow`), `JWT_TTL` (access token, default `PT15M`) and, on the gateway,
`JWT_REFRESH_TTL` (refresh token, default `PT8H`) are optional; every service needs the same **public** key, and
only the gateway and the AI assistant need the private key.

Flyway creates each schema at startup, and `spring.jpa.hibernate.ddl-auto=validate` refuses to start if the
entity mapping and the migration disagree.

Configuration is environment-driven (`application.yml` → env): `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`,
`KAFKA_BOOTSTRAP_SERVERS`, `SERVER_PORT`, `OUTBOX_POLL_INTERVAL_MS`, for the gateway `REDIS_HOST`, `REDIS_PORT`,
`RATE_LIMIT_ENABLED`, `RATE_LIMIT_REQUESTS_PER_MINUTE` (default 60),
`GATEWAY_DECLINE_PERCENT`, `GATEWAY_TIMEOUT_PERCENT`, `GATEWAY_MAX_ATTEMPTS`, and for settlements
`SETTLEMENT_MAX_RECORDS`.

### Docker images and the Compose app profile

One image definition serves all six services; the module name is a build argument (ADR 0010). Build the jars,
then the images and the whole stack:

```bash
mvn -DskipTests package
docker compose --profile app up -d --build     # six services + postgres, kafka, redis
docker compose --profile app --profile observability up -d --build   # plus metrics and traces
```

Containers listen on `8080` (`SERVER_PORT`) and keep the documented host ports `8080`-`8084`. The key pair is
mounted from `${JWT_KEYS_DIR:-./secrets/jwt}` (the public key only reaches the four verifier services) and the
`AUTH_*` hashes are passed through from the environment, exactly as for the IDE run. Anything not started with the
`app` profile is still just infrastructure, so `docker compose up -d` remains the light path.

### Kubernetes

`infrastructure/kubernetes/` holds the namespace, ConfigMap, a Secret **template**, PostgreSQL and Kafka
StatefulSets, Redis, the six Deployments/Services with resource requests/limits and startup/readiness/liveness
probes, six HPAs and an Ingress in front of the gateway. The run order:

```bash
kubectl apply -f infrastructure/kubernetes/namespace.yaml
kubectl -n finflow create configmap finflow-postgres-init \
  --from-file=00-init-databases.sh=infrastructure/postgres/init-databases.sh
scripts/deploy/jwt-keys.sh
kubectl -n finflow create secret generic finflow-jwt-keys \
  --from-file=jwt-private.pem=secrets/jwt/jwt-private.pem \
  --from-file=jwt-public.pem=secrets/jwt/jwt-public.pem
kubectl -n finflow create secret generic finflow-secrets \
  --from-literal=POSTGRES_PASSWORD='<password>' --from-literal=DB_USERNAME=finflow \
  --from-literal=DB_PASSWORD='<password>' \
  --from-literal=AUTH_OPERATOR_USERNAME=ops.alice \
  --from-literal=AUTH_OPERATOR_PASSWORD_HASH='<bcrypt hash>' \
  --from-literal=AUTH_ADMIN_USERNAME=admin.bob \
  --from-literal=AUTH_ADMIN_PASSWORD_HASH='<bcrypt hash>'
kind load docker-image finflow/api-gateway:0.1.0-SNAPSHOT   # and the other four
kubectl apply -f infrastructure/kubernetes/
```

`examples/secret.example.yaml` sits in a subdirectory, so `kubectl apply -f infrastructure/kubernetes/` does not
overwrite the Secret created above with the template values. Probes use `/actuator/health/liveness` and
`/actuator/health/readiness` — the health **groups**, not the aggregate,
whose optional dependencies (Redis) must not remove a pod from rotation. **Applied and verified on minikube**
(v1.39.0 with the docker driver, Kubernetes v1.37.0, `metrics-server` and `ingress` addons, images loaded with
`minikube image load`): all thirteen pods reached `1/1` Ready, the five HPAs reported real CPU usage (2–6% of
70%), the Ingress received address `192.168.49.2`, and `curl` inside the cluster returned `200` from
`transaction-service:8081/actuator/health/readiness`, `api-gateway:8080/actuator/health/readiness` and through
the Ingress (`Host: finflow.local`) to the gateway. Verification found and fixed three probe defects: PostgreSQL's
liveness probe killed the database during first-time initialisation (now a five-minute `startupProbe`), Kafka's
readiness probe timed out because the JVM admin script takes longer than 10 s on a small node (now a TCP socket
check), and the Spring services needed a longer startup budget (~90 s to boot under minikube). The gateway now
forwards `/api/v1` to the backend Services, so an API call through the Ingress reaches the owning service.

## Frontend

The operator SPA lives in [`frontend/`](frontend/README.md) (React 19 + Vite + TypeScript, committed
and pushed; E2E fixes from 2026-12-18 are local changes). It calls only the gateway at `/api/v1`
with Bearer tokens. A live browser run against the Compose stack passed on 2026-12-17 UTC (17 steps:
login, refresh, transactions, refund, payment lookup, settlement/reconciliation, exceptions, AI,
notifications, knowledge search and admin operations).

```bash
cd frontend
npm ci
cp .env.example .env.local        # VITE_API_BASE_URL=http://localhost:8080
npm run dev                       # http://127.0.0.1:5173
```

Container and deployment files: `frontend/Dockerfile`, `frontend/nginx.conf`, the `frontend` service
under the `app` profile in `docker-compose.yml`, `infrastructure/kubernetes/frontend.yaml`, and
`.github/workflows/frontend.yml`. See [`frontend/docs/DEPLOYMENT.md`](frontend/docs/DEPLOYMENT.md) and
[`frontend/docs/PROJECT_ROADMAP.md`](frontend/docs/PROJECT_ROADMAP.md) for verified checks and open items.

## REST API

Versioned under `/api/v1`; OpenAPI JSON at `/v3/api-docs`, Swagger UI at `/swagger-ui.html`, health at
`/actuator/health`.

### API Gateway (8080)

The gateway is the only entry point for clients. It authenticates the bearer token, applies the rate limit, adds
an `X-Correlation-Id` (reusing a client-supplied one) and forwards `/api/v1` to the service that owns the path:

| Path | Routed to |
|---|---|
| `/api/v1/transactions/**` | transaction-service |
| `/api/v1/payments/**`, `/api/v1/admin/**` | payment-service |
| `/api/v1/admin/projection/**` | reconciliation-service (declared before the generic admin path) |
| `/api/v1/admin/outbox/transactions/**` | transaction-service |
| `/api/v1/admin/outbox/reconciliation/**` | reconciliation-service |
| `/api/v1/admin/outbox/payments/**` | payment-service |
| `/api/v1/admin/dlt/payment-events/**` | transaction-service |
| `/api/v1/admin/dlt/transaction-events/**` | reconciliation-service |
| `/api/v1/admin/dlt/reconciliation-events/**` | notification-service |
| `/api/v1/settlements/**`, `/api/v1/reconciliation/**` | reconciliation-service |
| `/api/v1/notifications/**` | notification-service |
| `/api/v1/ai/**` | ai-assistant-service |
| `/api/v1/auth/token` | the gateway itself |

The backend ports below (8081-8084) are for local development and monitoring. In Kubernetes the backend Services
are ClusterIP-only and the Ingress forwards to the gateway alone; in Compose their host ports are bound to
`127.0.0.1`.

| Method | Endpoint | Status |
|---|---|---|
| POST | `/api/v1/auth/token` | implemented; body `{username, password}`, returns a bearer token with the user's roles |

Any request over the rate limit (60 per caller per minute by default) is `429` with `Retry-After: 60`. The
counter lives in Redis; when Redis is unreachable the gateway logs it and keeps serving (fail open).

```bash
TOKEN=$(curl -s -X POST http://localhost:8080/api/v1/auth/token \
  -H 'Content-Type: application/json' \
  -d '{"username":"ops.alice","password":"your-password"}' | sed -n 's/.*"accessToken":"\([^"]*\)".*/\1/p')
curl -H "Authorization: Bearer $TOKEN" http://localhost:8080/api/v1/transactions
```

### Transaction Service (8081)

| Method | Endpoint | Status |
|---|---|---|
| POST | `/api/v1/transactions` | implemented; requires an `Idempotency-Key` header |
| GET | `/api/v1/transactions/{id}` | implemented |
| GET | `/api/v1/transactions` | implemented; filters `status`, `customerId`, `createdFrom`, `createdTo`, paged with `page` and `size` (max 100) |
| GET | `/api/v1/transactions/{id}/events` | implemented; event history read from the outbox, oldest first |
| POST | `/api/v1/transactions/{id}/cancel` | implemented; cancels `CREATED` or `PROCESSING`; a `PROCESSING` payment that settles later is refunded |
| POST | `/api/v1/transactions/{id}/refund` | implemented; cancels a `SUCCESS` transaction and requests a compensating refund |
| POST | `/api/v1/admin/outbox/transactions/requeue` | implemented; **ADMIN only**. Requeues terminal `FAILED` outbox rows and audits every attempt |
| POST | `/api/v1/admin/dlt/payment-events/replay` | implemented; **ADMIN only**. Replays up to `maxRecords` records from `payment-events.DLT` back onto `payment-events`, the topic this service consumes, auditing each record in `dlt_replay_audit` |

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
| POST | `/api/v1/admin/dlt/replay` | implemented; **ADMIN only**. Replays up to `maxRecords` records from `transaction-events.DLT` back onto `transaction-events`, auditing each record in `dlt_replay_audit`. Consumers dedupe by event id, so replay is idempotent on the business side |
| POST | `/api/v1/payments/webhooks` | implemented; simulated gateway callback for a `PENDING` payment |

### Reconciliation Service (8083)

| Method | Endpoint | Status |
|---|---|---|
| POST | `/api/v1/settlements/upload` | implemented; multipart `file` + `source` + `businessDate`; `201` for a new batch, `200` for identical content already ingested |
| POST | `/api/v1/reconciliation/run` | implemented; body `{"batchId":"…"}`; a completed batch returns its stored summary |
| GET | `/api/v1/reconciliation/batches/{id}` | implemented; batch header, counts per match status, paged results, optional `matchStatus` filter |
| GET | `/api/v1/reconciliation/exceptions` | implemented; paginated newest first, filters `status`, `severity`, `category`, `batchId` |
| PATCH | `/api/v1/reconciliation/exceptions/{id}` | implemented; resolves an `OPEN` exception once with `resolutionNotes`, recording the JWT subject as `resolvedBy`; `409` on a second attempt |
| PATCH | `/api/v1/reconciliation/exceptions/{id}/assignment` | implemented; sets `assignedTo` on an `OPEN` exception; `409` after resolution |
| PATCH | `/api/v1/reconciliation/exceptions/{id}/ignore` | implemented; closes an `OPEN` exception as `IGNORED` with notes, recording the JWT subject; `409` afterwards |
| PATCH | `/api/v1/reconciliation/exceptions/{id}/reopen` | implemented; returns a `RESOLVED`/`IGNORED` exception to `OPEN` with a required `reason`, clears the resolution fields and writes the reopen audit; `409` when already open |
| GET | `/api/v1/reconciliation/exceptions/insights` | implemented; verified open counts by severity/category and the change over `days` (default 7) |
| POST | `/api/v1/admin/outbox/reconciliation/requeue` | implemented; **ADMIN only**. Requeues terminal `FAILED` outbox rows and audits every attempt |
| POST | `/api/v1/admin/dlt/transaction-events/replay` | implemented; **ADMIN only**. Replays up to `maxRecords` records from `transaction-events.DLT` back onto `transaction-events`, the topic this service consumes, auditing each record |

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

# assign, ignore or resolve one (each is one-shot: a second call is 409)
curl -X PATCH http://localhost:8083/api/v1/reconciliation/exceptions/<exception id>/assignment \
  -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"assignedTo":"ops.alice"}'

curl -X PATCH http://localhost:8083/api/v1/reconciliation/exceptions/<exception id>/ignore \
  -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"resolutionNotes":"Known simulator record; no internal transaction expected"}'

# return a closed exception to the work queue (the reopen is audited)
curl -X PATCH http://localhost:8083/api/v1/reconciliation/exceptions/<exception id>/reopen \
  -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"reason":"Gateway confirmed the transaction after the close"}'

curl -X PATCH http://localhost:8083/api/v1/reconciliation/exceptions/<exception id> \
  -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"resolutionNotes":"Settlement adjustment confirmed with the gateway"}'
```

### AI Assistant Service (8084)

| Method | Endpoint | Status |
|---|---|---|
| POST | `/api/v1/ai/investigations` | implemented; body `{exceptionId, question}`; `201` with the answer, `degraded=true` when the model is unavailable |
| GET | `/api/v1/ai/investigations/{id}` | implemented; reads the stored investigation from the audit log |
| POST | `/api/v1/ai/knowledge/upload` | implemented; Markdown or text file, chunked and embedded into pgvector; `409` for a duplicate name |
| POST | `/api/v1/ai/knowledge/search` | implemented; cosine similarity, optional `documentType` filter, `topK` up to 20 |
| POST | `/api/v1/ai/questions` | implemented; deterministic answers to aggregate questions from verified reconciliation facts |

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
| `reconciliation-events` | Reconciliation Service (outbox) | Notification Service | exception id |
| `settlement-events` | Reconciliation Service (outbox) | – | batch reference |
| `notification-events` | Notification Service (outbox) | – | notification id |
| `transaction-events.DLT` | payment and reconciliation error handlers | – | original key (one DLT per consumed topic) |
| `payment-events.DLT` | transaction error handler | – | original key |
| `reconciliation-events.DLT` | notification error handler | – | original key |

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

Settlement CSV follows RFC 4180 quoting: a field may be quoted to contain commas, newlines or doubled quotes,
and a header row may be in any order. Without a header the canonical order below is required:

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

Operators are configured with BCrypt hashes only (`AUTH_OPERATOR_*`, `AUTH_ADMIN_*`). Tokens are RS256: the
gateway signs with a private key and every service verifies with the public one, so a service that validates a
token cannot mint one. No key path has a default, and a service with no key refuses to start. The resolving
operator recorded on an exception is the token subject, not a header a caller can invent. Access tokens are valid
for `JWT_TTL` (default 15 minutes) and refresh tokens for `JWT_REFRESH_TTL` (default 8 hours). `POST
/api/v1/auth/refresh` exchanges a refresh token for a new pair and revokes the old refresh token; `POST
/api/v1/auth/logout` revokes the presented access and refresh tokens. Revoked token ids live in Redis only until
the token expires, and backend services stay stateless; see ADR 0030. An external IdP remains the production
target (ADR 0007).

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

Models: chat `llama3.2`, embeddings `nomic-embed-text` (768 dimensions, fixed by the migration). Markdown, plain
text and PDF runbooks are ingested; PDF text is extracted in memory with Apache PDFBox (ADR 0020). A PDF without
an extractable text layer (for example a scan) is rejected with `400` rather than indexed as empty content.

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
  `GRAFANA_ADMIN_PASSWORD` or `admin`) and the OpenTelemetry collector (`4318`). Prometheus scrapes the six services
  on the host through `host.docker.internal`; the provisioned `FinFlow services` dashboard shows request rate, p95
  latency, 5xx rate, JVM heap and Kafka consumer lag.
- The actuator paths answer without a token because a scraper has none. A deployment must restrict them at the
  ingress; locally they are open for the scraper.

No custom business counters and no alert rules exist. The dashboard measures real series only.

## Performance

The first k6 run was made against the full Compose stack on a single Windows 11 host (Docker Desktop), with the
generator on the same machine; the second measured saturation on Kubernetes. Full method, caveats and raw
numbers: `docs/performance/load-test-2026-12-06.md` and `docs/performance/load-test-2026-12-07.md`.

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

A second, saturation-oriented run was made on Kubernetes through the gateway (minikube, 16 CPU, 2-5 replicas).
At 10 req/s with two replicas the p99 was 69 ms; offered 25 and 50 req/s both plateaued at ~23 req/s, with p99
rising to 4.56 s and 21.55 s and 6.6% / 44.3% of iterations dropped. The binding constraint was PostgreSQL's
100-connection limit against 10-connection Hikari pools per pod once the HPAs scaled out; the gateway image was
also rebuilt in the cluster and a multipart settlement upload verified through the Ingress (`201`). Method and
raw numbers: `docs/performance/load-test-2026-12-07.md`.

Batch reconciliation was measured separately on a single Compose host with the checked-in harness. The workload
was deliberately exception-heavy: every row had no internal match, so each one wrote a result and an exception.

| Rows | Matching run | Rows/s | Result |
|---:|---:|---:|---|
| 5,000 | 6.66 s | 751 | 5,000 exceptions |
| 10,000 | 12.52 s | 799 | 10,000 exceptions |
| 10,000 | 10.60 s | 944 | 10,000 exceptions |

Method, upload times and limits (match-heavy batches and concurrent runs are not measured; AI investigation latency
is measured separately in `docs/performance/ai-2026-12-14.md`): `docs/performance/reconciliation-2026-12-08.md`.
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
- `docs/decisions/0011-gateway-routing-spring-cloud-gateway-and-ingress.md`
- `docs/decisions/0024-backlog-completion.md`

The diagrams live in `docs/architecture/README.md` and the endpoint reference in `docs/api/README.md`; both are
kept in step with the code rather than being an aspiration.

## Future Development Milestones

> Status: **Milestones 16 and 17 are complete; Milestone 18 is complete except live-model answer quality, which
> stays unmeasured; Milestone 19 implementation is complete, with cluster and trace verification external.** A
> consecutive live prompt-v3 runs each recorded 8/10 content-rubric cases and 0 grounding violations after the
> prompt was tightened to require the reference and both amounts, and they are reported as rubric and grounding
> results, not as accuracy. All
> fifteen original milestones (see `AGENTS.md` §15) are complete and CI is green. The milestones below are the
> follow-up work, ordered by dependency and value. Tick an item in `AGENTS.md` only after its completion
> criteria are met and verified (rule: no partial ticks).
>
> Scope guard: these are additive. They must respect `AGENTS.md` rules 1–12 (Java owns financial truth,
> one DB per service, outbox only, `BigDecimal` money, Flyway-only schema, no invented metrics).

### Milestone 16 — Reliability and observability closure (Tier 1)

**Status:** Complete. The end-to-end trace was captured and inspected on 2026-12-13.

**Completed so far:**
- Authorized, audit-logged DLT replay endpoints (ADMIN role) with the `dlt_replay_audit` table and Testcontainers
  tests: payment (`transaction-events.DLT`), transaction (`payment-events.DLT`) and reconciliation
  (`transaction-events.DLT`).
- OpenTelemetry consumer-side spans enabled on the Kafka listener containers of all four consumer services
  (transaction, payment, reconciliation, notification).
- Gateway routing with Spring Cloud Gateway Server MVC behind the Kubernetes Ingress: it authenticates the token,
  applies the rate limit, sets `X-Correlation-Id` and forwards each `/api/v1` path to the owning service. The
  gateway suite (18 tests) covers GET, JSON POST and multipart proxying, identity/header forwarding and a `429`
  on a routed path (ADR 0011).
- Saturation load test on minikube through the gateway: 10 req/s p99 69 ms at two replicas; offered 25/50 req/s
  plateaued at ~23 req/s with p99 4.56 s/21.55 s. The run exposed the PostgreSQL connection ceiling under HPA
  scale-out (2,831 creates, 0 HTTP failures, all transactions settled). Numbers:
  `docs/performance/load-test-2026-12-07.md`.
- Gateway image rebuilt in the cluster and a multipart settlement upload verified through the Ingress (`201`, one
  record), beyond the in-process routing tests.

**Remaining:**

- ~~Reconciliation batch benchmark~~ — measured: 5,000 rows at 751 rows/s and 10,000 rows at 799–944 rows/s for an
  all-unmatched batch on one host. Method and limits: `docs/performance/reconciliation-2026-12-08.md`.
- ~~A single end-to-end trace~~ — **inspected on 2026-12-13**: one trace holds a `payment-events` send (payment
  outbox publisher) and a `payment-events` receive (transaction consumer) with the same trace id, and a second
  trace holds the gateway → transaction HTTP spans. The inspection found that the outbox publisher starts a new
  trace, so the request and the event are not in one trace. Evidence and limits:
  `docs/observability/end-to-end-trace-2026-12-13.md`.
- ~~The other services still need a rebuild to pick up the Hikari pool cap~~ — all six images were rebuilt from the
  current code on 2026-12-14 and the Compose stack started with `maximum-pool-size: ${DB_POOL_MAX:5}` in every
  service; the HPA `maxReplicas` values are in `infrastructure/kubernetes/hpa.yaml`.

**Description:** Close the gaps that currently make documented guarantees (DLQ, distributed tracing) only
partially true, and turn "YAML-validated" into "verified on a real cluster." Highest value-per-effort slice;
no new services required.

**Verified on the cluster:** all pods Ready, HPAs reporting CPU, the Ingress routing to the gateway, HPA scale-out
under load (2 → 5 transaction pods), rolling update and pod-kill recovery. The connection-budget fix (Hikari cap
5, `max_connections` 150, HPA caps) is documented in ADR 0010 and the saturation report.

**Completion criteria:**

- DLT replay endpoint exists, is role-gated and audit-logged, and has an integration test.
- A single end-to-end trace spans producer → broker → consumer for at least one flow.
- `docs/performance/` contains measured maximum-throughput and reconciliation-throughput numbers with method
  and limits (rule 9 — measured only).
- Manifests applied successfully on a local cluster, or a documented blocker with the failing step.
- Gateway forwards `/api/v1` traffic to the services and the rate limiter is exercised on that path.

### Milestone 17 — Saga completeness and service fan-out (Tier 2a)

**Status:** Complete

**Completed so far:**
- Saga compensation/refund path: a payment that settles after its transaction was cancelled triggers
  `RefundRequested` on `transaction-events`; the payment moves `SUCCEEDED → REFUNDED` and publishes
  `PaymentRefunded`, and the transaction records `refundedAt` while staying `CANCELLED`. Covered by two
  Testcontainers integration tests (one per service), Flyway `V3` in both databases and ADR 0012.
- Terminal outbox state: after `finflow.outbox.max-publish-attempts` (default 100) failed publishes a row
  becomes `FAILED` instead of staying `PENDING` forever. The transition is logged at ERROR with the aggregate id
  and counted in `finflow.outbox.failed`; `FAILED` rows are excluded from polling, retained in the table and are
  requeued by the audited ADMIN endpoint added in ADR 0024. Flyway `V4` in both databases, one Testcontainers
  integration test per service, ADR 0013.
- Reconciliation events: a run now publishes `ReconciliationExceptionOpened` on `reconciliation-events` through a
  new outbox (Flyway `V3` in the reconciliation database), one event per exception created in the same
  transaction. Covered by a Testcontainers test that consumes the topic. ADR 0014.
- `notification-service` (sixth deployable, port 8085): consumes `reconciliation-events` in its own consumer
  group, dedupes by event id, stores notifications in `finflow_notification` (Flyway `V1`), delivers through a
  JSON webhook or Spring Mail (logged simulation when neither is configured), retries failures up to
  `finflow.notification.max-attempts`, publishes delivery receipts, and exposes
  `GET /api/v1/notifications` and `GET /api/v1/notifications/{id}`. Bounded retries dead-letter unreadable
  events, and an ADMIN-only `POST /api/v1/admin/dlt/reconciliation-events/replay` republishes them with an audit
  row. ADR 0022. Compose, gateway, Prometheus and Kubernetes wiring is included; two Testcontainers integration tests
  cover idempotent consumption and the read API. The Compose runtime was exercised on 2026-12-09: readiness
  returned `200`, the consumer joined all three partitions, and the same event produced twice left exactly one
  `SENT` notification and one processed-event marker. ADR 0014.
- Idempotency keys expire: the lock moved to an `idempotency_keys` table with `expires_at` (default 24 h) and
  `IdempotencyCleanupJob` deletes expired locks; a reused key returns the original transaction. Flyway `V5`, a
  unit test and an integration test, ADR 0015.
- Projection rebuild is authorized and audited: `POST /api/v1/admin/projection/rebuild` (ADMIN) clears the
  projection in one transaction and replays `transaction-events` from the beginning with a temporary consumer
  group. Each attempt writes a `STARTED` row to `projection_rebuild_audit` before the clear and finishes as
  `COMPLETED` or `FAILED` with the caller, replayed and failed event counts (Flyway `V4`). Replaying the same
  topic converges on the same projection; a Testcontainers test covers the audit, the ADMIN check and the second
  rebuild, and the gateway routes the more specific projection path ahead of the generic admin path. ADR 0016.

**Description:** Complete the payment saga’s compensation story and deliver the sixth deployable so the
architecture diagram matches reality. Builds on Milestone 16 routing where helpful but is otherwise independent.

**Key deliverables:**

- Saga compensation / refund path: a `PaymentRefunded` (or equivalent) flow for a payment that settles after
  cancellation, with state transitions and an outbox event; documented as the compensation story.
- `notification-service` (sixth deployable): consumes `reconciliation-events`, with retry + DLQ coverage for a
  second consumer group, and its own database and Flyway migrations. It now publishes delivery receipts to
  `notification-events`; nothing in this repository consumes that topic.
- DLT for the outbox publisher: bounded retries then a terminal "failed to publish" state with an alert path,
  so an outbox row can never stay `PENDING` forever silently.
- Idempotency-key TTL / cleanup job for expired keys, with the original response preserved or re-derived.
- Projection rebuild command/endpoint for `internal_transactions` (admin, audit-logged, idempotent).

**Completion criteria:**

- Cancellation of a settled payment triggers a compensating refund event and the transaction ends in the
  documented terminal state.
- `notification-service` consumes its topics idempotently, has integration tests, and was exercised end to end
  in Compose.
- An outbox row that cannot be published reaches a terminal state and is observable.
- Idempotency cleanup runs on a schedule without breaking replay semantics.
- Projection can be rebuilt from `transaction-events` via an explicit, authorized action.

### Milestone 18 — Contract and quality hardening (Tier 2b)

**Status:** Complete except live-model answer quality (contract tests, investigation dedupe, role-filtered
retrieval and the evaluation harness are done; a live model run is a recording run, not a CI gate and not an
accuracy measure)

**Completed so far:**
- Event contract schema tests: one checked-in `DomainEvent` fixture per published event type under
  `common/event-contracts/src/test/resources/contracts/`, parsed and round-tripped through the payload records;
  a renamed/added/removed field fails, a new `EventTypes` constant without a fixture fails, and unknown envelope
  fields are rejected. ADR 0017.
- Investigation dedupe: identical `(exceptionId, role, question)` requests reuse the latest non-degraded answer
  inside `AI_CACHE_TTL` (default 10 minutes) without re-embedding or calling the model; each request is still
  audited and the response carries `cached`. Flyway `V2`, two integration tests. ADR 0018.
- Role-filtered retrieval: `knowledge_document_roles` (Flyway `V3`) restricts a document to `OPERATOR`, `ADMIN`
  or both (default both); upload accepts `roles`, every search and investigation retrieval joins the role, and
  a test proves an operator cannot retrieve an admin-only document. ADR 0019.
- Evaluation harness: `src/test/resources/evaluation/golden-set.json` is a versioned corpus (10 cases, version
  `2026-12-12.5`, prompt `investigation-v3.st`) that names the prompt template and target model.
  `InvestigationEvaluationTest` runs the real parser and `AnswerEvaluator` over it and gates CI on the answer
  contract, required facts/actions, forbidden text and grounding of every amount, reference and status. Measured
  on 2026-12-13: `10/10 rubric cases passed (7 accepted, 3 fallback, 3 expected grounding violations)`.
  `OllamaAnswerGeneratorTest` checks the real Spring AI request on a local JDK `HttpServer` (`format=json`,
  `stream=false`, model `llama3.2`, both messages), and `InvestigationPromptInputs` builds the facts and context
  blocks for production and for the live test from one code path. `AnswerEvaluator.evaluateContent` adds a
  rubric-only content score that does not look at the parser outcome. ADR 0025, `docs/evaluation/README.md`.

**Remaining:**

- Live-model answer quality is not measured. `LiveModelEvaluationTest` runs only with `FINFLOW_EVAL_LIVE=true`
  against a local Ollama, writes `target/ai-eval/report.json`, and does not gate CI. The first live prompt-v3 run
  left the reference and the two amounts out of most summaries (4/10 rubric cases). The prompt then gained
  field-level rules that require naming the reference and both amounts and copying the values exactly. Two
  consecutive runs on 2026-12-13, recorded in `docs/evaluation/reports/2026-12-12-llama3.2-prompt-v3.json`,
  each passed 8/10 content-rubric cases with 0 grounding violations, and every summary names the reference and
  both amounts. An answer that contradicts a recorded amount is discarded by `AnswerFactChecker` and replaced
  with the deterministic fallback; the change was tested, but neither live run produced such an answer, so the
  guard was not exercised live. The same two exact-phrase items miss in both runs. The exact-phrase rubric is a
  completeness proxy, not an accuracy measure, and no accuracy number is claimed.

**Description:** Make schema and behaviour evolution safe and measurable: consumer-driven contracts, an AI
quality harness, and security hardening of retrieval. Independent of Milestones 16–17.

**Key deliverables:**

- Consumer-driven contract tests (Pact or schema tests) between producers and consumers of the event contracts.
- AI evaluation harness: done — a versioned corpus scored in CI by a deterministic parser and grounding rubric;
  a live-model run is opt-in and records answers instead of claiming accuracy (ADR 0025).
- Role-filtered RAG retrieval: metadata filters so operators only see runbook excerpts their role permits.
- AI investigation caching/dedup keyed on (exceptionId, question hash) with a short TTL.

**Completion criteria:**

- A breaking change to an event contract fails the contract test suite.
- The golden set runs in CI and reports a pass/fail result; no accuracy claim is made without it.
- Retrieval results are filtered by the caller’s role, with a test covering a denied excerpt.
- Repeated identical investigations do not re-embed or re-call the model within the TTL.

### Milestone 19 — Feature completion and platform hardening (Tier 3)

**Status:** Implemented; external cluster and trace verification remains

**Description:** Close remaining feature gaps and platform hardening items. Lower marginal value; do only after
Milestones 16–18 are solid. Items are independent and can be taken one at a time.

**Key deliverables:**

- PDF ingestion — **implemented** with Apache PDFBox (ADR 0020), including an upload → extraction → retrieval
  integration test and a rejection test for an unparseable file.
- DLT replay for the remaining consumers — **implemented**: the transaction service replays `payment-events.DLT`,
  the reconciliation service replays `transaction-events.DLT`, and the notification service replays
  `reconciliation-events.DLT`, all ADMIN-only and audited (ADR 0022).
- Refresh tokens and revocation — **implemented on 2026-12-17** (ADR 0030): 15-minute access tokens by default, an
  8-hour refresh token that rotates on every use and is revoked on logout, and a gateway deny list of revoked
  token ids in Redis. An external IdP stays the production target in ADR 0007.
- ~~HS256 shared secret → RS256~~ — **done on 2026-12-14**: RS256 with the private key in the gateway and the AI
  assistant, public key everywhere else (`docs/operations/secrets.md`). An external IdP stays open.
- Chaos / failure-injection tests (pod kill, broker drop, verification of outbox + exactly-once) — **pod-kill and
  rolling-update recovery were verified in Milestone 16**, and the broker-drop / exactly-once case is covered by
  `BrokerDropRecoveryIntegrationTest` against a paused Kafka container in Compose; the Kubernetes variant remains
  unexercised because no cluster is available here.
- Blue/green or canary deploy manifests plus a rollback runbook — **manifests and runbook added** under
  `infrastructure/kubernetes/canary/`; YAML parsed, but not applied because no cluster is available.
- Remaining implementation backlog — **done (ADR 0024)**: audited outbox requeue in all three producers;
  cancellation from `PROCESSING` and a `SUCCESS` refund endpoint; notification delivery receipts and
  webhook/Spring Mail adapters; `settlement-events`; deterministic aggregate AI questions; quoted/reordered CSV;
  `docs/database/`; and graceful shutdown.
- Exception reopen — **implemented (ADR 0026)**: a `RESOLVED` or `IGNORED` exception returns to `OPEN` through an
  explicit `PATCH .../{id}/reopen` with a required reason; the resolution fields are cleared and the previous
  state, reason, operator and time are written to `reconciliation_exception_reopen_audit` (Flyway `V7`).
- Per-tenant rate limiting / multi-tenancy — **deliberate scope decision**: the platform stays single-tenant (ADR 0029). No tenant column, tenant claim or tenant rate limit is added.

**Completion criteria:**

- Each item taken is implemented, tested and reflected in `AGENTS.md` and the README; items skipped are
  recorded as deliberate scope decisions with rationale.
- No item is marked complete without tests or measured evidence.

### Explicitly out of scope (do not add)

- A backend-served UI, extra backend services beyond `notification-service`, a real payment gateway, or
  swapping pgvector for a separate vector database — contradicts `AGENTS.md` §2 and §6 scope and the "no new
  tech to look impressive" rule. (The separate operator SPA under `frontend/` was added later as its own
  deliverable and talks only to the gateway.)
- Rewriting HS256 to OAuth2 unless the resume target is security-heavy.
- Micro-benchmarks without a stated bottleneck (rule 9).

### Suggested next slice

The evaluation harness now exists and runs in CI over a versioned corpus (ADR 0025); live prompt-v3 runs are
recorded. The owner reviewed and accepted the ten labelled reference answers on 2026-12-16; results from that set
are quoted as point agreement with the reviewed label set, not as an accuracy figure. A live run on 2026-12-17
over the reviewed set `2026-12-16.1` stated 24 of 30 points (80.0%) in 4 of 10 cases, with 0 grounding violations,
0 model errors and 0 timeouts; the chat call now caps output at 512 tokens and raises the repeat penalty to 1.3,
which fixed the `amount-mismatch-small` loop. Milestone 19 implementation and the backlog pass (ADR 0024) are done,
refresh tokens and revocation are live (ADR 0030), and the end-to-end trace was inspected on 2026-12-13 (its
outbox trace gap was closed on 2026-12-14). The AI investigation endpoint was measured end to end sequentially on
2026-12-14 (`docs/performance/ai-2026-12-14.md`) and under concurrency on 2026-12-17
(`docs/performance/ai-concurrency-2026-12-17.md`). The cluster checks (deploy steps, TLS, canary and rollback,
secret rotation, broker drop) were run on minikube on 2026-12-16, and the old-token check straight at
transaction-service was added on Compose on 2026-12-17 (`docs/operations/secrets.md`); the GitHub `deploy.yml` run
itself stays external because it needs a `KUBE_CONFIG` secret for a cluster that GitHub can reach.
`scripts/smoke/compose-smoke.sh` repeats the token → create → settle check against the Compose stack.

### Known blockers (checked 2026-12-16)

| Item | State | Reason |
|---|---|---|
| ~~Broker-drop / chaos test on Kubernetes~~ | Closed | Run on minikube 2026-12-16: Kafka scaled to 0, API still answered `201` (`CREATED`) with a `PENDING` outbox row, the idempotent retry returned the same id, and after Kafka returned the transaction settled `SUCCESS` with its outbox rows `PUBLISHED`. `docs/operations/releases.md`. |
| ~~Live canary exercise~~ | Closed | Run on minikube 2026-12-16: weight 50 sent 7 of 20 requests to the canary, weight 0 sent none; promotion and `rollout undo` passed. The drill fixed the canary labels and the main Ingress path. `infrastructure/kubernetes/canary/README.md`. |
| ~~AI latency measurement~~ | Closed | Measured 2026-12-14: median 13.88 s end to end over nine calls, one cold-start fallback. `docs/performance/ai-2026-12-14.md`. |
| ~~Owner review of the labelled answers~~ | Closed | All ten reference answers and required points accepted as written on 2026-12-16; label set `2026-12-16.1`. |
| ~~Accept the labelled set as accuracy evidence~~ | Closed | Owner decision 2026-12-16: quote results as point agreement with the reviewed label set, not as an accuracy figure. `docs/evaluation/README.md`. |

An earlier note said these checks were blocked by only about 1.4 GB of free space on `C:`. That is no longer
true: `C:` had about 160 GB free on 2026-12-13. Both the cluster checks and the AI measurement run were done on
2026-12-16; what remains external is the GitHub Actions `deploy.yml` run, which needs a `KUBE_CONFIG` secret for a
cluster GitHub can reach.
