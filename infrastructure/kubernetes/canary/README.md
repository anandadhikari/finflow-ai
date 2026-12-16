# Canary, blue/green and rollback

The stable manifests live one directory up. This directory adds an optional canary slice for
`transaction-service`; the same pattern applies to `payment-service`, `reconciliation-service`,
`ai-assistant-service`, `notification-service` and `api-gateway` by changing the name, DB URL and path.

## What the canary slice contains

| Object | Purpose |
|---|---|
| `Deployment/transaction-service-canary` | One replica of the candidate image, labelled `app: transaction-service-canary` and `track: canary` |
| `Service/transaction-service-canary` | Selects only the canary pods |
| `Ingress/finflow-transaction-canary` | nginx canary rule for `/api/v1/transactions`, weight `0` by default |

The stable `Deployment`/`Service` are not edited, so the existing `Ingress/finflow` keeps serving the stable
pods. The canary Ingress only participates while its `canary` annotation is `true`.

Two rules keep the weight in control (both were defects found in the 2026-12-16 drill):

- Canary pods must **not** carry `app: transaction-service`. The stable Service selects that label, so a shared
  label puts canary pods into the stable endpoints and traffic reaches them without regard to the weight.
- Ingress-nginx merges a canary Ingress only into a path that the main Ingress also defines. `ingress.yaml`
  therefore lists `/api/v1/transactions` (same api-gateway backend as `/`). Without it the canary rule is
  rendered nowhere and all traffic stays stable.

## Roll out a candidate

```bash
# 1. Build and load the candidate image (minikube picks it up without a registry).
docker build -f infrastructure/docker/service.Dockerfile \
  --build-arg SERVICE=transaction-service -t finflow/transaction-service:canary .
minikube image load finflow/transaction-service:canary

# 2. Start the canary at zero traffic and wait until it is Ready.
kubectl apply -f infrastructure/kubernetes/canary/transaction-service-canary.yaml
kubectl -n finflow rollout status deployment/transaction-service-canary --timeout=5m

# 3. Send a small share of traffic to it.
kubectl -n finflow annotate ingress finflow-transaction-canary \
  nginx.ingress.kubernetes.io/canary-weight=5 --overwrite

# 4. Watch errors and latency for at least one traffic window before raising the weight.
kubectl -n finflow logs deployment/transaction-service-canary --tail=100 -f
kubectl -n finflow get pods -l app=transaction-service-canary -o wide
```

Raise the weight in steps (`5 → 25 → 50`). Do not jump to `100` before the canary has served real requests;
`100` makes the canary the only backend for that path, which is a cutover, not a canary.

## Promote

A canary is promoted by making the stable Deployment run the same image, then removing the canary:

```bash
kubectl -n finflow set image deployment/transaction-service \
  transaction-service=finflow/transaction-service:canary
kubectl -n finflow rollout status deployment/transaction-service --timeout=5m
kubectl -n finflow delete -f infrastructure/kubernetes/canary/transaction-service-canary.yaml
```

## Rollback runbook

Use the first action that matches the failure; each is independent and fast.

1. **Stop sending traffic to the canary (seconds).**
   ```bash
   kubectl -n finflow annotate ingress finflow-transaction-canary \
     nginx.ingress.kubernetes.io/canary-weight=0 --overwrite
   ```
   Or remove the canary entirely:
   ```bash
   kubectl -n finflow delete -f infrastructure/kubernetes/canary/transaction-service-canary.yaml
   ```
2. **Revert a promoted stable Deployment (one revision).**
   ```bash
   kubectl -n finflow rollout undo deployment/transaction-service
   kubectl -n finflow rollout status deployment/transaction-service --timeout=5m
   ```
   `kubectl rollout history deployment/transaction-service` shows the revisions. Pin a specific one with
   `--to-revision=<n>` if the latest revision is also bad.
3. **Blue/green variant.** If the cutover was done by switching a Service selector
   (`kubectl -n finflow patch service transaction-service -p '{"spec":{"selector":{"track":"blue"}}}'`), switch
   it back to the previous track and confirm endpoints:
   ```bash
   kubectl -n finflow get endpoints transaction-service
   ```
4. **Verify recovery.**
   ```bash
   kubectl -n finflow get pods -l app=transaction-service
   curl -fsS -H "Authorization: Bearer $TOKEN" \
     https://finflow.local/api/v1/transactions?size=1
   ```
   Confirm the error rate and p99 latency return to the pre-canary baseline before closing the incident.

### Database changes

Flyway migrations are forward-only. A rollback deploys the previous application image; it does not revert a
migration. Keep each release backward-compatible for one version (add columns/tables first, remove them in a later
release) so the previous image can still run against the migrated schema. If a migration itself is faulty, write a
new corrective migration — never edit an applied one (AGENTS.md rule 7).

## Verified on a local cluster, 2026-12-16

Run on minikube v1.39.0 (Kubernetes v1.37.0, ingress-nginx addon) with the six services ready in namespace
`finflow`. A candidate image `finflow/transaction-service:canary` was loaded with `minikube image load` and
the three objects were applied. The stable Service endpoints held only the two stable pods and the canary
Service held only the canary pod.

| Weight | Requests | Canary | Stable | Status codes |
|---|---|---|---|---|
| 0 (after the canary became Ready) | 20 | 0 | 20 | 20 x `200` |
| 50 | 20 | 7 | 13 | 20 x `200` |
| 0 again | 20 | 0 | 20 | 20 x `200` |

Counts came from each pod's `http_server_requests_seconds_count` (actuator excluded) through the Kubernetes pod
proxy, read just before and after the burst. Traffic was sent over HTTPS through the Ingress to
`/api/v1/transactions?size=1` with an operator token (`kubectl port-forward` to the Ingress controller, because the
Docker-driver Ingress address `192.168.49.2` is not reachable from the Windows host). Canary requests are served by
transaction-service directly (port 8081), so they bypass the gateway's rate limit; the canary pod validates the JWT
itself.

Promotion (`set image` to the canary tag, wait for the rollout, delete the canary manifest) left two stable pods on
`finflow/transaction-service:canary`; `kubectl -n finflow rollout undo deployment/transaction-service` brought back
two pods on `finflow/transaction-service:0.1.0-SNAPSHOT` and the Deployment reported `successfully rolled out`. An
annotation change needed about 4 s to take effect on the first try; the 2026-12-16 run waited 8 s before each
burst.

Limits: this was a self-signed local cluster with one canary replica and a short burst per weight, not a
sustained canary with error-rate or latency monitoring. The earlier evidence for rolling updates and pod-kill
recovery is in `docs/performance/load-test-2026-12-07.md`.
