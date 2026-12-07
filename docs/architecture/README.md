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
    end

    subgraph infra["Infrastructure"]
        pg[("PostgreSQL 16<br/>one database per service<br/>+ pgvector in finflow_ai")]
        kafka[["Apache Kafka 3.9"]]
        redis[("Redis 7")]
        ollama["Ollama<br/>(optional profile)"]
    end

    client -->|"REST /api/v1"| gw
    client -->|"REST during development"| tx
    client -->|"REST during development"| pay
    client -->|"REST during development"| rec
    client -->|"REST during development"| ai

    gw -.->|"token verify only,<br/>routing not implemented"| tx
    gw --> redis

    tx --> pg
    pay --> pg
    rec --> pg
    ai --> pg

    tx -->|"transaction-events"| kafka
    kafka --> pay
    pay -->|"payment-events"| kafka
    kafka --> rec
    kafka --> tx

    ai -->|"verified facts"| rec
    ai -.->|"embeddings + chat<br/>(fallback when down)"| ollama
```

`notification-service` is in the target architecture (§3.2 of `AGENTS.md`) but is not built; nothing consumes
`reconciliation-events` yet.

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
    end
    proj --> run

    te -.->|"delivery failure, 3 attempts"| dlt[["transaction-events.DLT"]]
    pe -.-> dlt2[["payment-events.DLT"]]
```

Every arrow out of a service is an outbox row written in the same transaction as the state change; no service
publishes to Kafka directly from a request handler.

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
(`POST /api/v1/payments/{id}/retry`) schedules another attempt. Cancelling a `PROCESSING` transaction and refunds
are not implemented (see the open questions in `AGENTS.md`).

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
    end
    K->>Con: event
    Con->>DB: BEGIN, insert processed_events (unique), apply change, COMMIT
```

If Kafka is down, the API still answers `201` and the publisher retries until the broker recovers —
`OutboxRecoveryIntegrationTest` pauses the broker container to prove it. A duplicate delivery is rejected by the
`processed_events` unique key inside the consumer's transaction.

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
