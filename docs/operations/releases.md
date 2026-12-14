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
`infrastructure/kubernetes/services.yaml` (all six match). The workflow was **not** run: there is no GitHub
credential and no cluster in this environment. The same is true of the kubeconfig step.
