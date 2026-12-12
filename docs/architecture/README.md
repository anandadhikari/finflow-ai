# Architecture

Diagrams are Mermaid, so GitHub renders them from the source. Each one reflects code that exists today; where a
box is planned but not built, it says so.

## 1. Containers

```mermaid
flowchart TB
    client["Client / simulator<br/>(curl, k6)"]

    subgraph edge["Edge"]
        gw["api-gateway :8080<br/>JWT issuing · rate limiting<br/>no database"]
    end

    subgraph services["Domain services (one database each)"]
        tx["transaction-service :8081<br/>validation · idempotency · outbox"]
        pay["payment-service :8082<br/>simulated gateway · attempts · retry"]
        rec["reconciliation-service :8083<br/>settlement ingestion · matching · exceptions"]
        ai["ai-assistant-service :8084<br/>RAG · LLM · investigations"]
        notif["notification-service :8085<br/>webhook/email delivery · retries"]
    end

    subgraph infra["Infrastructure"]
        pg[("PostgreSQL 16<br/>one database per service<br/>+ pgvector in finflow_ai")]
        kafka[["Apache Kafka 3.9"]]
        redis[("Redis 7")]
        ollama["Ollama<br/>(optional profile)"]
    end

    client -->|"REST /api/v1"| gw

    gw -->|"/api/v1/transactions/**"| tx
    gw -->|"/api/v1/payments/**",<br/>"/api/v1/admin/**"| pay
    gw -->|"/api/v1/admin/projection/**",<br/>"/api/v1/admin/outbox/reconciliation/**"| rec
    gw -->|"/api/v1/admin/outbox/transactions/**"| tx
    gw -->|"/api/v1/settlements/**,<br/>/api/v1/reconciliation/**"| rec
    gw -->|"/api/v1/notifications/**"| notif
    gw -->|"/api/v1/ai/**"| ai
    gw --> redis

    tx --> pg
    pay --> pg
    rec --> pg
    ai --> pg
    notif --> pg

    tx -->|"transaction-events"| kafka
    kafka --> pay
    pay -->|"payment-events"| kafka
    kafka --> rec
    kafka --> tx
    kafka --> notif
    rec -->|"reconciliation-events<br/>settlement-events"| kafka
    notif -->|"notification-events"| kafka

    ai -->|"verified facts"| rec
    ai -.->|"embeddings + chat<br/>(fallback when down)"| ollama
```

`notification-service` consumes `reconciliation-events` in the `notification-service` group. The reconciliation
service publishes one `ReconciliationExceptionOpened` per exception and one `SettlementBatchCompleted` per run
through its own outbox; the notification service stores one notification per exception event and delivers it
through a configured webhook, Spring Mail, or a logged simulated sender with bounded retries. A terminal delivery
writes `NotificationSent` or `NotificationDeliveryFailed` to `notification-events` through the notification
outbox. See ADR 0014 and ADR 0024.

AI retrieval is role-filtered: a document is visible only to the roles stored in `knowledge_document_roles`
(`OPERATOR`, `ADMIN` or both). An identical investigation `(exceptionId, role, question)` reuses the latest
non-degraded answer inside `AI_CACHE_TTL` without re-embedding or calling the model. See ADR 0018 and ADR 0019.

## 2. Event flow

```mermaid
flowchart LR
    subgraph tx["transaction-service"]
        api["REST create / cancel"] --> txs[("transactions")]
        api --> ob1[("outbox_events")]
        pub1["scheduled publisher<br/>FOR UPDATE SKIP LOCKED"] --> ob1
    end

    ob1 --> te{{"transaction-events"}}
    te --> pay["payment-service consumer<br/>group payment-service"]
    te --> proj[("internal_transactions<br/>projection in reconciliation DB")]

    pay --> ptx[("payments<br/>payment_attempts")]
    pay --> ob2[("outbox_events")]
    ob2 --> pe{{"payment-events"}}
    pe --> txc["transaction-service consumer<br/>PROCESSING → SUCCESS | FAILED"]

    subgraph rec["reconciliation-service"]
        up["settlement upload"] --> batches[("settlement_batches<br/>settlement_records")]
        run["matching run"] --> results[("reconciliation_results<br/>reconciliation_exceptions")]
        run --> ob3[("outbox_events")]
    end
    proj --> run
    ob3 --> re{{"reconciliation-events"}}
    re --> notif["notification-service consumer<br/>group notification-service"]
    ob3 --> se{{"settlement-events"}}
    notif --> nob[("notification_outbox")]
    nob --> ne{{"notification-events"}}

    te -.->|"delivery failure, 3 attempts"| dlt[["transaction-events.DLT"]]
    pe -.-> dlt2[["payment-events.DLT"]]
    re -.-> dlt3[["reconciliation-events.DLT"]]
```

