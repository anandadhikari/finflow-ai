# ADR 0011 — Gateway request routing: Spring Cloud Gateway Server MVC behind the Ingress

- **Date:** 2026-12-07
- **Status:** accepted
- **Applies to:** `services/api-gateway`, `infrastructure/kubernetes`, `docker-compose.yml`, `pom.xml`

## Context

The gateway issued tokens and enforced the Redis rate limit, but it did not route: clients called each service on
its own port (`8081`-`8084`), and the Ingress sent every request to the gateway, which answered `404` for
`/api/v1/**`. `AGENTS.md` §3.1 draws the gateway as the single entry point, and §11 puts JWT authentication and
rate limiting at the gateway, so the deployed topology and the code disagreed.

Two questions had to be answered: which Spring Cloud Gateway variant fits the existing gateway, and which layer
owns what between the Ingress and the gateway.

## Decision

### 1. Spring Cloud Gateway Server MVC, not the reactive gateway

`services/api-gateway` is a Spring MVC servlet application: `spring-boot-starter-web`, a servlet `SecurityFilterChain`,
a `OncePerRequestFilter` rate limiter and a `@RestController` token endpoint. The reactive
`spring-cloud-starter-gateway-server-webflux` would require replacing that stack with WebFlux and rewriting the
filters; the servlet-compatible `spring-cloud-starter-gateway-server-webmvc` adds routing without touching them.

Version alignment (rule 6 — no incompatible dependencies):

| Piece | Version | Why |
|---|---|---|
| Spring Boot | 3.5.16 | Existing parent; `AGENTS.md` fixes Boot 3.x |
| Spring Cloud release train | 2025.0.x (BOM `2025.0.3`) | The release train for Spring Boot 3.5.x |
| Gateway starter | `spring-cloud-starter-gateway-server-webmvc` | Server MVC variant, same servlet stack |
| Route property prefix | `spring.cloud.gateway.server.webmvc` | Prefix introduced with the 2025.0 module rename |

The BOM is imported in the parent POM so the gateway starter has no hand-written version.

### 2. The Ingress owns external entry; the gateway owns application routing

- **Kubernetes Ingress** terminates external entry, TLS and host routing, and forwards only to `api-gateway`.
- **Spring Cloud Gateway** authenticates the bearer token, applies the rate limit, adds `X-Correlation-Id`, and
  forwards each `/api/v1` path to the owning service.
- **Backend services are not directly reachable by clients.** Their Kubernetes Services are `ClusterIP`; the
  Ingress has one backend (the gateway). In Compose their host ports are bound to `127.0.0.1` for local debugging
  and Prometheus scraping, not for clients.

### 3. Routes

| Path | Target | Notes |
|---|---|---|
| `/api/v1/transactions/**` | transaction-service | |
| `/api/v1/payments/**` | payment-service | includes the simulated gateway webhook |
| `/api/v1/admin/**` | payment-service | DLT replay (ADMIN) |
| `/api/v1/settlements/**` | reconciliation-service | |
| `/api/v1/reconciliation/**` | reconciliation-service | |
| `/api/v1/ai/**` | ai-assistant-service | |
| `/api/v1/auth/token` | the gateway itself | not a route; the token controller handles it |
| `/actuator/**`, `/v3/api-docs/**`, `/swagger-ui/**` | the gateway itself | probes and its own docs |

No path rewrite is needed: the services already serve under `/api/v1`. Targets are environment variables
(`TRANSACTION_SERVICE_URL`, `PAYMENT_SERVICE_URL`, `RECONCILIATION_SERVICE_URL`, `AI_ASSISTANT_SERVICE_URL`) so
one image works from the IDE (`localhost:8081`-`8084`), Compose (`<service>:8080`, the container port) and
Kubernetes (`<service>:8081`-`8084`, the Service ports).

### 4. Authentication, rate limiting and correlation ids stay on the servlet path

The existing `SecurityFilterChain` already requires a valid token for everything except login, health, docs and
token issuance; routing does not bypass it, so an unauthenticated routed request is `401` before the proxy runs.
The existing `RateLimitFilter` (Redis fixed window) runs on the same path, and the new `CorrelationIdFilter`
reuses a caller-supplied `X-Correlation-Id` or generates a UUID, puts it in the response, the MDC and the
forwarded request headers. Services still validate the token themselves (defence in depth), and authorization
stays per service.

Multipart is disabled on the gateway (`spring.servlet.multipart.enabled=false`). Spring MVC's dispatcher would
otherwise parse a `multipart/form-data` request and consume its body before the proxy could stream it, which has
been a recurring Gateway MVC defect (spring-cloud-gateway #3449, #3527). The gateway has no multipart endpoint of
its own, so nothing is lost; downstream services keep multipart enabled and still receive the file.

## Consequences

- `docker-compose.yml` sets the four `*_SERVICE_URL` variables to `<service>:8080` and binds the backend host
  ports to `127.0.0.1`.
- `infrastructure/kubernetes/configmap.yaml` sets them to the ClusterIP Service ports; the gateway picks them up
  through `envFrom`.
- Tests: `GatewayRoutingIntegrationTest` proxies an authenticated request to a stub backend and checks the path,
  bearer token and correlation id, and rejects an unauthenticated request; `GatewayRoutedRateLimitIntegrationTest`
  proves the third routed request inside the window is `429` and never reaches the backend. The routing suite also
  posts JSON and a multipart settlement upload and asserts the backend receives the body, content type, file
  content and form fields intact. The gateway suite is 18 tests, all green; the full `mvn clean verify` reactor is
  132 tests, all green.
- The gateway's own OpenAPI document lists its token endpoint; the per-service documents remain available on the
  services.
- Route configuration is static (`application.yml`). Dynamic route discovery (service registry) is not used,
  because Compose and Kubernetes both give stable DNS names and `AGENTS.md` §2 does not include a registry.

## Alternatives considered

- **Ingress-only routing** — rejected by the owner: it would move authentication, rate limiting and correlation
  ids to annotations or per-path rules and leave the gateway a token service only, contradicting §3.1/§11.
- **Reactive Spring Cloud Gateway (WebFlux)** — incompatible with the servlet security chain and rate limiter
  without a rewrite; it would also add a second web stack to the project.
- **A hand-written `RestClient` proxy controller** — reinvents path matching, header forwarding and filter
  ordering that the gateway already provides.
- **Spring Cloud Kubernetes discovery** — adds a registry/client to resolve the same Service DNS names the
  routes already use; not in the fixed stack.
