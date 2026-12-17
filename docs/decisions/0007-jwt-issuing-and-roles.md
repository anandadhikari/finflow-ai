# ADR 0007 — JWT issuing in the gateway, validation in every service

- **Date:** 2026-12-06
- **Status:** accepted
- **Applies to:** `services/api-gateway`, `common/security`, all services

## Context

`AGENTS.md` §11 requires JWT authentication, role-based authorization, and authorization plus an audit trail for
exception resolution and DLT replay. Before this change every port was open, and the reconciliation service took
the resolving operator's identity from an `X-Operator-Id` header that anyone could send.

## Decision

### 1. One issuer, many validators

`services/api-gateway` (`POST /api/v1/auth/token`) is the only place that turns credentials into a token. It
checks a configured user directory and issues an HS256 token whose claims are `iss`, `sub`, `roles`, `iat`,
`exp`, `jti`.

Every service imports `common/security`, which supplies:

- the `JwtDecoder` (signature, issuer and timestamp validation),
- the `JwtAuthenticationConverter` that maps the `roles` claim to `ROLE_*` authorities,
- `applyApiDefaults` — stateless, CSRF off, no form login, JSON 401/403 bodies that match the rest of the API.

Each service then declares only its own URL rules, which keeps authorization next to the data it protects.

### 2. Roles

| Role       | Meaning                                                       |
|------------|---------------------------------------------------------------|
| `OPERATOR` | Operations staff: inspect, reconcile, resolve exceptions       |
| `ADMIN`    | Everything an operator can do, plus changing the AI knowledge base |
| `SERVICE`  | Internal service-to-service reads, never a human               |

Rules applied:

| Service | Rule |
|---|---|
| transaction, payment | `/api/v1/**` → OPERATOR, ADMIN, SERVICE |
| reconciliation | `GET /api/v1/**` → OPERATOR, ADMIN, SERVICE; upload, run, exception resolution → OPERATOR, ADMIN |
| AI assistant | investigations and search → OPERATOR, ADMIN; knowledge upload → ADMIN |
| gateway | `/api/v1/auth/token`, health and docs public; everything else authenticated |

`/actuator/health`, `/actuator/info`, `/v3/api-docs/**` and `/swagger-ui/**` stay public so probes and local
docs work; `anyRequest().denyAll()` means a new endpoint is closed until someone adds a rule for it.

### 3. The operator identity comes from the token

`PATCH /api/v1/reconciliation/exceptions/{id}` now takes the subject of the authenticated token as the
resolving operator. `X-Operator-Id` is gone, which removes the last unauthenticated identity in the platform.

### 4. Internal calls use a short-lived SERVICE token

The AI assistant loads exception facts through the reconciliation API, which now requires a token. The AI service
mints a `SERVICE` token for that call (`JwtIssuer.issueServiceToken`) instead of holding a user's credentials or a
service password.

### 5. Credentials never live in the repository

The signing key is required and has no default: with no key file the services refuse to start. Gateway
users are configured with BCrypt hashes through environment variables (`AUTH_OPERATOR_USERNAME`,
`AUTH_OPERATOR_PASSWORD_HASH`, `AUTH_ADMIN_*`); the README shows how to generate a hash. A wrong password and an
unknown user get the same 401, so the endpoint cannot be used to enumerate accounts.

## Consequences and limitations

- ~~**HMAC means a shared secret.**~~ **Changed on 2026-12-14:** tokens are RS256. The gateway signs with a
  private key; every service verifies with the public key, so a service that validates a token cannot mint one.
  The AI assistant holds the private key too, because it mints its own `SERVICE` token; that is the remaining
  trade-off, recorded in `docs/operations/secrets.md`. An external IdP with JWKS stays the production target and
  would replace `JwtIssuer` and the `JwtDecoder` bean only.
- ~~**No refresh tokens, no revocation.**~~ **Changed on 2026-12-17:** access tokens live `JWT_TTL` (15 minutes by
  default), a refresh token rotates at `POST /api/v1/auth/refresh`, and `POST /api/v1/auth/logout` revokes the
  presented pair through a gateway deny list of token ids in Redis. Backends stay stateless; the gateway enforces
  revocation. An external IdP remains the production target. See ADR 0030.
- **The user directory is static.** Users are configuration, not a table; there is no password policy, no
  lockout, and no self-service. A real deployment replaces `AuthProperties` with an identity provider.
- **Routing was added later.** The gateway now routes `/api/v1` behind the Ingress (ADR 0011); backend ports
  remain reachable only for local development and monitoring.
- **DLT replay was added later** (Milestone 16): `POST /api/v1/admin/dlt/replay` is ADMIN-gated and audited in
  `dlt_replay_audit` (payment service; see the progress tracker in `AGENTS.md`).