Every arrow out of a service is an outbox row written in the same transaction as the state change; no service
publishes to Kafka directly from a request handler.

### Dead-letter replay

A record that still fails after the bounded retries is published to `<topic>.DLT` and the consumer commits the
original offset, so the pipeline does not stall. Recovery is an explicit ADMIN action: the service that consumes
the topic exposes `POST /api/v1/admin/dlt/<topic>/replay`, reads up to `maxRecords` from the DLT with a temporary
consumer group, republishes each record to the source topic and writes one `dlt_replay_audit` row per record
(`REPLAYED` or `FAILED`, with the admin, partition and offset).

| Consumer | Endpoint | DLT topic |
|---|---|---|
| payment-service | `/api/v1/admin/dlt/replay` | `transaction-events.DLT` |
| transaction-service | `/api/v1/admin/dlt/payment-events/replay` | `payment-events.DLT` |
| reconciliation-service | `/api/v1/admin/dlt/transaction-events/replay` | `transaction-events.DLT` |
| notification-service | `/api/v1/admin/dlt/reconciliation-events/replay` | `reconciliation-events.DLT` |

The source topic is fixed per service, so an endpoint cannot be pointed at an unrelated topic. Replay is
idempotent on the business side because every consumer dedupes by event id inside the same transaction as the
change. The gateway matches these specific paths before the generic `/api/v1/admin/**` payment route. See ADR
0022 for the decision and ADR 0011 for DLT routing.

## 3. Payment saga (choreography)

```mermaid
sequenceDiagram
    autonumber
    participant C as Client
    participant T as transaction-service
    participant K as Kafka
    participant P as payment-service

    C->>T: POST /api/v1/transactions (Idempotency-Key)
    T->>T: insert transaction CREATED + outbox row (one transaction)
    T-->>C: 201 Created
    T->>K: TransactionCreated (outbox publisher)
    K->>P: TransactionCreated
    P->>P: dedupe by event id, create payment + attempts
    P->>P: simulated gateway (circuit breaker, deterministic failure rules)
    P->>K: PaymentInitiated / PaymentSucceeded / PaymentFailed
    K->>T: payment event
    T->>T: dedupe, move CREATED/PROCESSING → SUCCESS or FAILED
    C->>T: GET /api/v1/transactions/{id}
    T-->>C: current status and history
```

A failure is not rolled back: the transaction keeps the failure, and the retry endpoint
(`POST /api/v1/payments/{id}/retry`) schedules another attempt. Cancellation is allowed from `CREATED` and
`PROCESSING`. If a `PROCESSING` payment settles after that cancellation, the saga compensates it: the
Transaction Service publishes `RefundRequested`, the Payment Service moves `SUCCEEDED → REFUNDED` and publishes
`PaymentRefunded`, and the transaction records `refundedAt` while remaining `CANCELLED`. A settled `SUCCESS`
transaction uses `POST /api/v1/transactions/{id}/refund`, which performs the same terminal transition and refund
request. See ADR 0012 and ADR 0024.

## 4. Reconciliation

