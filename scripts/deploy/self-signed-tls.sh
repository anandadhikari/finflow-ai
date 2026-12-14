#!/usr/bin/env bash
# Creates (or replaces) the finflow-tls Secret with a self-signed certificate for finflow.local.
#
# This is for a local cluster only. A browser and curl will warn that the certificate is self-signed; that warning is
# correct and is the reason the Ingress expects a real issuer for any public hostname.
#
#   scripts/deploy/self-signed-tls.sh
#   HOST=finflow.example.com NAMESPACE=finflow scripts/deploy/self-signed-tls.sh
set -euo pipefail

HOST="${HOST:-finflow.local}"
NAMESPACE="${NAMESPACE:-finflow}"
SECRET="${SECRET:-finflow-tls}"
DAYS="${DAYS:-365}"
WORK_DIR="$(mktemp -d)"
trap 'rm -rf "$WORK_DIR"' EXIT

openssl req -x509 -nodes -newkey rsa:2048 -days "$DAYS" \
  -keyout "$WORK_DIR/tls.key" -out "$WORK_DIR/tls.crt" \
  -subj "/CN=$HOST" -addext "subjectAltName=DNS:$HOST" 2>/dev/null

kubectl -n "$NAMESPACE" create secret tls "$SECRET" \
  --cert="$WORK_DIR/tls.crt" --key="$WORK_DIR/tls.key" \
  --dry-run=client -o yaml | kubectl apply -f -

kubectl -n "$NAMESPACE" get secret "$SECRET"
echo "tls: $SECRET holds a self-signed certificate for $HOST, valid for $DAYS days"
