# Canary, blue/green and rollback

The stable manifests live one directory up. This directory adds an optional canary slice for
`transaction-service`; the same pattern applies to `payment-service`, `reconciliation-service`,
`ai-assistant-service`, `notification-service` and `api-gateway` by changing the name, DB URL and path.

## What the canary slice contains

| Object | Purpose |
|---|---|
| `Deployment/transaction-service-canary` | One replica of the candidate image, labelled `track: canary` |
| `Service/transaction-service-canary` | Selects only the canary pods |
| `Ingress/finflow-transaction-canary` | nginx canary rule for `/api/v1/transactions`, weight `0` by default |

The stable `Deployment`/`Service` are not edited, so the existing `Ingress/finflow` keeps serving the stable
pods. The canary Ingress only participates while its `canary` annotation is `true`.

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
kubectl -n finflow get pods -l app=transaction-service -o wide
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

## Limits

The YAML parses (`yq eval`) and contains only built-in `apps/v1`, `v1` and `networking.k8s.io/v1` objects. The
canary was **not** applied or exercised against a live cluster in this change: the minikube binary and cluster are
not available in this environment, so even `kubectl apply --dry-run=client` cannot complete API discovery. The
earlier evidence for rolling updates and pod-kill recovery is in `docs/performance/load-test-2026-12-07.md`; the
canary weight and rollback commands above remain unverified until run on a cluster.