```mermaid
flowchart TD
    csv["settlement CSV<br/>source, business_date, sha256"] --> upload["POST /api/v1/settlements/upload<br/>strict parse, all-or-nothing"]
    upload --> key{"batch already known?<br/>source | business_date | hash"}
    key -->|yes| stored["return the stored batch"]
    key -->|no| insert[("settlement_batches + settlement_records")]

    insert --> run["POST /api/v1/reconciliation/run"]
    proj[("internal_transactions<br/>projection")] --> run
    run --> match["SettlementMatcher (deterministic)"]

    match -->|"amount / currency mismatch"| ex1["AMOUNT_MISMATCH"]
    match -->|"missing internal transaction"| ex2["MISSING_INTERNAL"]
    match -->|"missing settlement record"| ex3["MISSING_SETTLEMENT"]
    match -->|"reference mismatch / duplicate"| ex4["REFERENCE_MISMATCH / DUPLICATE"]
    match -->|"still CREATED or PROCESSING"| ex5["STUCK_TRANSACTION / PENDING_SETTLEMENT"]

    ex1 --> store[("reconciliation_results<br/>reconciliation_exceptions")]
    ex2 --> store
    ex3 --> store
    ex4 --> store
    ex5 --> store

    store --> queue["GET /api/v1/reconciliation/exceptions<br/>status · severity · category · batchId"]
    queue --> resolve["PATCH /api/v1/reconciliation/exceptions/{id}<br/>once, audited, @Version"]
    resolve --> reopen["PATCH .../{id}/reopen<br/>audited, clears the resolution"]
    reopen -.->|"back to OPEN"| queue
    resolve --> ai["AI investigation<br/>(facts from the API, explanation from the model)"]
```

Re-running a batch cannot duplicate results: the batch transition and the results are written together, and unique
indexes back the guarantee. The projection is fed by `transaction-events`, never by reading another service's
tables.

## 5. Transactional outbox

```mermaid
sequenceDiagram
    autonumber
    participant H as Request handler
    participant DB as PostgreSQL
    participant Pub as Outbox publisher
    participant K as Kafka
    participant Con as Consumer

    H->>DB: BEGIN
    H->>DB: business change + outbox_events row (PENDING)
    H->>DB: COMMIT
    H-->>H: 201 to the client
    loop every poll interval
        Pub->>DB: SELECT ... FOR UPDATE SKIP LOCKED (PENDING)
        Pub->>K: publish (event id = outbox row id)
        Pub->>DB: mark PUBLISHED / record the attempt
        Note over Pub,DB: after max-publish-attempts the row becomes terminal FAILED<br/>and is no longer polled
    end
    K->>Con: event
    Con->>DB: BEGIN, insert processed_events (unique), apply change, COMMIT
```

If Kafka is down, the API still answers `201` and the publisher retries until the broker recovers —
`OutboxRecoveryIntegrationTest` pauses the broker container to prove it. Retries are bounded: the attempt that
reaches `finflow.outbox.max-publish-attempts` marks the row terminal `FAILED`, logs it at ERROR and increments
`finflow.outbox.failed`; a `FAILED` row is retained but no longer polled. An ADMIN can move it back to
`PENDING` through `POST /api/v1/admin/outbox/{owner}/requeue`; every attempt is written to
`outbox_requeue_audit` (ADR 0013, ADR 0024). A duplicate delivery is rejected by the `processed_events` unique
key inside the consumer's transaction.

## 6. Deployment topology

```mermaid
flowchart LR
    subgraph host["docker compose (profile app)"]
        direction TB
        h1["api-gateway<br/>8080 → 8080"]
        h2["transaction-service<br/>8081 → 8080"]
        h3["payment-service<br/>8082 → 8080"]
        h4["reconciliation-service<br/>8083 → 8080"]
        h5["ai-assistant-service<br/>8084 → 8080"]
        hp[("postgres")]
        hk[["kafka<br/>PLAINTEXT host · BROKER in-network"]]
        hr[("redis")]
        h1 --> hr
        h2 --> hp
        h3 --> hp
        h4 --> hp
        h5 --> hp
        h2 --> hk
        h3 --> hk
        h4 --> hk
    end

    subgraph k8s["Kubernetes manifests (not applied here)"]
        direction TB
        ing["Ingress → api-gateway Service"]
        d1["Deployment + Service per service<br/>/actuator/health/liveness|readiness"]
        st[["StatefulSet: postgres, kafka<br/>Deployment: redis"]]
        hpa["HPA per service"]
        ing --> d1 --> st
        hpa -.-> d1
    end
```

Inside a container every service listens on `8080` (`SERVER_PORT`); in Kubernetes each Service keeps the familiar
port (`8081`-`8084`) and maps it to `8080`. Observability containers are a separate Compose profile, and probes use
health groups rather than the aggregate — see ADR 0010.
