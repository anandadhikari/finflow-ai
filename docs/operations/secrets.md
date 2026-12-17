# Secrets

## What is a secret here

| Name | Where it lives | What it protects |
|---|---|---|
| `JWT_PRIVATE_KEY_PATH` | a PEM file (Compose volume / `finflow-jwt-keys` Secret in Kubernetes) | Signs every access token. Only the gateway and the AI assistant mount it. |
| `JWT_PUBLIC_KEY_PATH` | the matching PEM file | Verifies tokens. All six services mount it. It is not secret itself. |
| `AUTH_OPERATOR_PASSWORD_HASH`, `AUTH_ADMIN_PASSWORD_HASH` | env var / `finflow-secrets` Secret | BCrypt hashes of the two local users. Never the plain password. |
| `DB_PASSWORD` | same | The PostgreSQL password |

No key or password is committed. `*.pem` and `secrets/` are in `.gitignore`;
`infrastructure/kubernetes/examples/secret.example.yaml` is a template with placeholder values. A service with no
key fails at startup with the name of the missing variable instead of running without signature checks.

## RS256: one signer, many verifiers

Tokens are signed with RS256. The gateway signs with a private key; every service verifies with the public key.
A service that validates a token therefore holds nothing that can mint one.

The AI assistant is the second holder of the private key, because it mints its own short-lived `SERVICE` token for
its call to the reconciliation API. That is the trade-off of this change: two services can sign, four cannot,
where before all six could. Removing the second holder means the AI assistant asks the gateway for a service token,
which is a new endpoint and a new failure path; that is not done here.

The token decoder accepts RS256 only. An HS256 token signed with the old shared secret is rejected even when the
signature is otherwise valid.

## Creating the keys

```bash
scripts/deploy/jwt-keys.sh            # writes ./secrets/jwt/jwt-private.pem and jwt-public.pem
```

Compose mounts `${JWT_KEYS_DIR:-./secrets/jwt}` read-only at `/run/secrets` in every service. The gateway and the
AI assistant read both files; the other four mount the public key only.

Kubernetes reads the same files from a Secret:

```bash
kubectl -n finflow create secret generic finflow-jwt-keys \
  --from-file=jwt-private.pem=secrets/jwt/jwt-private.pem \
  --from-file=jwt-public.pem=secrets/jwt/jwt-public.pem
```

Each Deployment mounts that Secret at `/etc/finflow-jwt` and sets the paths. The four verifier Deployments mount
only `jwt-public.pem`, so the private key never reaches those pods.

## Rotating the keys

Rotation invalidates every issued token at once, including refresh tokens, because the old signatures stop
verifying; clients sign in again. Access tokens live 15 minutes and refresh tokens 8 hours by default
(`JWT_TTL`, `JWT_REFRESH_TTL`), which bounds that impact. For a single-token sign-out use
`POST /api/v1/auth/logout` (ADR 0030).

```bash
# 1. new pair
scripts/deploy/jwt-keys.sh

# 2. Kubernetes: replace the Secret from the new files, then restart the services
kubectl -n finflow create secret generic finflow-jwt-keys \
  --from-file=jwt-private.pem=secrets/jwt/jwt-private.pem \
  --from-file=jwt-public.pem=secrets/jwt/jwt-public.pem \
  --dry-run=client -o yaml | kubectl apply -f -
kubectl -n finflow rollout restart deployment/api-gateway deployment/transaction-service \
  deployment/payment-service deployment/reconciliation-service \
  deployment/notification-service deployment/ai-assistant-service

# 3. Compose: the keys are files, so recreate the containers to remount them
docker compose --profile app up -d --force-recreate
```

Do not roll out only some services: a service with the old public key rejects tokens from the gateway with the new
private key, and the failure is a `401` on a valid token.

## What was verified

- The key loading and the decoder are covered by `JwtIssuerTest`: a token from the same pair is accepted, a token
  from another pair is rejected, a token with another issuer is rejected, an HS256 token signed with a shared
  secret is rejected, an expired token is rejected, a refresh token is rejected on the API decoder and accepted
  only by the refresh decoder, an access token is rejected by the refresh decoder, an access token without the
  newer `token_use` claim still verifies, and a missing or non-PEM key stops startup with a message that names the
  variable.
- Rotation was run on the Compose stack on 2026-12-14 with the earlier HS256 scheme: a token obtained before the
  change answered `200`; after a new `JWT_SECRET` and a recreate of all six services the same token answered `401`,
  and a token obtained with the new secret answered `200`.
## The RS256 handshake on a running stack, 2026-12-14

The stack ran with the new keys on Compose (gateway, transaction-service, PostgreSQL, Kafka, Redis).

| Request | Result |
|---|---|
| `GET /api/v1/transactions` with a token from `POST /api/v1/auth/token`, through the gateway | `200` |
| the same token, straight to transaction-service on `:8081` | `200` |
| a token signed with a **different** RSA private key (same issuer, `ADMIN` role), through the gateway | `401` |
| the same forged token, straight to transaction-service | `401` |
| a token signed with HS256 and the old shared-secret style, through the gateway | `401` |
| the same HS256 token, straight to transaction-service | `401` |

The gateway token carried `{"alg":"RS256"}` in its header. A check inside the container confirmed that
transaction-service could see only `/run/secrets/jwt-public.pem` and no private key. Before that check the Compose
mount gave all six services the whole directory and transaction-service **could** read the private key; the mount is
now a single public-key file for the four verifier services, and the container was recreated before the run above.

