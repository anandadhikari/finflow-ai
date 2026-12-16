# TLS

The Ingress terminates TLS for `finflow.local` with the certificate in the `finflow-tls` Secret. The gateway and the
services below the Ingress speak plain HTTP inside the cluster; the Ingress is the only edge.

## Local cluster: self-signed certificate

```bash
scripts/deploy/self-signed-tls.sh
# then
curl -k https://finflow.local/api/v1/health   # -k because the certificate is self-signed
```

The script writes a 2048-bit RSA self-signed certificate with `subjectAltName=DNS:finflow.local`, stores it as a TLS
Secret and leaves no private key behind (it works in a temporary folder).

`curl` and a browser will warn about the certificate. That warning is the point: a self-signed certificate protects
nothing against an attacker, it only proves the channel is encrypted.

## Real hostname

1. Point the hostname at the Ingress address.
2. Put the certificate in the same Secret name, from cert-manager (`Certificate` resource) or your issuer.
3. Change `HOST` in the Ingress rule and in the `tls.hosts` list, or re-run the script with `HOST=...`.

`infrastructure/kubernetes/ingress.yaml` needs no other change, because it names the Secret rather than the issuer.

## Redirect HTTP to HTTPS

The ingress-nginx controller answers `308` for HTTP when a `tls` block is present and
`ssl-redirect` is on (the default). Nothing in this repository forces it off, so an HTTP request to
`finflow.local` is redirected to HTTPS.

## What was verified

On the local minikube cluster (v1.39.0, Kubernetes v1.37.0, ingress-nginx addon) on 2026-12-16,
`scripts/deploy/self-signed-tls.sh` created the `finflow-tls` Secret. The script needed two fixes for Git Bash on
Windows: the temporary folder is converted with `cygpath -m` and the native `openssl`/`kubectl` calls run with
`MSYS_NO_PATHCONV=1`, so file paths and `-subj "/CN=..."` reach them unchanged. Without these the script failed or
produced nothing. The Ingress controller served a certificate with `subject=CN=finflow.local`,
`issuer=CN=finflow.local` and `subjectAltName=DNS:finflow.local`; `GET /actuator/health/liveness` through the
Ingress over TLS answered `200`, and the same request over HTTP answered `308` with
`Location: https://finflow.local/`. The Ingress address `192.168.49.2` is not reachable from the Windows host with
the Docker driver, so these checks used `curl --connect-to finflow.local:443:127.0.0.1:8443` through
`kubectl -n ingress-nginx port-forward svc/ingress-nginx-controller 8443:443`. A browser or `curl` without `-k`
still rejects the self-signed certificate, by design.
