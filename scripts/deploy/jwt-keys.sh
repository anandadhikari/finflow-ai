#!/usr/bin/env bash
# Creates the RS256 key pair the services use for access tokens.
#
#   scripts/deploy/jwt-keys.sh [output-directory]
#
# Default output is ./secrets/jwt, which is git-ignored. Compose mounts that directory at /run/secrets in every
# service: the gateway and the AI assistant read the private key, the other four read the public key only.
#
# Keep the private key out of the repository and out of a chat. To rotate, run this again, recreate every service,
# and expect tokens issued before the change to be rejected.
set -euo pipefail

OUTPUT="${1:-./secrets/jwt}"
PRIVATE="$OUTPUT/jwt-private.pem"
PUBLIC="$OUTPUT/jwt-public.pem"

mkdir -p "$OUTPUT"
# Replace a previous pair: the private key is read-only, so remove it before writing a new one.
rm -f "$PRIVATE" "$PUBLIC"
umask 077
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out "$PRIVATE" 2>/dev/null
openssl pkey -in "$PRIVATE" -pubout -out "$PUBLIC" 2>/dev/null
chmod 0400 "$PRIVATE"
chmod 0444 "$PUBLIC"

echo "Created $PRIVATE and $PUBLIC"
echo "Fingerprint (share this, never the key):"
openssl pkey -in "$PRIVATE" -pubout -outform DER | openssl dgst -sha256 | sed 's/^/  /'
