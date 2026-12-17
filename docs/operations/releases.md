# Releases

## What happens on a tag

1. `docker-publish.yml` builds each service jar, then builds and pushes six images to
   `ghcr.io/<owner>/finflow-ai/<service>:<tag>` (and `:latest`).
2. `deploy.yml` applies the Kubernetes manifests, sets the six Deployments to that tag, and waits for each rollout.

`deploy.yml` needs two things that are outside the repository:

- the `KUBE_CONFIG` repository secret: the base64 of a kubeconfig that can write to the `finflow` namespace;
- the `finflow-secrets` Secret in the cluster, created once with `kubectl -n finflow create secret generic` (see
  [secrets.md](secrets.md)). The workflow checks for it and stops if it is missing; it never creates or prints a
  credential.

Run it by hand with **Actions → deploy → Run workflow**, with `image_tag` set to the tag to deploy.

## Rolling back

Flyway is forward-only: a rollback restores the previous **application** image, it does not revert a migration.
That is why a migration that drops or renames a column needs the two-step pattern (add, deploy, remove) recorded in
`infrastructure/kubernetes/canary/README.md`.

```bash
# the previous tag is the one in the Deployment's history
kubectl -n finflow rollout history deployment/transaction-service
kubectl -n finflow set image deployment/transaction-service \
  transaction-service=ghcr.io/<owner>/finflow-ai/transaction-service:<previous-tag>
kubectl -n finflow rollout status deployment/transaction-service --timeout=300s
```

## Local stack instead of a cluster

```bash
mvn -DskipTests package
docker compose --profile app up -d --build
```

## What was verified

The workflows and manifests are YAML-checked and the deploy steps were read against the Deployment names in
`infrastructure/kubernetes/services.yaml` (all six match).

On 2026-12-16 the workflow steps were run by hand on a local minikube v1.39.0 cluster (Docker driver, Kubernetes
v1.37.0): six images loaded with `minikube image load`, namespace `finflow`, Secrets `finflow-secrets` and
`finflow-jwt-keys`, TLS from `scripts/deploy/self-signed-tls.sh`, then the manifests applied and every
`kubectl -n finflow rollout status deployment/<service>` passed. All 15 pods reached `1/1` Ready and the six HPAs
reported real CPU (2-14% of 70%). Two defects found on that first run were fixed in the repository:

- `deploy.yml` applied `postgres.yaml` without creating the `finflow-postgres-init` ConfigMap the StatefulSet
  mounts, so PostgreSQL stayed in `ContainerCreating`; a volume initialised without the script then had no service
  databases and the six service pods crash-looped. The workflow now creates the ConfigMap from
  `infrastructure/postgres/init-databases.sh` right after the namespace and before the manifests, waits for
  `statefulset/postgres`, and also checks the `finflow-jwt-keys` Secret.
- `infrastructure/postgres/init-databases.sh` had CRLF line endings in a Windows checkout, so the Linux container
  could not execute it. `.gitattributes` now forces LF for `*.sh`.

Canary promote and `kubectl rollout undo` for `transaction-service`, TLS on the Ingress, JWT key rotation and the
broker-drop check were exercised on the same cluster; see `infrastructure/kubernetes/canary/README.md`,
[tls.md](tls.md) and [secrets.md](secrets.md).

Not verified: the GitHub Actions run of `deploy.yml` itself. It needs the `KUBE_CONFIG` repository secret for a
cluster that GitHub can reach, and a local minikube is not one. The workflow changes above were exercised by
running the same commands against minikube. With the Docker driver the Ingress address `192.168.49.2` is not
reachable from the Windows host, so traffic checks used `kubectl port-forward` to the Ingress controller.

To run the workflow once a cluster is reachable from GitHub:

1. Publish images for a tag: push a `v*` tag (or run `docker-publish.yml` manually) so GHCR holds
   `ghcr.io/<owner>/finflow-ai/<service>:<tag>` for all six services. Make the packages readable by the
   repository if they are private.
2. Create the cluster-side Secrets once: `finflow-secrets` (database and JWT settings) and `finflow-jwt-keys`
   (the RSA pair from `scripts/deploy/jwt-keys.sh`). The workflow checks both and never creates a credential.
3. Put a base64 kubeconfig for that cluster in the repository secret `KUBE_CONFIG` (Settings → Secrets and
   variables → Actions). The kubeconfig must point at an API server the GitHub runner can reach.
4. Run the `deploy` workflow with `workflow_dispatch` and the image tag (or push the `v*` tag). The run applies
   the namespace, the PostgreSQL init ConfigMap and the manifests, waits for PostgreSQL, sets the six images and
   waits for each rollout.
5. Check `kubectl -n finflow get pods` and one gateway request. Record the run URL and result in this file; the
   workflow has not been run end to end from GitHub yet.
