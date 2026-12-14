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

The certificate commands in `scripts/deploy/self-signed-tls.sh` run locally (OpenSSL generates the pair), and the
Ingress YAML parses. The Ingress was **not** applied: there is no cluster in this environment, so no TLS handshake
was observed.
