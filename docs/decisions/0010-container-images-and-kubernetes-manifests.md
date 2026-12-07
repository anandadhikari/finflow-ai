# ADR 0010 — One parameterized image, Compose "app" profile, and Kubernetes manifests

- **Date:** 2026-12-06
- **Status:** accepted
- **Applies to:** `infrastructure/docker`, `infrastructure/kubernetes`, `docker-compose.yml`

## Context

`AGENTS.md` §13 asks for a Compose stack of six services plus infrastructure, and Kubernetes manifests with
Deployments, Services, ConfigMaps, Secrets, probes, resource requests/limits, HPA and an Ingress. Until now only
infrastructure ran in containers and every service was started from the IDE.

Three questions came first: how many image definitions, which port a container listens on, and what a probe should
actually check.

## Decision

### 1. One image definition for all five services

`infrastructure/docker/service.Dockerfile` takes the module name as a build argument and copies that module's jar
into a `eclipse-temurin:21-jre-alpine` image running as a non-root user. The jar is built by Maven outside the
image: the reactor already builds and tests it, and a build stage inside Docker would duplicate the Maven cache in
every image for no gain. The build context is the repository root, so `.dockerignore` keeps everything except the
service jars out.

Images are built with:

```bash
mvn -DskipTests package
docker build -f infrastructure/docker/service.Dockerfile --build-arg SERVICE=transaction-service \
  -t finflow/transaction-service:0.1.0-SNAPSHOT .
```

### 2. Every container listens on 8080

The services keep their own ports (8081-8084) when run from the IDE, but containers set `SERVER_PORT=8080`. That
makes one image definition, one probe port and one Compose port mapping pattern correct for all five. The host
ports stay the documented ones (`8080`-`8084`), so nothing a reader learned changes.

### 3. Kafka advertises two listeners in Compose

A broker advertises an address the client must be able to resolve. Services on the host need `localhost:9092`;
containers need `kafka:9092`. The compose broker therefore has a `PLAINTEXT` listener for the host and a `BROKER`
listener advertised as `kafka:9092` for in-network clients. In Kubernetes there is only the in-cluster listener,
advertised as `kafka:9092`.

### 4. Probes use health groups, not the aggregate

`/actuator/health` aggregates every indicator, including Redis and the circuit breaker. The first image run proved
why that matters: the gateway returned `503` from the aggregate while serving traffic perfectly, because Redis was
unreachable and the rate limiter is designed to fail open. A readiness probe on that route would have kept every
pod out of rotation during a Redis outage.

Kubernetes therefore probes `/actuator/health/liveness` and `/actuator/health/readiness`, which Boot backs with
explicit groups. The four database-backed services include `db` in readiness (a service that cannot reach its own
database should not receive traffic); the gateway's readiness group is `readinessState` only, because it owns no
database. Redis is deliberately in neither group.

That also forced two real fixes, both found by running the image rather than by reading the YAML: Boot refuses to
start when a health group names a contributor the service does not have (the gateway has no `db`), and security
permitted only the exact `/actuator/health` path, so the probe sub-paths answered `401`. Both are fixed; the
security rule is now `/actuator/health/**`.

### 5. Kubernetes: manifests as code, secrets never committed

`infrastructure/kubernetes/` contains a namespace, one ConfigMap for non-secret configuration, a **template** for
the Secret (`secret.example.yaml`, with the `kubectl create secret` command and the bcrypt generation step),
PostgreSQL and Kafka StatefulSets with PVCs, a Redis Deployment, the five Deployments and Services (requests,
limits, startup/readiness/liveness probes), five HPAs and an Ingress in front of the gateway.

The Ingress routes everything to the gateway. Since the gateway issues tokens but does not route yet, a request
path through the Ingress is a `404` today — recorded in `AGENTS.md` rather than hidden behind a fake route.

## Consequences

- Five images build from one definition; the gateway image was also **run**, and its liveness, readiness and
  metrics endpoints answered `200` while the aggregate health correctly reported the missing Redis.
- No Kubernetes cluster is available on this machine, so the manifests are validated as YAML only. They have not
  been applied, and no claim is made that they converge on a real cluster.
- The Compose `app` profile is likewise verified by `docker compose config` and by running one image, not by
  starting all six services together.
- PostgreSQL remains a single StatefulSet with one database per service, matching local development. A production
  layout would run one instance per service; that is out of scope for a portfolio stack.

## Alternatives considered

- **Jib or Buildpacks** — remove the Dockerfile entirely, but they either need plugin configuration in every POM or
  build an image with its own base-image update story. A plain Dockerfile is easier to read and to explain.
- **Multi-stage build inside Docker** — slower, larger, and duplicates the Maven build that CI already runs.
- **Six separate Dockerfiles** — six copies of the same file to keep in sync.
- **A service mesh or per-service ingress** — unnecessary at this size and outside the fixed stack (§2).
