# Secrets

## What is a secret here

| Name | Where it lives | What it protects |
|---|---|---|
| `JWT_SECRET` | env var (Compose) / `finflow-secrets` Secret (Kubernetes) | Signs every access token. At least 32 bytes, no default: services refuse to start without it. |
| `AUTH_OPERATOR_PASSWORD_HASH`, `AUTH_ADMIN_PASSWORD_HASH` | same | BCrypt hashes of the two local users. Never the plain password. |
| `DB_PASSWORD` | same | The PostgreSQL password |

No secret is committed. `infrastructure/kubernetes/examples/secret.example.yaml` is a template with placeholder
values, and `docker-compose.yml` passes `JWT_SECRET: ${JWT_SECRET:-}`, so an unset variable makes the services fail
at startup instead of running with a guessable key.

## The one open risk

`JWT_SECRET` is a **shared HMAC key**: every service that validates a token also holds the key that can mint one, so
any of those services could create an ADMIN token. ADR 0023 records this as a deliberate scope decision, with RS256
or an external identity provider as the production target. Until then, the mitigation is the one in this file: one
secret, rotated on a schedule and never in a log or a commit.

## Creating the Kubernetes Secret

```bash
kubectl -n finflow create secret generic finflow-secrets \
  --from-literal=JWT_SECRET="$(openssl rand -hex 32)" \
  --from-literal=AUTH_OPERATOR_USERNAME=ops.alice \
  --from-literal=AUTH_OPERATOR_PASSWORD_HASH='$2a$10$...' \
  --from-literal=AUTH_ADMIN_USERNAME=admin \
  --from-literal=AUTH_ADMIN_PASSWORD_HASH='$2a$10$...' \
  --from-literal=DB_PASSWORD="$(openssl rand -hex 16)"
```

Generate a BCrypt hash without a service: `htpasswd -bnBC 10 "" 'the password' | tr -d ':\n'`.

## Rotating `JWT_SECRET`

Rotation invalidates every issued token at once, because the old signatures stop verifying. A one-hour TTL bounds
that impact; there is no refresh token to revoke (ADR 0023).

```bash
# 1. new value
NEW=$(openssl rand -hex 32)

# 2. Kubernetes: patch the Secret, then restart the services so they read it
kubectl -n finflow patch secret finflow-secrets \
  -p "{\"stringData\":{\"JWT_SECRET\":\"$NEW\"}}"
kubectl -n finflow rollout restart deployment/api-gateway deployment/transaction-service \
  deployment/payment-service deployment/reconciliation-service \
  deployment/notification-service deployment/ai-assistant-service

# 3. Compose: export the new value and recreate the containers
export JWT_SECRET="$NEW"
docker compose --profile app up -d --force-recreate
```

Do not patch only some services: a service with the old key rejects tokens from the gateway with the new one, and the
failure is a `401` on a valid token.

## What was verified

The startup rule (no secret or a short one stops the service) is covered by `JwtKeys` and its tests, and the
integration tests run with a test secret.

Rotation was run on the Compose stack on 2026-12-14: a token obtained before the change answered `200` on
`GET /api/v1/transactions`; after a new `JWT_SECRET` and `docker compose up -d --force-recreate` on all six services
the same token answered `401`, and a token obtained with the new secret answered `200`. That is the whole runbook
except the Kubernetes step, which needs a cluster.