Key rotation was then run as written: with key pair A a token answered `200`; after `scripts/deploy/jwt-keys.sh` and
a recreate of the gateway and transaction-service, the same token answered `401` at the gateway and at
transaction-service, and a token from the new pair answered `200` on both.

## Kubernetes rotation on a running cluster, 2026-12-16

The rotation above was run on minikube (v1.39.0, Kubernetes v1.37.0, namespace `finflow`). A token obtained before
the change answered `200` at the gateway (`GET /api/v1/transactions?size=1` through the Ingress). After
`scripts/deploy/jwt-keys.sh`, applying the new pair to `finflow-jwt-keys` and `kubectl -n finflow rollout restart`
of all six Deployments (all six `rollout status` passed), the same token answered `401` and a fresh token answered
`200`. The mounted public key in a verifier pod (`payment-service`) matched the Secret's new `jwt-public.pem`
(SHA-256 prefix `99e1a67f6c6a`), and transaction-service's `/etc/finflow-jwt` held only `jwt-public.pem`. Straight
at transaction-service (through `kubectl -n finflow port-forward svc/transaction-service 18081:8081`) a valid
token answered `200` and a token with the same claims signed by a different RSA key answered `401`. The old token
was not tested straight at the service: the port-forward to the old pod ended when the rollout replaced the pod.

Lessons for the runbook: save the old token to a file before rotating if it is to be replayed, and restart the
port-forward after the rollout because pod-forward tunnels do not follow a replaced pod. `secrets/jwt` now holds
the current (git-ignored) pair and the cluster Secret holds the same pair.

## Closing the old-token gap, 2026-12-17

The Kubernetes rotation above tested the old token at the gateway, but not straight at transaction-service. That
check was run on the Compose stack (the same service code, gateway and transaction-service with the public key
only):

| Step | Result |
|---|---|
| Token pair obtained before rotation, access token through the gateway and straight at transaction-service `:8081` | `200`, `200` |
| After `scripts/deploy/jwt-keys.sh` and `--force-recreate` of all six services (all six readiness `200`): old access token through the gateway | `401` |
| The same old access token straight at transaction-service `:8081` | `401` |
| The old refresh token at `POST /api/v1/auth/refresh` | `401` |
| New login after rotation: access token through the gateway and straight at transaction-service | `200`, `200` |
| The new refresh token at `POST /api/v1/auth/refresh` | `200` |

The original pair was then restored from a backup and the six services recreated, so `secrets/jwt` and the
Kubernetes Secret again hold the same pair; a login with the restored pair answered `200` at the gateway and at
transaction-service. Rotation still invalidates access and refresh tokens together (ADR 0030).

## Refresh, revocation and rotation on minikube with the new images, 2026-12-17

The cluster (minikube v1.39.0, Docker driver, Kubernetes v1.37.0, namespace `finflow`) was started again and the
six current images were loaded with `minikube image load`. Each deployment was rolled once, one at a time, to the
new image. During the run the six HPAs were removed and every service was held at one replica, because the 8 GB
node thrashed when all HPAs scaled to their maximum on startup; the HPAs were re-applied from
`infrastructure/kubernetes/hpa.yaml` afterwards. The updated `configmap.yaml` was applied: the first login showed
`expiresIn=3600`, which came from the old `JWT_TTL: PT1H` still in the cluster ConfigMap; after applying the
manifest and restarting, logins showed `expiresIn=900` (PT15M).

All requests below went through the Ingress (`https://finflow.local` via a port-forward to
`ingress-nginx-controller`, `curl -k --connect-to`). "Straight at transaction-service" used
`kubectl -n finflow port-forward svc/transaction-service 18081:8081`.

| Check | Result |
|---|---|
| Login with the operator credentials | `200`, `expiresIn=900`, refresh token present |
| Refresh token presented as a bearer token | `401` |
| Access token, `GET /api/v1/transactions` | `200` |
| `POST /api/v1/auth/refresh` with the refresh token | `200`, new access and new refresh token |
| Old refresh token used again | `401` |
| New access token | `200` |
| `POST /api/v1/auth/logout` with the new pair | `204` |
| Revoked access token at the gateway | `401` |
| Revoked refresh token at `/api/v1/auth/refresh` | `401` |
| Valid token straight at transaction-service | `200` |

Rotation was then run on the cluster with the new images:

1. A token pair was obtained before rotation: the old access token answered `200` at the gateway.
2. `scripts/deploy/jwt-keys.sh` created a new pair, `finflow-jwt-keys` was replaced from the new files, and all
   six Deployments were restarted one at a time; all six `rollout status` commands finished.
3. The public key in the cluster Secret and `secrets/jwt/jwt-public.pem` had the same SHA-256 hash.
4. The old access token answered `401` at the gateway and `401` straight at transaction-service `:18081`.
5. The old refresh token answered `401` at `/api/v1/auth/refresh`.
6. A new login answered `expiresIn=900`; the new access token answered `200` at the gateway and `200` straight
   at transaction-service, and the new refresh token answered `200` at `/api/v1/auth/refresh`.
7. Logout with the new access token answered `204`, and the revoked access token then answered `401` at the
   gateway.
8. `transaction-service` mounted only `jwt-public.pem` in `/etc/finflow-jwt`; `api-gateway` mounted
   `jwt-private.pem` and `jwt-public.pem`.

`secrets/jwt` (git-ignored) and the cluster Secret `finflow-jwt-keys` now hold this new rotated pair; the earlier
pair is no longer current. Refresh/revocation and rotation checks passed on the cluster with the new images.
